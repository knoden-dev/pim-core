package com.knoden.pim.storage.portable;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.ProfileContext;
import com.knoden.pim.storage.ProfileDataPorter;
import com.knoden.pim.storage.config.TenantConfiguration;
import com.knoden.pim.storage.file.DefaultFileStorage;
import com.knoden.pim.storage.file.FileStorage;
import com.knoden.pim.storage.portable.porttest.PortLinkRecord;
import com.knoden.pim.storage.portable.porttest.PortNoteRecord;
import com.knoden.pim.storage.portable.porttest.PortPhotoRecord;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Moving one person's data into another account ({@link ProfileDataPorter}), against a real
 * Hibernate session (H2) with storage's production tenant configuration: everything comes across
 * with new ids and its links intact, nothing of anyone else moves or changes, the account must be
 * empty, and a file someone tampered with can't reach another person's rows.
 */
@SpringBootTest(classes = ProfileDataPorterIntegrationTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:portertest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "pim.profile.id=fallback-unused"
})
class ProfileDataPorterIntegrationTest {

    private static final Instant LONG_AGO = Instant.parse("2021-03-04T05:06:07Z");
    private static final Instant LATER = Instant.parse("2022-01-02T03:04:05Z");

    @Autowired private ProfileDataPorter porter;
    @Autowired private EntityManager entityManager;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FileStorage files;
    @Autowired private TenantRowImporter importer;
    @Autowired private RecordingStep step;

    @TempDir Path work;

    private final String alice = "alice-" + UUID.randomUUID();
    private final String bob = "bob-" + UUID.randomUUID();
    private final String carol = "carol-" + UUID.randomUUID();

    @AfterEach
    void clearProfile() {
        ProfileContext.clear();
    }

    private <T> T as(String profileId, Supplier<T> work) {
        ProfileContext.set(profileId);
        try {
            return transactions.execute(status -> work.get());
        } finally {
            ProfileContext.clear();
        }
    }

    /** Alice's data: two notes, a photo of the first, a later photo pointing at it, a link, files. */
    private void aliceKeeps() {
        ProfileContext.set(alice);
        files.store("documents", "uploads/lease.pdf", "lease".getBytes(StandardCharsets.UTF_8));
        String location = files.locate("documents", "uploads/lease.pdf").toString();
        ProfileContext.clear();
        as(alice, () -> {
            PortNoteRecord first = note("first note", location);
            first.getTags().addAll(Set.of("home", "urgent"));
            entityManager.persist(first);
            PortNoteRecord second = note("second note", "/home/someone/elsewhere.txt");
            entityManager.persist(second);
            PortPhotoRecord photo = new PortPhotoRecord();
            photo.setNoteId(first.getId());
            photo.setCameraId("CANON-1");
            photo.setAlbumNoteId(second.getId());
            photo.setData(new byte[]{1, 2, 3});
            entityManager.persist(photo);
            PortPhotoRecord later = new PortPhotoRecord();
            later.setNoteId(second.getId());
            later.setPreviousId(photo.getId());
            later.setData(new byte[]{4});
            entityManager.persist(later);
            PortLinkRecord link = new PortLinkRecord();
            link.setNote(second);
            entityManager.persist(link);
            return null;
        });
        jdbc.update("update port_note set created_at = ?, updated_at = ? where profile_id = ?",
                Timestamp.from(LONG_AGO), Timestamp.from(LATER), alice);
    }

    private static PortNoteRecord note(String text, String filePath) {
        PortNoteRecord note = new PortNoteRecord();
        note.setText(text);
        note.setDay(LocalDate.of(2021, 3, 4));
        note.setAmount(new BigDecimal("12.50"));
        note.setPinned(true);
        note.setColor(PortNoteRecord.Color.BLUE);
        note.setFilePath(filePath);
        return note;
    }

    private Path exportOf(String profileId) {
        Path folder = work.resolve("export-" + UUID.randomUUID());
        porter.exportTo(profileId, folder);
        return folder;
    }

    private List<Map<String, Object>> notesOf(String profileId) {
        return jdbc.queryForList("select * from port_note where profile_id = ? order by text", profileId);
    }

