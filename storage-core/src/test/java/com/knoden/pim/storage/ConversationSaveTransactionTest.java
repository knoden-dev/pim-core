package com.knoden.pim.storage;

import com.knoden.pim.events.ConversationSaveObserver;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.storage.config.TenantConfiguration;
import com.knoden.pim.storage.database.repository.ConversationRepository;
import com.knoden.pim.storage.file.ConversationMarkdownGenerator;
import com.knoden.pim.storage.file.DefaultFileStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A conversation save and what its observers record are one transaction, against a real database:
 * an observer that fails leaves no conversation behind, and one that succeeds sees the stored
 * record. The test's own transaction is off, so the service's is the only one.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ConversationSaveTransactionTest {

    @Autowired
    private DefaultStorageEventService storage;

    @Autowired
    private ConversationRepository conversations;

    @Autowired
    private RecordingObserver observer;

    private static volatile String profile;

    @BeforeEach
    void setUp() {
        profile = "alice";
        conversations.deleteAll();
        observer.failing = false;
        observer.seen.clear();
        observer.counted.clear();
    }

    @Test
    void anObserverSeesTheStoredRecord() {
        UUID conversationId = UUID.randomUUID();

        storage.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(conversationId, "ai_chat", "[]"));

        assertThat(conversations.findAll()).singleElement().satisfies(record -> {
            assertThat(record.getConversationId()).isEqualTo(conversationId);
            assertThat(observer.seen).containsExactly(record.getId());
        });
    }

    // The transcript holds every earlier turn: a second row would repeat the first.
    @Test
    void savingTheSameConversationAgainReplacesItsStoredCopy() {
        UUID conversationId = UUID.randomUUID();

        storage.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(conversationId, "ai_chat",
                "[{\"role\":\"USER\",\"content\":\"first\"}]"));
        storage.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(conversationId, "ai_chat",
                "[{\"role\":\"USER\",\"content\":\"first\"},{\"role\":\"USER\",\"content\":\"second\"}]"));

        assertThat(conversations.findAll()).singleElement().satisfies(record -> {
            assertThat(record.getMessages()).contains("second");
            assertThat(observer.seen).containsExactly(record.getId(), record.getId());
        });
    }

    @Test
    void anObserverThatFailsLeavesNoConversationBehind() {
        observer.failing = true;

        storage.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(UUID.randomUUID(), "ai_chat", "[]"));

        assertThat(conversations.findAll()).isEmpty();
    }

    // What the reminder that saving teaches is timed by: each person's own, of one context, and a
    // conversation saved again isn't one more.
    @Test
    void aSaveSaysHowManyOfThatKindThePersonHasSaved() {
        UUID first = UUID.randomUUID();
        for (UUID id : List.of(first, UUID.randomUUID(), first)) {
            storage.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(id, "ai_chat", "[]"));
        }
        storage.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(UUID.randomUUID(), "worklog", "[]"));
        profile = "bob";
        storage.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(UUID.randomUUID(), "ai_chat", "[]"));
        conversations.deleteAll();
        assertThat(observer.counted).containsExactly(1L, 2L, 0L, 1L, 1L);
    }

    static final class RecordingObserver implements ConversationSaveObserver {
        private volatile boolean failing;
        private final List<UUID> seen = new ArrayList<>();
        private final List<Long> counted = new ArrayList<>();

        @EventListener
        public void onSaved(StorageMessage.AiConversationSaved saved) {
            counted.add(saved.nowSaved());
        }

        @Override
        public void saved(UUID recordId, UUID conversationId, String context) {
            if (failing) {
                throw new IllegalStateException("the audit store refused the entry");
            }
            seen.add(recordId);
        }
    }

    @SpringBootConfiguration
    @AutoConfigurationPackage
    @Import({TenantConfiguration.class, DefaultStorageEventService.class, ConversationMarkdownGenerator.class,
            DefaultFileStorage.class, com.knoden.pim.storage.usage.DefaultUsageCounts.class})
    static class Config {

        @Bean
        CurrentProfile currentProfile() {
            return () -> profile;
        }

        @Bean
        RecordingObserver recordingObserver() {
            return new RecordingObserver();
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
