package com.knoden.pim.storage.usage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.storage.DefaultStorageEventService;
import com.knoden.pim.storage.config.TenantConfiguration;
import com.knoden.pim.storage.database.DefaultDatabaseStorageService;
import com.knoden.pim.storage.file.ConversationMarkdownGenerator;
import com.knoden.pim.storage.file.DefaultFileStorage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * App usage over the bus, as another module uses it: {@code RecordUsage} and {@code RankUsage}
 * published on the application's own bus, answered by the storage Messenger from the profile's rows
 * in a real database.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class UsageMessagesRoundTripTest {

    @Autowired
    private ApplicationEventPublisher bus;

    @Autowired
    private Answers answers;

    @Autowired
    private org.springframework.beans.factory.ObjectProvider<com.knoden.pim.events.StorageAvailable> storageAvailable;

    /** What a module without a dependency on storage looks for, to know these messages get answers. */
    @Test
    void whereStorageRuns_itSaysSo() {
        assertThat(storageAvailable.getIfAvailable()).isInstanceOf(com.knoden.pim.storage.DefaultStorageEventService.class);
    }

    @Test
    void recordedSwitchesComeBackAsTheRanking() {
        bus.publishEvent(new StorageMessage.RecordUsage(UUID.randomUUID(), "notes"));
        bus.publishEvent(new StorageMessage.RecordUsage(UUID.randomUUID(), "diary"));
        bus.publishEvent(new StorageMessage.RecordUsage(UUID.randomUUID(), "diary"));
        UUID question = UUID.randomUUID();

        bus.publishEvent(new StorageMessage.RankUsage(question));

        assertThat(answers.seen).filteredOn(StorageMessage.UsageRecorded.class::isInstance).hasSize(3);
        assertThat(answers.seen).contains(new StorageMessage.UsageRanked(question, List.of("diary", "notes")));
    }

    static final class Answers {
        private final List<StorageMessage> seen = new CopyOnWriteArrayList<>();

        @EventListener
        void on(StorageMessage.UsageRecorded recorded) {
            seen.add(recorded);
        }

        @EventListener
        void on(StorageMessage.UsageRanked ranked) {
            seen.add(ranked);
        }
    }

    @SpringBootConfiguration
    @AutoConfigurationPackage(basePackages = "com.knoden.pim.storage")
    @Import({TenantConfiguration.class, DefaultStorageEventService.class, ConversationMarkdownGenerator.class,
            DefaultFileStorage.class, DefaultUsageCounts.class, DefaultDatabaseStorageService.class})
    static class Config {

        @Bean
        CurrentProfile currentProfile() {
            return () -> "alice";
        }

        @Bean
        Answers answers() {
            return new Answers();
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
