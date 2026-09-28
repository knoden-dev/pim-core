package com.knoden.pim.workspaces;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class PimiMigrationsTest {

    @TempDir
    Path tempDir;

    private JdbcDataSource dataSource;

    @BeforeEach
    void database() {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    }

    /** A pimi package with the given scripts under db/migration/pimi/<id>/. */
    private Path pimi(String id, Map<String, String> scripts) throws IOException {
        return pimi(tempDir, id, scripts);
    }

    private Path pimi(Path dir, String id, Map<String, String> scripts) throws IOException {
        Files.createDirectories(dir);
        Path path = dir.resolve(id + ".pimi");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(path))) {
            // Directory entries, as Gradle's jar tasks write them: Flyway finds a location in a
            // jar through its directory entry.
            if (!scripts.isEmpty()) {
                String entry = "";
                for (String part : (PimiMigrations.LOCATION_PREFIX + id + "/").split("/")) {
                    entry += part + "/";
                    jar.putNextEntry(new JarEntry(entry));
                    jar.closeEntry();
                }
            }
            for (Map.Entry<String, String> script : scripts.entrySet()) {
                jar.putNextEntry(new JarEntry(PimiMigrations.LOCATION_PREFIX + id + "/" + script.getKey()));
                jar.write(script.getValue().getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
            }
            jar.putNextEntry(new JarEntry("pimi.properties"));
            jar.write(("id=" + id + "\nname=" + id + "\n").getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        return path;
    }

    private static PimiDescriptor descriptor(String id, Path path) {
        return new PimiDescriptor(id, id, "1.0.0", "", "", "", "", path, null, null);
    }

    private void migrate(Path... pimis) throws IOException {
        List<URL> urls = new ArrayList<>();
        List<PimiDescriptor> descriptors = new ArrayList<>();
        for (Path pimi : pimis) {
            urls.add(pimi.toUri().toURL());
            String id = pimi.getFileName().toString().replace(".pimi", "");
            descriptors.add(descriptor(id, pimi));
        }
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]), getClass().getClassLoader())) {
            new PimiMigrations(descriptors, dataSource, loader).migrate();
        }
    }

    private List<String> tables() throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             ResultSet rs = connection.createStatement().executeQuery(
                     "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }

    @Test
    void appliesAPimisScripts_inItsOwnHistoryTable() throws Exception {
        Path notes = pimi("notes", Map.of("V1__notes.sql", "CREATE TABLE notes_record (id UUID PRIMARY KEY, text TEXT);"));

        migrate(notes);

        assertThat(tables()).contains("notes_record", "pimi_notes_schema_history");
    }

    @Test
    void secondStart_appliesNothingAgain() throws Exception {
        Path notes = pimi("notes", Map.of("V1__notes.sql", "CREATE TABLE notes_record (id UUID PRIMARY KEY);"));

        migrate(notes);
        migrate(notes);

        assertThat(tables()).contains("notes_record");
    }

    @Test
    void laterVersion_isAppliedOnTopOfTheEarlierOne() throws Exception {
        migrate(pimi("notes", Map.of("V1__notes.sql", "CREATE TABLE notes_record (id UUID PRIMARY KEY);")));

        // The updated package at its own path: the JDK caches an opened jar by path, and the loader
        // stages a fresh copy on every start anyway.
        migrate(pimi(tempDir.resolve("v2"), "notes", Map.of(
                "V1__notes.sql", "CREATE TABLE notes_record (id UUID PRIMARY KEY);",
                "V2__tags.sql", "CREATE TABLE notes_tags (note_id UUID, tag VARCHAR(255));")));

        assertThat(tables()).contains("notes_record", "notes_tags");
    }

    // Each pimi numbers its own versions: two pimis' V1 don't collide.
    @Test
    void twoPimis_versionIndependently() throws Exception {
        Path notes = pimi("notes", Map.of("V1__notes.sql", "CREATE TABLE notes_record (id UUID PRIMARY KEY);"));
        Path diary = pimi("diary", Map.of("V1__diary.sql", "CREATE TABLE diary_record (id UUID PRIMARY KEY);"));

        migrate(notes, diary);

        assertThat(tables()).contains("notes_record", "diary_record",
                "pimi_notes_schema_history", "pimi_diary_schema_history");
    }

    @Test
    void pimiWithoutScripts_leavesNoHistoryTable() throws Exception {
        migrate(pimi("hello", Map.of()));

        assertThat(tables()).doesNotContain("pimi_hello_schema_history");
    }

    @Test
    void hyphenatedId_makesAValidTableName() {
        assertThat(PimiMigrations.historyTable("my-App")).isEqualTo("pimi_my_app_schema_history");
    }
}
