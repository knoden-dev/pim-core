package com.knoden.pim.storage;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.ConversationSaveObserver;
import com.knoden.pim.events.StorageAvailable;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.storage.database.entity.ConversationRecord;
import com.knoden.pim.storage.database.repository.ConversationRepository;
import com.knoden.pim.storage.file.ConversationMarkdownGenerator;
import com.knoden.pim.storage.file.FileRefused;
import com.knoden.pim.storage.file.FileStorage;
import com.knoden.pim.storage.usage.UsageCounts;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The storage module's Messenger: the only class that answers {@link StorageMessage}s. AI
 * conversations go to the database, files to {@link FileStorage}, app usage to
 * {@link UsageCounts}; every command gets its typed follow-up. It is also the application's
 * {@link StorageAvailable}: where it runs, storage answers.
 */
@Slf4j
@Service("storage")
public class DefaultStorageEventService extends BaseEventService implements StorageAvailable {

    private static final String USAGE_FAULT = "I couldn't read how much you use your apps.";

    private final ConversationRepository conversationRepository;
    private final ConversationMarkdownGenerator markdownGenerator;
    private final TransactionTemplate transaction;
    private final ObjectProvider<ConversationSaveObserver> saveObservers;
    private final FileStorage fileStorage;
    private final UsageCounts usageCounts;

    public DefaultStorageEventService(
            ApplicationEventPublisher publisher,
            Environment env,
            ConversationRepository conversationRepository,
            ConversationMarkdownGenerator markdownGenerator,
            PlatformTransactionManager transactionManager,
            ObjectProvider<ConversationSaveObserver> saveObservers,
            FileStorage fileStorage,
            UsageCounts usageCounts) {

        super(publisher, env);
        this.conversationRepository = conversationRepository;
        this.markdownGenerator = markdownGenerator;
        this.transaction = new TransactionTemplate(transactionManager);
        this.saveObservers = saveObservers;
        this.fileStorage = fileStorage;
        this.usageCounts = usageCounts;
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

        // The command's own metadata, then its id and context, which no metadata entry may replace.
        Map<String, String> metadata = new HashMap<>(command.metadata());
        metadata.put("conversationId", command.conversationId().toString());
        metadata.put("context", command.context());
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
        if (!command.metadata().isEmpty()) {
            record.setMetadata(Map.copyOf(metadata));
        }

        ConversationRecord stored = conversationRepository.save(record);
        saveObservers.orderedStream().forEach(observer -> observer.saved(stored.getId(), command.conversationId(), command.context()));
        log.info("AI conversation [{}] successfully written to conversations table", command.conversationId());
    }

    // ── App usage ────────────────────────────────────────────────────────────

    @EventListener
    public void onRecordUsage(StorageMessage.RecordUsage command) {
        if (!isActive()) return;
        StorageMessage followUp;
        try {
            usageCounts.record(command.moduleId());
            followUp = new StorageMessage.UsageRecorded(command.requestId(), command.moduleId());
        } catch (RuntimeException e) {
            log.warn("Couldn't count a switch into an app ({})", e.getClass().getSimpleName());
            followUp = new StorageMessage.UsageRecordFailed(command.requestId(), command.moduleId(), USAGE_FAULT);
        }
        send(followUp);
    }

    @EventListener
    public void onRankUsage(StorageMessage.RankUsage query) {
        if (!isActive()) return;
        StorageMessage followUp;
        try {
            followUp = new StorageMessage.UsageRanked(query.requestId(), usageCounts.ranking());
        } catch (RuntimeException e) {
            log.warn("Couldn't rank the apps by use ({})", e.getClass().getSimpleName());
            followUp = new StorageMessage.UsageRankFailed(query.requestId(), USAGE_FAULT);
        }
        send(followUp);
    }

    // ── Files ────────────────────────────────────────────────────────────────

