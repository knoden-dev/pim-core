package com.knoden.pim.workspaces;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiMigrationsTest {

    @TempDir
    Path tempDir;

    private JdbcDataSource dataSource;

    @BeforeEach
    void database() {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    }

    /** A pimi package with the given scripts under db/pimi/<id>/. */
    private Path pimi(String id, Map<String, String> scripts) throws IOException {
        return pimi(tempDir, id, scripts);
    }

    private Path pimi(Path dir, String id, Map<String, String> scripts) throws IOException {
        return pimi(dir, id, scripts, Map.of());
    }

    /** ... and the given grants under db/pimi-grants/<id>/. */
    private Path pimi(Path dir, String id, Map<String, String> scripts, Map<String, String> grants) throws IOException {
        Files.createDirectories(dir);
        Path path = dir.resolve(id + ".pimi");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(path))) {
            List<String> directories = new ArrayList<>();
            write(jar, directories, PimiMigrations.LOCATION_PREFIX + id + "/", scripts);
            write(jar, directories, PimiMigrations.GRANTS_PREFIX + id + "/", grants);
            jar.putNextEntry(new JarEntry("pimi.properties"));
            jar.write(("id=" + id + "\nname=" + id + "\n").getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        return path;
    }

    private static void write(JarOutputStream jar, List<String> directories, String folder, Map<String, String> scripts)
            throws IOException {
        if (scripts.isEmpty()) {
            return;
        }
        // Directory entries, as Gradle's jar tasks write them: Flyway finds a location in a jar
        // through its directory entry.
        String entry = "";
        for (String part : folder.split("/")) {
            entry += part + "/";
            if (!directories.contains(entry)) {
                directories.add(entry);
                jar.putNextEntry(new JarEntry(entry));
                jar.closeEntry();
            }
        }
        for (Map.Entry<String, String> script : scripts.entrySet()) {
            jar.putNextEntry(new JarEntry(folder + script.getKey()));
            jar.write(script.getValue().getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
    }

    private static PimiDescriptor descriptor(String id, Path path) {
        return new PimiDescriptor(id, id, "1.0.0", "", "", "", "", path, null, null);
    }

    private void migrate(Path... pimis) throws IOException {
        migrate(null, pimis);
    }

    private void migrate(Configuration base, Path... pimis) throws IOException {
        List<URL> urls = new ArrayList<>();
        List<PimiDescriptor> descriptors = new ArrayList<>();
        for (Path pimi : pimis) {
            urls.add(pimi.toUri().toURL());
            String id = pimi.getFileName().toString().replace(".pimi", "");
            descriptors.add(descriptor(id, pimi));
        }
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]), getClass().getClassLoader())) {
            new PimiMigrations(descriptors, base, dataSource, loader).migrate();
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

    /** An edition with a separate application role: what it may do with each pimi table. */
    private Configuration withAppRole() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.createStatement().execute("CREATE USER pim_app PASSWORD 'not-a-secret'");
        }
        return Flyway.configure().dataSource(dataSource).placeholders(Map.of("appRole", "pim_app")).load()
                .getConfiguration();
    }

    private List<String> privilegesOfTheAppRole(String table) throws SQLException {
        List<String> privileges = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             ResultSet rs = connection.createStatement().executeQuery("SELECT privilege_type FROM "
                     + "information_schema.table_privileges WHERE lower(grantee) = 'pim_app' AND table_name = '"
                     + table + "' ORDER BY privilege_type")) {
            while (rs.next()) {
                privileges.add(rs.getString(1));
            }
        }
        return privileges;
    }

    private static final Map<String, String> NOTES = Map.of("V1__notes.sql", "CREATE TABLE notes_record (id UUID PRIMARY KEY);");
    private static final Map<String, String> NOTES_GRANTS = Map.of("R__notes_grants.sql",
            "GRANT SELECT, INSERT, UPDATE, DELETE ON notes_record TO ${appRole};");

    // The tables come from the application's configuration (its migration role), not the app's own connection.
    @Test
    void migratesWithTheApplicationsFlywayConfiguration() throws Exception {
        JdbcDataSource applications = new JdbcDataSource();
        applications.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        JdbcDataSource connection = dataSource;
        dataSource = applications;

        migrate(Flyway.configure().dataSource(applications).load().getConfiguration(), pimi("notes", NOTES));

        assertThat(tables()).contains("notes_record");
        dataSource = connection;
        assertThat(tables()).doesNotContain("notes_record");
    }

    @Test
    void withAnAppRole_thePimisGrantsRun() throws Exception {
        migrate(withAppRole(), pimi(tempDir, "notes", NOTES, NOTES_GRANTS));

        assertThat(privilegesOfTheAppRole("notes_record")).containsExactly("DELETE", "INSERT", "SELECT", "UPDATE");
    }

    @Test
    void withAnAppRole_aPimiWithTablesButNoGrants_stopsStartup() throws Exception {
        Configuration base = withAppRole();
        Path notes = pimi("notes", NOTES);

        assertThatThrownBy(() -> migrate(base, notes))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no grants");
    }

    // PIM Desktop: one role, no placeholder; a pimi's grants (which name ${appRole}) never run.
    @Test
    void withoutAnAppRole_theGrantsAreNotRun() throws Exception {
        migrate(Flyway.configure().dataSource(dataSource).load().getConfiguration(),
                pimi(tempDir, "notes", NOTES, NOTES_GRANTS));

        assertThat(tables()).contains("notes_record");
    }

    @Test
    void hyphenatedId_makesAValidTableName() {
        assertThat(PimiMigrations.historyTable("my-App")).isEqualTo("pimi_my_app_schema_history");
    }

    // An update installed beside the build the application ships, whose new step fails: set aside,
    // so the older build starts on the next start, not a failed start every time.
    @Test
    void anUpdateWhoseStepFails_isSetAside_andTheOlderBuildStartsCleanly() throws Exception {
        String v1 = "CREATE TABLE notes_record (id UUID PRIMARY KEY);";
        Path bundled = pimi(tempDir.resolve("bundled"), "notes", Map.of("V1__notes.sql", v1));
        migrate(bundled);
        Path installed = tempDir.resolve("pimis");
        Path update = pimi(installed, "notes", Map.of("V1__notes.sql", v1,
                "V2__tags.sql", "CREATE TABLE notes_tags (note_id UUID); ALTER TABLE no_such_table ADD COLUMN x INT;"));
        var installedUpdate = new WorkspaceLoadResult.InstalledUpdate("notes", "Notes", "2.0.0", update, "1.0.0");

        assertThatThrownBy(() -> migrateWithUpdates(List.of(installedUpdate), update))
                .isInstanceOf(PimiUpdateSetAsideException.class)
                .hasMessage("Notes 2.0.0 couldn't update its data, so the update was set aside; Notes 1.0.0 opens instead.");

        assertThat(update).doesNotExist();
        assertThat(PimiMigrations.setAsidePath(installed, "notes", "2.0.0")).exists();
        // H2 records the failed step; left there, a fixed update installed later would refuse to start.
        try (Connection connection = dataSource.getConnection(); ResultSet rs = connection.createStatement().executeQuery(
                "SELECT COUNT(*) FROM pimi_notes_schema_history WHERE \"success\" = FALSE")) {
            rs.next();
            assertThat(rs.getInt(1)).isZero();
        }
        // The next start: the older build, on the same database, migrates without complaint.
        migrate(pimi(tempDir.resolve("bundled-again"), "notes", Map.of("V1__notes.sql", v1)));
        assertThat(tables()).contains("notes_record");
    }

    @Test
    void aFailingStep_withNoOlderBuildToFallBackOn_stillStopsStartup_andMovesNothing() throws Exception {
        Path notes = pimi("notes", Map.of("V1__notes.sql", "ALTER TABLE no_such_table ADD COLUMN x INT;"));

        assertThatThrownBy(() -> migrate(notes))
                .isNotInstanceOf(PimiUpdateSetAsideException.class)
                .isInstanceOf(RuntimeException.class);
        assertThat(notes).exists();
    }

    private void migrateWithUpdates(List<WorkspaceLoadResult.InstalledUpdate> updates, Path... pimis) throws IOException {
        List<URL> urls = new ArrayList<>();
        List<PimiDescriptor> descriptors = new ArrayList<>();
        for (Path pimi : pimis) {
            urls.add(pimi.toUri().toURL());
            descriptors.add(descriptor(pimi.getFileName().toString().replace(".pimi", ""), pimi));
        }
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]), getClass().getClassLoader())) {
            new PimiMigrations(descriptors, updates, null, dataSource, loader).migrate();
        }
    }
}
