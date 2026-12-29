package com.knoden.pim.storage;

import com.knoden.pim.events.ConversationSaveObserver;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.storage.database.entity.ConversationRecord;
import com.knoden.pim.storage.database.repository.ConversationRepository;
import com.knoden.pim.storage.file.ConversationMarkdownGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefaultStorageEventServiceTest {

    @Mock private ApplicationEventPublisher publisher;
    @Mock private Environment environment;
    @Mock private ConversationRepository conversationRepository;
    @Mock private ConversationMarkdownGenerator markdownGenerator;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private TransactionStatus transactionStatus;
    @Mock private ObjectProvider<ConversationSaveObserver> observers;
    @Mock private ConversationSaveObserver observer;
    @Mock private com.knoden.pim.storage.file.FileStorage fileStorage;
    @Mock private com.knoden.pim.storage.usage.UsageCounts usageCounts;

    private DefaultStorageEventService service;

    @BeforeEach
    void setUp() {
        lenient().when(observers.orderedStream()).thenAnswer(invocation -> Stream.of(observer));
        service = new DefaultStorageEventService(
                publisher, environment, conversationRepository, markdownGenerator, transactionManager, observers, fileStorage, usageCounts, null);
    }

    @Test
    void constructor_ShouldInitializeAllDependencies() {
        assertThat(service).isNotNull();
        assertThat(service.getApplicationEventPublisher()).isEqualTo(publisher);
        assertThat(service.getEnvironment()).isEqualTo(environment);
    }

    @Test
    void getId_ShouldReturnStorage() {
        assertThat(service.getId()).isEqualTo("storage");
    }

    @Test
    void isActive_WhenPropertyIsTrue_ShouldReturnTrue() {
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        assertThat(service.isActive()).isTrue();
    }

    @Test
    void isActive_WhenPropertyIsFalse_ShouldReturnFalse() {
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(false);
        assertThat(service.isActive()).isFalse();
    }

    @Test
    void isActive_WhenEnvironmentIsNull_ShouldReturnTrue() {
        DefaultStorageEventService serviceWithoutEnv = new DefaultStorageEventService(
                publisher, null, conversationRepository, markdownGenerator, transactionManager, observers, fileStorage, usageCounts, null);
        assertThat(serviceWithoutEnv.isActive()).isTrue();
    }

    // An app's own conversation (a Worklog review) keeps what it adds; its id and context can't be replaced.
    @Test
    void onAiConversationSave_keepsTheCommandsMetadata() {
        UUID conversationId = UUID.randomUUID();
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        when(markdownGenerator.generateMarkdown(eq("[]"), anyMap())).thenReturn("# review");
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        when(conversationRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(conversationId, "worklog", "[]",
                java.util.Map.of("worklogId", "42", "context", "ai_chat")));

        ArgumentCaptor<ConversationRecord> saved = ArgumentCaptor.forClass(ConversationRecord.class);
        verify(conversationRepository).save(saved.capture());
        assertThat(saved.getValue().getMetadata()).containsExactlyInAnyOrderEntriesOf(java.util.Map.of(
                "worklogId", "42", "context", "worklog", "conversationId", conversationId.toString()));
        verify(publisher).publishEvent(new StorageMessage.AiConversationSaved(conversationId, "worklog"));
    }

    @Test
    void usageCommands_areAnsweredWithTheirFollowUps() {
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        UUID record = UUID.randomUUID();
        UUID rank = UUID.randomUUID();
        when(usageCounts.ranking()).thenReturn(java.util.List.of("diary", "notes"));

        service.onRecordUsage(new StorageMessage.RecordUsage(record, "diary"));
        service.onRankUsage(new StorageMessage.RankUsage(rank));

        verify(usageCounts).record("diary");
        verify(publisher).publishEvent(new StorageMessage.UsageRecorded(record, "diary"));
        verify(publisher).publishEvent(new StorageMessage.UsageRanked(rank, java.util.List.of("diary", "notes")));
    }

    @Test
    void aUsageFault_isAnsweredWithTheFailure() {
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        UUID rank = UUID.randomUUID();
        when(usageCounts.ranking()).thenThrow(new IllegalStateException("db down"));

        service.onRankUsage(new StorageMessage.RankUsage(rank));

        verify(publisher).publishEvent(new StorageMessage.UsageRankFailed(rank, "I couldn't read how much you use your apps."));
    }

    @Test
    void onAiConversationSave_persistsMessagesAndGeneratedMarkdown() {
        UUID conversationId = UUID.randomUUID();
        String messagesJson = "[{\"role\":\"user\",\"content\":\"hello\"}]";
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        when(markdownGenerator.generateMarkdown(eq(messagesJson), anyMap())).thenReturn("# hello");
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        when(conversationRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(conversationId, "ai", messagesJson));

        ArgumentCaptor<ConversationRecord> saved = ArgumentCaptor.forClass(ConversationRecord.class);
        verify(conversationRepository).save(saved.capture());
        assertThat(saved.getValue().getConversationId()).isEqualTo(conversationId);
        assertThat(saved.getValue().getMessages()).isEqualTo(messagesJson);
        assertThat(saved.getValue().getJournalMarkdown()).isEqualTo("# hello");
        assertThat(saved.getValue().getContext()).isEqualTo("ai");
    }

    @Test
    void aSaveTellsTheObserversInItsTransactionThenSendsTheFollowUp() {
        UUID conversationId = UUID.randomUUID();
        UUID recordId = UUID.randomUUID();
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        when(conversationRepository.countByContext("ai_chat")).thenReturn(3L);
        when(conversationRepository.save(any())).thenAnswer(invocation -> {
            ConversationRecord record = invocation.getArgument(0);
            record.setId(recordId);
            return record;
        });

        service.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(conversationId, "ai_chat", "[]"));

        verify(observer).saved(recordId, conversationId, "ai_chat");
        verify(transactionManager).commit(transactionStatus);
        verify(publisher).publishEvent(new StorageMessage.AiConversationSaved(conversationId, "ai_chat", 3));
    }

    @Test
    void anObserverThatFailsRollsTheSaveBackAndTheFollowUpSaysSo() {
        UUID conversationId = UUID.randomUUID();
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        when(conversationRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new IllegalStateException("audit store down")).when(observer).saved(any(), any(), any());

        assertThatCode(() -> service.onAiConversationSave(
                new StorageMessage.AiConversationSaveCommand(conversationId, "ai_chat", "[]"))).doesNotThrowAnyException();

        verify(transactionManager).rollback(transactionStatus);
        verify(transactionManager, never()).commit(any());
        verify(publisher).publishEvent(new StorageMessage.AiConversationSaveFailed(conversationId, "ai_chat", null));
        verify(publisher, never()).publishEvent(any(StorageMessage.AiConversationSaved.class));
    }

    @Test
    void anObserversSaveFailureGivesTheFollowUpItsReason() {
        UUID conversationId = UUID.randomUUID();
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        when(conversationRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new ConversationSaveObserver.SaveFailure("The AI engine is down.", new IllegalStateException()))
                .when(observer).saved(any(), any(), any());

        service.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(conversationId, "ai_chat", "[]"));

        verify(transactionManager).rollback(transactionStatus);
        verify(publisher).publishEvent(
                new StorageMessage.AiConversationSaveFailed(conversationId, "ai_chat", "The AI engine is down."));
    }
}
