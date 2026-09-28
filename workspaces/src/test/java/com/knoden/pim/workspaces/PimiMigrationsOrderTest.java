package com.knoden.pim.workspaces;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Seen live in pim-desktop: on a fresh database the pimi migrations ran before the application's
 * own Flyway, which then found a non-empty schema without its history table and refused to start.
 * Whatever order Spring would otherwise pick, asking for the pimi migrations must bring the
 * application's migrations ({@code flywayInitializer}, Spring Boot's bean) up first.
 */
class PimiMigrationsOrderTest {

    private static final List<String> STARTED = new ArrayList<>();

    @Configuration
    static class ApplicationWithItsOwnFlyway {
        @Bean(name = "flywayInitializer")
        @Lazy
        Object flywayInitializer() {
            STARTED.add("application migrations");
            return new Object();
        }
    }

    @Test
    void theApplicationsMigrations_runBeforeThePimis() {
        STARTED.clear();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(ApplicationWithItsOwnFlyway.class, PimiMigrationsConfiguration.class);
            context.refresh();

            context.getBean(PimiMigrationsConfiguration.BEAN_NAME);

            assertThat(STARTED).containsExactly("application migrations");
        }
    }
}