    @Test
    void aTableMarkedNotBackedUp_staysOutOfAnExport_andTheRestComes() throws IOException {
        aliceKeeps();
        jdbc.execute("comment on table port_link is 'Not backed up: only for today'");
        try {
            Path export = exportOf(alice);
            try (java.util.stream.Stream<Path> all = Files.walk(export)) {
                assertThat(all.map(p -> p.getFileName().toString())).contains("PortNoteRecord.jsonl", "PortPhotoRecord.jsonl")
                        .doesNotContain("PortLinkRecord.jsonl");
            }
            assertThat(porter.importFrom(bob, export).leftOut()).isEmpty();
            assertThat(jdbc.queryForObject("select count(*) from port_note where profile_id = ?", Integer.class, bob)).isEqualTo(2);
            assertThat(jdbc.queryForObject("select count(*) from port_link where profile_id = ?", Integer.class, bob)).isZero();
        } finally {
            jdbc.execute("comment on table port_link is null");
        }
    }

    @Test
    void everythingComesAcross_withNewIds_linksIntact_andTimestampsKept() {
        aliceKeeps();
        List<Map<String, Object>> aliceBefore = notesOf(alice);
        step.oldId = aliceBefore.getFirst().get("ID");

        ProfileDataPorter.Imported imported = porter.importFrom(bob, exportOf(alice));

        assertThat(imported.rows()).isEqualTo(5);
        assertThat(imported.files()).isEqualTo(1);
        assertThat(imported.leftOut()).isEmpty();
        List<Map<String, Object>> notes = notesOf(bob);
        assertThat(notes).extracting(row -> row.get("TEXT")).containsExactly("first note", "second note");
        assertThat(notes).extracting(row -> row.get("ID"))
                .doesNotContainAnyElementsOf(aliceBefore.stream().map(row -> row.get("ID")).toList());
        Map<String, Object> first = notes.get(0);
        assertThat(first.get("NOTE_DAY")).hasToString("2021-03-04");
        assertThat((BigDecimal) first.get("AMOUNT")).isEqualByComparingTo("12.50");
        assertThat(first.get("PINNED")).isEqualTo(true);
        assertThat(first.get("COLOR")).isEqualTo("BLUE");
        assertThat(((java.time.OffsetDateTime) first.get("CREATED_AT")).toInstant()).isEqualTo(LONG_AGO);
        assertThat(((java.time.OffsetDateTime) first.get("UPDATED_AT")).toInstant()).isEqualTo(LATER);
        assertThat(jdbc.queryForList("select tag from port_note_tags where note_id = ? order by tag", String.class, first.get("ID")))
                .containsExactly("home", "urgent");

        as(bob, () -> {
            PortNoteRecord bobsFirst = entityManager.find(PortNoteRecord.class, first.get("ID"));
            PortNoteRecord bobsSecond = entityManager.find(PortNoteRecord.class, notes.get(1).get("ID"));
            List<PortPhotoRecord> photos = entityManager.createQuery("select p from PortPhotoRecord p", PortPhotoRecord.class).getResultList();
            PortPhotoRecord photo = photos.stream().filter(p -> p.getPreviousId() == null).findFirst().orElseThrow();
            PortPhotoRecord later = photos.stream().filter(p -> p.getPreviousId() != null).findFirst().orElseThrow();
            assertThat(photo.getNoteId()).isEqualTo(bobsFirst.getId());
            assertThat(photo.getData()).containsExactly(1, 2, 3);
            assertThat(photo.getCameraId()).isEqualTo("CANON-1");
            assertThat(photo.getAlbumNoteId()).isEqualTo(bobsSecond.getId());
            assertThat(later.getNoteId()).isEqualTo(bobsSecond.getId());
            assertThat(later.getPreviousId()).isEqualTo(photo.getId());
            PortLinkRecord link = entityManager.createQuery("select l from PortLinkRecord l", PortLinkRecord.class).getSingleResult();
            assertThat(link.getNote().getId()).isEqualTo(bobsSecond.getId());
            assertThat(bobsFirst.getFilePath()).isEqualTo(files.locate("documents", "uploads/lease.pdf").toString())
                    .contains("profile-" + bob);
            assertThat(bobsSecond.getFilePath()).isEqualTo("/home/someone/elsewhere.txt");
            return null;
        });
        ProfileContext.set(bob);
        assertThat(files.read("documents", "uploads/lease.pdf")).asString(StandardCharsets.UTF_8).isEqualTo("lease");
        ProfileContext.clear();
        assertThat(notesOf(alice)).isEqualTo(aliceBefore);
        Long aliceFirst = (Long) aliceBefore.getFirst().get("ID");
        assertThat(step.seen).containsExactly(first.get("ID"));
        assertThat(step.oldId).isEqualTo(aliceFirst);
    }

