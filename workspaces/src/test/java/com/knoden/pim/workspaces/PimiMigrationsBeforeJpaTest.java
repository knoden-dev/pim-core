package com.knoden.pim.workspaces;

import com.knoden.pim.workspaces.jpa.PimiNote;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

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
        List<String> arguments = new java.util.ArrayList<>(List.of(arguments(pimi, PimiTestPackages.sha256Hex(pimi))));
        arguments.remove("--spring.flyway.enabled=false");
        arguments.add("--spring.flyway.locations=classpath:db/migration/app");

        try (ConfigurableApplicationContext context = application().run(arguments.toArray(new String[0]))) {
            assertThat(context.isActive()).isTrue();
        }
    }

    private SpringApplication application() {
        SpringApplication application = new SpringApplication(JpaApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        return application;
    }

    private String[] arguments(Path pimi, String checksum) throws IOException {
        Path workspaces = tempDir.resolve("workspaces");
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspaces.resolve("home.properties"));
        return new String[] {
                "--pim.workspaces.dir=" + workspaces,
                "--pim.workspaces.pimis-dir=" + pimi.getParent(),
                "--pim.workspaces.trusted.notes=" + checksum,
                "--spring.datasource.url=jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
                "--spring.jpa.hibernate.ddl-auto=validate",
                "--spring.flyway.enabled=false",
        };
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
