package com.knoden.pim.storage.database;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.storage.config.TenantConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The key/value store against a real database: each profile has its own key space, so the same key
 * stored by two profiles is two rows, and nothing one profile does reaches the other's. Every call
 * runs in its own transaction (the test's own is switched off), because the tenant is fixed when a
 * session opens.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class StorageDataTenancyTest {

    @Autowired
    private DefaultDatabaseStorageService storage;

    @Autowired
    private SwitchableProfile profile;

    @Test
    void twoProfilesCanStoreTheSameKey() {
        as("alice").store("notes", bytes("alice's"));
        as("bob").store("notes", bytes("bob's"));

        assertThat(as("alice").retrieveData("notes")).contains(bytes("alice's"));
        assertThat(as("bob").retrieveData("notes")).contains(bytes("bob's"));
    }

    @Test
    void anUpdateOrDeleteNeverReachesAnotherProfilesRow() {
        as("alice").store("plan", bytes("alice's"));
        as("bob").store("plan", bytes("bob's"));

        assertThat(as("bob").update("plan", bytes("bob's, revised"), Map.of("rev", "2"))).isEqualTo(1);
        assertThat(as("alice").retrieveData("plan")).contains(bytes("alice's"));
        assertThat(as("alice").getMetadata("plan")).isEmpty();

        assertThat(as("bob").delete("plan")).isTrue();
        assertThat(as("alice").retrieveData("plan")).contains(bytes("alice's"));
        assertThat(as("bob").retrieveData("plan")).isEmpty();
    }

    @Test
    void aProfileSeesOnlyItsOwnKeys() {
        as("alice").store("only-alice", bytes("a"));
        as("bob").store("only-bob", bytes("b"));

        assertThat(as("alice").list()).contains("only-alice").doesNotContain("only-bob");
        assertThat(as("bob").update("only-alice", bytes("x"))).isZero();
        assertThat(as("bob").delete("only-alice")).isFalse();
        assertThat(as("alice").retrieveData("only-alice")).contains(bytes("a"));
    }

    private DefaultDatabaseStorageService as(String profileId) {
        profile.current = profileId;
        return storage;
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    static final class SwitchableProfile implements CurrentProfile {
        private volatile String current;

        @Override
        public String profileId() {
            return current;
        }

        @Override
        public Optional<String> boundProfileId() {
            return Optional.ofNullable(current);
        }
    }

    @SpringBootConfiguration
    @AutoConfigurationPackage
    @Import({TenantConfiguration.class, DefaultDatabaseStorageService.class})
    static class Config {

        @Bean
        SwitchableProfile switchableProfile() {
            return new SwitchableProfile();
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