    @Test
    void anAccountWithData_takesNothingIn() {
        aliceKeeps();
        as(bob, () -> {
            entityManager.persist(note("bob's own", null));
            return null;
        });

        Path export = exportOf(alice);
        assertThatThrownBy(() -> porter.importFrom(bob, export)).isInstanceOf(ImportRefused.class)
                .hasMessageContaining("already has data");
        assertThat(notesOf(bob)).extracting(row -> row.get("TEXT")).containsExactly("bob's own");
    }

    @Test
    void anAccountWithFiles_takesNothingIn() {
        aliceKeeps();
        ProfileContext.set(bob);
        files.store("notes", "mine.txt", new byte[]{9});
        ProfileContext.clear();

        Path export = exportOf(alice);
        assertThatThrownBy(() -> porter.importFrom(bob, export)).isInstanceOf(ImportRefused.class);
        assertThat(notesOf(bob)).isEmpty();
    }

    @Test
    void aTableOrFieldThisPimDoesntHave_isLeftOut_andTheRestComesIn() throws IOException {
        aliceKeeps();
        Path export = exportOf(alice);
        Path rows = export.resolve(ProfileDataPorter.ROWS);
        Files.writeString(rows.resolve("GoneRecord.jsonl"), "{\"x\":1}\n");
        rewriteTables(rows, tables -> tables.putObject("GoneRecord").put("rows", 1));
        rewriteRows(rows.resolve("PortNoteRecord.jsonl"), row -> row.put("mood", "happy"));

        ProfileDataPorter.Imported imported = porter.importFrom(bob, export);

        assertThat(imported.leftOut()).containsExactlyInAnyOrder(
                "Data of GoneRecord, which this PIM doesn't have",
                "The mood of PortNoteRecord, which this PIM doesn't keep");
        assertThat(notesOf(bob)).hasSize(2);
    }

    // A tampered file names another tenant, or points a reference at an id that is someone else's row.
    @Test
    void aTamperedFile_cantReachAnotherPersonsRows() throws IOException {
        as(carol, () -> {
            entityManager.persist(note("carol's", null));
            return null;
        });
        Long carolsNote = (Long) notesOf(carol).getFirst().get("ID");
        aliceKeeps();
        Path export = exportOf(alice);
        Path rows = export.resolve(ProfileDataPorter.ROWS);
        rewriteRows(rows.resolve("PortNoteRecord.jsonl"), row -> row.put("profileId", carol));
        rewriteRows(rows.resolve("PortPhotoRecord.jsonl"), row -> row.put("noteId", carolsNote + 1000));

        ProfileDataPorter.Imported imported = porter.importFrom(bob, export);

        assertThat(notesOf(carol)).extracting(row -> row.get("TEXT")).containsExactly("carol's");
        assertThat(notesOf(bob)).hasSize(2);
        assertThat(jdbc.queryForObject("select count(*) from port_photo where profile_id = ? and note_id is not null",
                Integer.class, bob)).isZero();
        assertThat(imported.leftOut()).contains("Links from PortPhotoRecord to PortNoteRecord entries that weren't in the file");
    }

    @Test
    void aRowThatIsntValidHere_stopsTheImport_andLeavesTheAccountEmpty() throws IOException {
        aliceKeeps();
        Path export = exportOf(alice);
        rewriteRows(export.resolve(ProfileDataPorter.ROWS).resolve("PortNoteRecord.jsonl"),
                row -> row.put("text", "x".repeat(41)));

        assertThatThrownBy(() -> porter.importFrom(bob, export)).isInstanceOf(ImportRefused.class);
        assertThat(as(bob, importer::isEmpty)).isTrue();
    }

    @Test
    void aFileLocationThatWouldLeaveTheStorageFolder_isRefused() throws IOException {
        aliceKeeps();
        Path export = exportOf(alice);
        rewriteRows(export.resolve(ProfileDataPorter.ROWS).resolve("PortNoteRecord.jsonl"),
                row -> row.put("filePath", PortableRows.IN_STORAGE + "../profile-" + carol + "/documents/x.pdf"));

        assertThatThrownBy(() -> porter.importFrom(bob, export)).isInstanceOf(ImportRefused.class);
        assertThat(notesOf(bob)).isEmpty();
    }

