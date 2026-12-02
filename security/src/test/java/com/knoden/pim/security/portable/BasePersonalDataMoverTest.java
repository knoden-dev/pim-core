package com.knoden.pim.security.portable;

import com.knoden.pim.events.messages.ProfileMessage;
import com.knoden.pim.security.backup.PortableArchive;
import com.knoden.pim.security.portable.BasePersonalDataMover.Edition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static com.knoden.pim.security.portable.BasePersonalDataMover.EXTENSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Moving a person's data, with pim-core's parts played here (storage writes a row file and a file,
 * memory a memory file, as the real modules do in their subfolders) and an edition's side kept to
 * folders and a record of what was done with secrets.
 */
class BasePersonalDataMoverTest {

    private static final char[] PASS = "correct horse battery".toCharArray();

    @TempDir Path home;

    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    /** The edition's secrets, as a mock to verify against. */
    private final Secrets secrets = mock(Secrets.class);
    private final List<Object> sent = new ArrayList<>();
    /** What each profile has, as the parts see it: a note's text, per profile. */
    private final java.util.Map<String, String> notes = new java.util.HashMap<>();
    private final Set<String> failing = new HashSet<>();
    private final Set<String> silent = new HashSet<>();
    private BasePersonalDataMover mover;
    private int exports;

    /** What an edition does with secrets, as the hooks call it. */
    interface Secrets {
        List<PersonalSecret> of(String profileId);
        List<String> bringIn(String profileId, List<PersonalSecret> secrets);
        void dropStaged(String profileId);
        void dropTokens(String profileId);
    }

    @BeforeEach
    void setUp() {
        mover = mover(1_000_000);
        doAnswer(invocation -> {
            Object message = invocation.getArgument(0);
            sent.add(message);
            play(message);
            return null;
        }).when(publisher).publishEvent(any(Object.class));
        when(secrets.bringIn(any(), anyList())).thenReturn(List.of());
    }

