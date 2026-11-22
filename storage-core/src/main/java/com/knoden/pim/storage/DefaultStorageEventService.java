package com.knoden.pim.storage;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.ConversationSaveObserver;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.storage.database.entity.ConversationRecord;
import com.knoden.pim.storage.database.repository.ConversationRepository;
import com.knoden.pim.storage.file.ConversationMarkdownGenerator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

@Slf4j
@Service("storage")
public class DefaultStorageEventService extends BaseEventService {

    private final ConversationRepository conversationRepository;
    private final ConversationMarkdownGenerator markdownGenerator;
    private final TransactionTemplate transaction;
    private final ObjectProvider<ConversationSaveObserver> saveObservers;

    public DefaultStorageEventService(
            ApplicationEventPublisher publisher,
            Environment env,
            ConversationRepository conversationRepository,
            ConversationMarkdownGenerator markdownGenerator,
            PlatformTransactionManager transactionManager,
            ObjectProvider<ConversationSaveObserver> saveObservers) {

        super(publisher, env);
        this.conversationRepository = conversationRepository;
        this.markdownGenerator = markdownGenerator;
        this.transaction = new TransactionTemplate(transactionManager);
        this.saveObservers = saveObservers;
    }

    // ── AI Conversation ───────────────────────────────────────────────────────

    /**
     * Writes the conversation and tells the save observers in one transaction, then sends the
     * follow-up once it has committed (or failed), so nothing reports a save that didn't happen.
     */
    @EventListener
    public void onAiConversationSave(StorageMessage.AiConversationSaveCommand command) {
        if (!isActive()) return;
        try {
            transaction.executeWithoutResult(status -> write(command));
        } catch (ConversationSaveObserver.SaveFailure e) {
            // An observer's own condition (e.g. the AI engine down), not a storage bug: one line.
            log.warn("AI conversation [{}] not written: {}", command.conversationId(), e.reason());
            send(new StorageMessage.AiConversationSaveFailed(command.conversationId(), command.context(), e.reason()));
            return;
        } catch (RuntimeException e) {
            log.error("Failed to write AI conversation [{}]", command.conversationId(), e);
            send(new StorageMessage.AiConversationSaveFailed(command.conversationId(), command.context(), null));
            return;
        }
        send(new StorageMessage.AiConversationSaved(command.conversationId(), command.context()));
    }

    private void write(StorageMessage.AiConversationSaveCommand command) {
        log.info("Storage engine persisting AI conversation [{}] context='{}' to relational database",
                command.conversationId(), command.context());

        Map<String, String> metadata = Map.of(
                "conversationId", command.conversationId().toString(),
                "context", command.context()
        );
        String markdown = markdownGenerator.generateMarkdown(command.messagesJson(), metadata);

        // Saving the same conversation again replaces its stored copy: the transcript already holds
        // every earlier turn, so a second row would only repeat the first.
        ConversationRecord record = conversationRepository
                .findFirstByConversationIdAndContextOrderByCreatedAtAsc(command.conversationId(), command.context())
                .orElseGet(() -> ConversationRecord.builder()
                        .conversationId(command.conversationId())
                        .context(command.context())
                        .build());
        record.setMessages(command.messagesJson());
        record.setJournalMarkdown(markdown);

        ConversationRecord stored = conversationRepository.save(record);
        saveObservers.orderedStream().forEach(observer -> observer.saved(stored.getId(), command.conversationId(), command.context()));
        log.info("AI conversation [{}] successfully written to conversations table", command.conversationId());
    }
}