    @Test
    void aFileFromANewerPim_isRefused() throws IOException {
        aliceKeeps();
        Path export = exportOf(alice);
        Path tables = export.resolve(ProfileDataPorter.ROWS).resolve(PortableRows.TABLES);
        Files.writeString(tables, Files.readString(tables).replace("\"format\" : 1", "\"format\" : 2"));

        assertThatThrownBy(() -> porter.importFrom(bob, export)).isInstanceOf(ImportRefused.class)
                .hasMessageContaining("newer PIM");
    }

    // A reference by name to an entity of a pimi this PIM doesn't have: cleared and reported.
    @Test
    void aReferenceToAnEntityThisPimDoesntHave_isClearedAndReported() {
        aliceKeeps();
        jdbc.update("update port_photo set elsewhere_id = 7 where profile_id = ?", alice);

        ProfileDataPorter.Imported imported = porter.importFrom(bob, exportOf(alice));

        assertThat(imported.leftOut()).containsExactly("Links from PortPhotoRecord to NotInstalledRecord entries that weren't in the file");
        assertThat(jdbc.queryForObject("select count(*) from port_photo where profile_id = ? and elsewhere_id is not null",
                Integer.class, bob)).isZero();
    }

    @Test
    void referenceLikeFieldsNobodyMarked_areListed() {
        assertThat(PortableReferences.unmarked(entityManager.getMetamodel())).containsExactly("PortLinkRecord.looseId");
        assertThat(PortableReferences.unmarkedInPackage("com.knoden.pim.storage.portable.porttest")).containsExactly("PortLinkRecord.looseId");
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static void rewriteRows(Path file, java.util.function.Consumer<ObjectNode> change) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String line : Files.readAllLines(file)) {
            ObjectNode row = (ObjectNode) MAPPER.readTree(line);
            change.accept(row);
            lines.add(MAPPER.writeValueAsString(row));
        }
        Files.write(file, lines);
    }

    private static void rewriteTables(Path rows, java.util.function.Consumer<ObjectNode> change) throws IOException {
        Path file = rows.resolve(PortableRows.TABLES);
        ObjectNode root = (ObjectNode) MAPPER.readTree(file.toFile());
        change.accept((ObjectNode) root.get("tables"));
        MAPPER.writeValue(file.toFile(), root);
    }

    // Found live (2026-12-02): Mail's done-marks name their account by id, and the database removes
    // them with it; deleting the account first left the purge's own delete of the mark finding
    // nothing, and the whole erase failed. Rows that name others by id go first.
    @Test
    void erasing_removesRowsThatNameOthersById_first_soADatabaseCascadeLeavesNothingHalfDone() {
        jdbc.execute("alter table port_photo add constraint port_photo_note_cascade foreign key (note_id) "
                + "references port_note(id) on delete cascade");
        try {
            aliceKeeps();

            as(alice, () -> new com.knoden.pim.storage.database.TenantRowPurger(entityManager).removeAll(alice));

            assertThat(jdbc.queryForObject("select count(*) from port_photo where profile_id = ?", Integer.class, alice)).isZero();
            assertThat(jdbc.queryForObject("select count(*) from port_note where profile_id = ?", Integer.class, alice)).isZero();
        } finally {
            jdbc.execute("alter table port_photo drop constraint port_photo_note_cascade");
        }
    }

    // -------------------------------------------------------------------------
    @SpringBootApplication(scanBasePackages = {"com.knoden.pim.storage.portable", "com.knoden.pim.profile"})
    @Import({TenantConfiguration.class, ProfileDataPorter.class})
    static class TestConfig {

        @Bean
        RecordingStep recordingStep() {
            return new RecordingStep();
        }

        @Bean
        DefaultFileStorage fileStorage(CurrentProfile currentProfile) throws IOException {
            return new DefaultFileStorage(FILES.toString(), 1024 * 1024, currentProfile);
        }
    }

    /** An app's step: told where alice's first note went. */
    static class RecordingStep implements PortableImportStep {
        final List<Object> seen = new ArrayList<>();
        Object oldId;

        @Override
        public void afterRowsImported(MovedIds ids) {
            seen.clear();
            ids.newIdOf(PortNoteRecord.class, oldId).ifPresent(seen::add);
            assertThat(ids.newIdOf(PortNoteRecord.class, -1L)).isEmpty();
        }
    }

    static final Path FILES = createFilesFolder();

    private static Path createFilesFolder() {
        try {
            return Files.createTempDirectory("porter-files");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