    private BasePersonalDataMover mover(long maxProfileFileBytes) {
        return new BasePersonalDataMover(publisher, null, new PortableArchive.Limits(10_000_000, 1_000_000, 100),
                maxProfileFileBytes, Duration.ofMillis(300), Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC),
                new Edition("test", "PIM Test", "1.0")) {
            @Override protected Path newWork() throws IOException { return Files.createTempDirectory(home, "work"); }
            @Override protected List<PersonalSecret> secretsOf(String profileId) { return secrets.of(profileId); }
            @Override protected List<String> bringInSecrets(String profileId, List<PersonalSecret> moved) { return secrets.bringIn(profileId, moved); }
            @Override protected void dropStagedSecrets(String profileId) { secrets.dropStaged(profileId); }
            @Override protected void dropReplacedSecrets(String profileId) { secrets.dropTokens(profileId); }
            @Override protected Path restoreBackupTarget(String profileId) { return exportTarget(); }
        };
    }

    private Path exportTarget() {
        return home.resolve("export-" + (++exports) + EXTENSION);
    }


    /** pim-core's storage and memory, as far as these tests need them. */
    private void play(Object message) throws IOException {
        if (message instanceof ProfileMessage.Export export) {
            Path folder = Path.of(export.folder());
            for (String part : BasePersonalDataMover.PARTS) {
                if (silent.contains(part)) continue;
                if (!failing.contains(part)) {
                    Path own = Files.createDirectories(folder.resolve(part));
                    Files.writeString(own.resolve(part + ".jsonl"), notes.getOrDefault(export.profileId(), ""));
                    if (part.equals(ProfileMessage.Erased.STORAGE)) {
                        Files.createDirectories(own.resolve("files/notes"));
                        Files.write(own.resolve("files/notes/photo.jpg"), new byte[100]);
                    }
                }
                mover.onExported(new ProfileMessage.Exported(export.correlationId(), export.profileId(), part,
                        failing.contains(part) ? "Broken" : null));
            }
        } else if (message instanceof ProfileMessage.Erase erase) {
            notes.remove(erase.profileId());
            for (String part : BasePersonalDataMover.PARTS) {
                mover.onErased(new ProfileMessage.Erased(erase.correlationId(), erase.profileId(), part,
                        failing.contains("erase") ? "Broken" : null));
            }
        } else if (message instanceof ProfileMessage.Import request) {
            Path folder = Path.of(request.folder());
            boolean refuse = notes.containsKey(request.profileId());
            for (String part : BasePersonalDataMover.PARTS) {
                if (silent.contains(part)) continue;
                if (!refuse && part.equals(ProfileMessage.Erased.STORAGE)) {
                    notes.put(request.profileId(), Files.readString(folder.resolve(part).resolve(part + ".jsonl")));
                }
                mover.onImported(new ProfileMessage.Imported(request.correlationId(), request.profileId(), part,
                        refuse ? "This account already has data." : null,
                        part.equals(ProfileMessage.Erased.STORAGE) ? List.of("Table HoloRecord") : List.of()));
            }
        }
    }

    /** A copy of {@code export}, to bring in (the file brought in is left as it is). */
    private Path sent(String profileId, Path export) throws IOException {
        Path file = home.resolve("sent-" + profileId + "-" + UUID.randomUUID() + EXTENSION);
        Files.copy(export, file);
        return file;
    }

    @Test
    void anExport_comesInto_anotherAccount_withWhatItHeld() throws IOException {
        notes.put("alice", "Alice's note");

        BasePersonalDataMover.Outcome exported = mover.export("alice", PASS, false, exportTarget());
        BasePersonalDataMover.Outcome imported = mover.importFile("bob", sent("bob", exported.export()), PASS, false);

        assertThat(exported.done()).isTrue();
        assertThat(exported.export()).exists();
        assertThat(imported.failure()).isNull();
        assertThat(notes).containsEntry("bob", "Alice's note");
        assertThat(imported.leftOut()).containsExactly("Table HoloRecord");
        verify(secrets, never()).of(any());
        verify(secrets).bringIn("bob", List.of());
        verify(secrets).dropStaged("bob");
        try (Stream<Path> left = Files.list(home)) {
            assertThat(left.map(p -> p.getFileName().toString())).noneMatch(name -> name.startsWith("work"));
        }
    }

    @Test
    void secrets_goAlongOnlyWhenChosen_andComeInThroughTheSecrets() throws IOException {
        List<PersonalSecret> alices = List.of(new PersonalSecret("im", 7L, "t0k3n"),
                new PersonalSecret("ai-key", null, "ollama-key"));
        when(secrets.of("alice")).thenReturn(alices);

        Path export = mover.export("alice", PASS, true, exportTarget()).export();
        mover.importFile("bob", sent("bob", export), PASS, false);

        verify(secrets).bringIn("bob", alices);
    }

    @Test
    void anotherPassphrase_bringsNothingIn() throws IOException {
        Path export = mover.export("alice", PASS, false, exportTarget()).export();
        sent.clear();

        BasePersonalDataMover.Outcome outcome = mover.importFile("bob", sent("bob", export), "not the one".toCharArray(), false);

        assertThat(outcome.failure()).isEqualTo("That passphrase doesn't open this file.");
        assertThat(sent).isEmpty();
    }

    @Test
    void aPartThatFails_orDoesntAnswer_makesNoFile() throws IOException {
        failing.add(ProfileMessage.Erased.MEMORY);
        assertThat(mover.export("alice", PASS, false, exportTarget()).failure()).contains("couldn't be gathered");
        failing.clear();
        silent.add(ProfileMessage.Erased.MEMORY);
        assertThat(mover.export("alice", PASS, false, exportTarget()).failure()).contains("couldn't be gathered");

        try (Stream<Path> left = Files.list(home)) {
            assertThat(left.map(p -> p.getFileName().toString())).noneMatch(name -> name.endsWith(EXTENSION) || name.endsWith(".part"));
        }
    }

    @Test
    void intoAnAccountThatHasData_isRefused_byTheParts() throws IOException {
        notes.put("alice", "Alice's note");
        notes.put("bob", "Bob's own");
        Path export = mover.export("alice", PASS, false, exportTarget()).export();

        BasePersonalDataMover.Outcome outcome = mover.importFile("bob", sent("bob", export), PASS, false);

        assertThat(outcome.failure()).isEqualTo("This account already has data.");
        assertThat(notes).containsEntry("bob", "Bob's own");
        verify(secrets).dropStaged("bob");
    }

    @Test
    void restore_savesWhatIsThereFirst_thenErases_thenBringsIn() throws IOException {
        notes.put("alice", "Alice's old note");
        Path backup = mover.export("alice", PASS, false, exportTarget()).export();
        Path backupCopy = home.resolve("backup.pim-export");
        Files.copy(backup, backupCopy);
        notes.put("alice", "Alice's newer note");
        sent.clear();

        BasePersonalDataMover.Outcome outcome = mover.importFile("alice", sent("alice", backupCopy), PASS, true);

        assertThat(outcome.failure()).isNull();
        assertThat(notes).containsEntry("alice", "Alice's old note");
        assertThat(sent).extracting(Object::getClass).map(Class::getSimpleName).containsExactly("Export", "Erase", "Import");
        InOrder order = inOrder(secrets);
        order.verify(secrets).of("alice");
        order.verify(secrets).dropTokens("alice");
        order.verify(secrets).bringIn(eq("alice"), anyList());
        assertThat(outcome.export()).isNotNull().exists();
        // The automatic export holds the newer note, under the same passphrase.
        notes.remove("bob");
        mover.importFile("bob", sent("bob", outcome.export()), PASS, false);
        assertThat(notes).containsEntry("bob", "Alice's newer note");
    }

    @Test
    void restore_whoseEraseFails_bringsNothingIn() throws IOException {
        notes.put("alice", "Alice's note");
        Path export = mover.export("alice", PASS, false, exportTarget()).export();
        Path copy = home.resolve("copy.pim-export");
        Files.copy(export, copy);
        failing.add("erase");
        sent.clear();

        BasePersonalDataMover.Outcome outcome = mover.importFile("alice", sent("alice", copy), PASS, true);

        assertThat(outcome.done()).isFalse();
        assertThat(sent).extracting(Object::getClass).map(Class::getSimpleName).containsExactly("Export", "Erase");
        verify(secrets, never()).dropTokens(any());
        assertThat(outcome.export()).isNotNull();
    }

    @Test
    void moreFilesThanAnAccountMayKeep_isRefused() throws IOException {
        Path export = mover.export("alice", PASS, false, exportTarget()).export();

        BasePersonalDataMover.Outcome outcome = mover(50).importFile("bob", sent("bob", export), PASS, false);

        assertThat(outcome.failure()).isEqualTo("This file holds more files than an account here may keep.");
    }

    @Test
    void aFileFromANewerPim_orWithoutAManifest_isRefused() throws IOException {
        Path folder = Files.createDirectories(home.resolve("hand/edition"));
        Files.writeString(folder.resolve(BasePersonalDataMover.MANIFEST), "{\"format\":2}");
        Path newer = home.resolve("newer.pim-export");
        try (OutputStream out = Files.newOutputStream(newer)) {
            PortableArchive.write(home.resolve("hand"), out, PASS);
        }
        Files.delete(folder.resolve(BasePersonalDataMover.MANIFEST));
        Files.writeString(folder.resolve("other.txt"), "x");
        Path none = home.resolve("none.pim-export");
        try (OutputStream out = Files.newOutputStream(none)) {
            PortableArchive.write(home.resolve("hand"), out, PASS);
        }

        assertThat(mover.importFile("bob", sent("bob", newer), PASS, false).failure()).contains("newer PIM");
        assertThat(mover.importFile("bob", sent("bob", none), PASS, false).failure()).isEqualTo("This file isn't a PIM export.");
    }

    @Test
    void answersForOtherRuns_orOtherPeople_areIgnored() {
        mover.onExported(new ProfileMessage.Exported(UUID.randomUUID(), "alice", ProfileMessage.Erased.STORAGE, null));
        mover.onImported(new ProfileMessage.Imported(null, "alice", ProfileMessage.Erased.STORAGE, null, null));
    }
}
