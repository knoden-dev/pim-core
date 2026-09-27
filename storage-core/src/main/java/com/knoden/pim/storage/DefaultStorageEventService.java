package com.knoden.pim.storage;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.storage.database.entity.ConversationRecord;
import com.knoden.pim.storage.database.repository.ConversationRepository;
import com.knoden.pim.storage.file.ConversationMarkdownGenerator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Slf4j
@Service("storage")
public class DefaultStorageEventService extends BaseEventService {

    private final ConversationRepository conversationRepository;
    private final ConversationMarkdownGenerator markdownGenerator;

    public DefaultStorageEventService(
            ApplicationEventPublisher publisher,
            Environment env,
            ConversationRepository conversationRepository,
            ConversationMarkdownGenerator markdownGenerator) {

        super(publisher, env);
        this.conversationRepository = conversationRepository;
        this.markdownGenerator = markdownGenerator;
    }

    // ── AI Conversation ───────────────────────────────────────────────────────

    @EventListener
    @Transactional
    public void onAiConversationSave(StorageMessage.AiConversationSaveCommand command) {
        if (!isActive()) return;
        log.info("Storage engine persisting AI conversation [{}] context='{}' to relational database",
                command.conversationId(), command.context());

        Map<String, String> metadata = Map.of(
                "conversationId", command.conversationId().toString(),
                "context", command.context()
        );
        String markdown = markdownGenerator.generateMarkdown(command.messagesJson(), metadata);

        ConversationRecord record = ConversationRecord.builder()
                .conversationId(command.conversationId())
                .messages(command.messagesJson())
                .journalMarkdown(markdown)
                .context(command.context())
                .build();

        conversationRepository.save(record);
        log.info("AI conversation [{}] successfully written to conversations table", command.conversationId());
    }
}