    @EventListener
    public void onStoreFile(StorageMessage.StoreFile command) {
        if (!isActive()) return;
        answer(() -> {
                    long size = fileStorage.store(command.context(), command.path(), command.content());
                    return new StorageMessage.FileStored(command.requestId(), command.context(), command.path(), size,
                            fileStorage.locate(command.context(), command.path()).toString());
                },
                stored -> stored,
                reason -> new StorageMessage.FileStoreFailed(command.requestId(), command.context(), command.path(), reason),
                "I couldn't keep that file.", "store", command.context(), command.path());
    }

    @EventListener
    public void onReadFile(StorageMessage.ReadFile command) {
        if (!isActive()) return;
        answer(() -> fileStorage.read(command.context(), command.path()),
                content -> new StorageMessage.FileRead(command.requestId(), command.context(), command.path(), content),
                reason -> new StorageMessage.FileReadFailed(command.requestId(), command.context(), command.path(), reason),
                "I couldn't open that file.", "read", command.context(), command.path());
    }

    @EventListener
    public void onDeleteFile(StorageMessage.DeleteFile command) {
        if (!isActive()) return;
        answer(() -> {
                    fileStorage.delete(command.context(), command.path());
                    return command.path();
                },
                path -> new StorageMessage.FileDeleted(command.requestId(), command.context(), path),
                reason -> new StorageMessage.FileDeleteFailed(command.requestId(), command.context(), command.path(), reason),
                "I couldn't delete that file.", "delete", command.context(), command.path());
    }

    @EventListener
    public void onListFiles(StorageMessage.ListFiles command) {
        if (!isActive()) return;
        answer(() -> fileStorage.list(command.context(), command.folder()),
                (List<String> paths) -> new StorageMessage.FilesListed(command.requestId(), command.context(), command.folder(), paths),
                reason -> new StorageMessage.FileListFailed(command.requestId(), command.context(), command.folder(), reason),
                "I couldn't look through those files.", "list", command.context(), command.folder());
    }

    @EventListener
    public void onDescribeFiles(StorageMessage.DescribeFiles query) {
        if (!isActive()) return;
        answer(() -> fileStorage.describe(query.context(), query.locations()).stream()
                        .map(info -> new StorageMessage.DescribedFile(info.location(), info.path(), info.shownName()))
                        .toList(),
                (List<StorageMessage.DescribedFile> files) -> new StorageMessage.FilesDescribed(query.requestId(), query.context(), files),
                reason -> new StorageMessage.FileDescribeFailed(query.requestId(), query.context(), reason),
                "I couldn't look through those files.", "describe", query.context(), null);
    }

    @EventListener
    public void onFindFile(StorageMessage.FindFile query) {
        if (!isActive()) return;
        answer(() -> fileStorage.findByShownName(query.context(), query.folder(), query.shownName()),
                location -> new StorageMessage.FileFound(query.requestId(), query.context(), location.orElse(null)),
                reason -> new StorageMessage.FileFindFailed(query.requestId(), query.context(), reason),
                "I couldn't look for that file.", "find", query.context(), query.folder());
    }

    /**
     * Runs one file request and sends its follow-up: {@code done} with the result, or
     * {@code failed} with the refusal's reason for the user, or {@code fault} when the file system
     * failed (the exception is logged, never sent).
     */
    private <T> void answer(Supplier<T> work, Function<T, StorageMessage> done, Function<String, StorageMessage> failed,
                            String fault, String action, String context, String path) {
        String shown = printable(path);
        String app = printable(context);
        StorageMessage followUp;
        try {
            followUp = done.apply(work.get());
        } catch (FileRefused e) {
            log.info("File {} refused for app '{}' path '{}': {}", action, app, shown, e.reason());
            followUp = failed.apply(e.reason());
        } catch (RuntimeException e) {
            log.error("File {} failed for app '{}' path '{}'", action, app, shown, e);
            followUp = failed.apply(fault);
        }
        send(followUp);
    }

    private static String printable(String text) {
        return text == null ? null : text.replaceAll("\\p{Cntrl}", "?");
    }
}
