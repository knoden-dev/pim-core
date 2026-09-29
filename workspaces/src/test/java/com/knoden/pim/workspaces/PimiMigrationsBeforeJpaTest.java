package com.knoden.pim.workspaces;

import com.knoden.pim.workspaces.jpa.PimiNote;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Through a real Spring Boot application with JPA whose Hibernate only validates the schema: an
 * entity whose table only a pimi's migration creates can start only if that migration runs before
 * the EntityManagerFactory.
 */
class PimiMigrationsBeforeJpaTest {

    @TempDir
    Path tempDir;

    private ClassLoader originalContextClassLoader;

    @BeforeEach
    void rememberContextClassLoader() {
        originalContextClassLoader = Thread.currentThread().getContextClassLoader();
    }

    @AfterEach
    void restoreContextClassLoader() {
        Thread.currentThread().setContextClassLoader(originalContextClassLoader);
    }

    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = PimiNote.class)
    @Import(PimiMigrationsConfiguration.class)
    static class JpaApplication {
    }

    /**
     * The application's own migrations, as Spring Boot runs them: Boot 4's Flyway auto-configuration
     * lives in spring-boot-flyway, which this module's tests don't have, so the bean it would
     * register ({@code flywayInitializer}) is defined here over a real Flyway.
     */
    @Configuration
    @Import(JpaApplication.class)
    static class JpaApplicationWithItsOwnFlyway {
        @Bean(name = PimiMigrationsConfiguration.APPLICATION_MIGRATIONS)
        Flyway flywayInitializer(DataSource dataSource, Environment environment) {
            Flyway flyway = Flyway.configure(Thread.currentThread().getContextClassLoader())
                    .dataSource(dataSource)
                    .locations(environment.getProperty(APPLICATION_LOCATIONS, "classpath:db/migration"))
                    .load();
            flyway.migrate();
            return flyway;
        }
    }

    private static final String APPLICATION_LOCATIONS = "test.application-flyway.locations";

    @Test
    void trustedPimisMigration_runsBeforeHibernateValidates() throws IOException {
        Path pimi = notesPimi();

        try (ConfigurableApplicationContext context = application().run(arguments(pimi, PimiTestPackages.sha256Hex(pimi)))) {
            assertThat(context.isActive()).isTrue();
        }
    }

    // The other half: without the pimi (refused), nothing creates the table and validation fails -
    // so the test above passes because of the migration, not by accident.
    @Test
    void withoutThePimi_validationFails() throws IOException {
        Path pimi = notesPimi();

        assertThatThrownBy(() -> application().run(arguments(pimi, "0".repeat(64))).close())
                .hasStackTraceContaining("pimi_note");
    }

    @Test
    void withTheApplicationsOwnMigrations_bothApplyOnAFreshDatabase() throws IOException {
        Path pimi = notesPimi();

        try (ConfigurableApplicationContext context = applicationWithItsOwnFlyway().run(
                arguments(pimi, PimiTestPackages.sha256Hex(pimi), "--" + APPLICATION_LOCATIONS + "=classpath:db/migration/app"))) {
            assertThat(appliedScripts(context)).containsExactly("V1__app.sql");
        }
    }

    // An application on Flyway's default location scans db/migration recursively; a pimi's scripts
    // must lie outside it, or the application's Flyway runs them as well, into its own history.
    @Test
    void applicationOnFlywaysDefaultLocation_doesNotRunThePimisScripts() throws IOException {
        Path pimi = notesPimi();

        try (ConfigurableApplicationContext context = applicationWithItsOwnFlyway().run(
                arguments(pimi, PimiTestPackages.sha256Hex(pimi)))) {
            assertThat(appliedScripts(context)).containsExactly("app/V1__app.sql");
        }
    }

    private static List<String> appliedScripts(ConfigurableApplicationContext context) {
        return Arrays.stream(context.getBean(Flyway.class).info().applied())
                .map(MigrationInfo::getScript)
                .toList();
    }

    private SpringApplication application() {
        return application(JpaApplication.class);
    }

    private SpringApplication applicationWithItsOwnFlyway() {
        return application(JpaApplicationWithItsOwnFlyway.class);
    }

    private static SpringApplication application(Class<?> source) {
        SpringApplication application = new SpringApplication(source);
        application.setWebApplicationType(WebApplicationType.NONE);
        return application;
    }

    private String[] arguments(Path pimi, String checksum, String... more) throws IOException {
        Path workspaces = tempDir.resolve("workspaces");
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspaces.resolve("home.properties"));
        List<String> arguments = new ArrayList<>(List.of(
                "--pim.workspaces.dir=" + workspaces,
                "--pim.workspaces.pimis-dir=" + pimi.getParent(),
                "--pim.workspaces.trusted.notes=" + checksum,
                "--spring.datasource.url=jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
                "--spring.jpa.hibernate.ddl-auto=validate"));
        arguments.addAll(List.of(more));
        return arguments.toArray(new String[0]);
    }

    private Path notesPimi() throws IOException {
        Path path = tempDir.resolve("pimis/notes.pimi");
        Files.createDirectories(path.getParent());
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(path))) {
            String entry = "";
            for (String part : (PimiMigrations.LOCATION_PREFIX + "notes/").split("/")) {
                entry += part + "/";
                jar.putNextEntry(new JarEntry(entry));
                jar.closeEntry();
            }
            jar.putNextEntry(new JarEntry(PimiMigrations.LOCATION_PREFIX + "notes/V1__note.sql"));
            jar.write("CREATE TABLE pimi_note (id UUID PRIMARY KEY, text VARCHAR(255));".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new JarEntry("pimi.properties"));
            jar.write("id=notes\nname=Notes\n".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        return path;
    }
}
