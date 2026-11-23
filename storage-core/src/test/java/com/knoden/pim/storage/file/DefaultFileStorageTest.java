package com.knoden.pim.storage.file;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DefaultFileStorageTest {

    @TempDir
    Path root;

    private final SwitchableProfile profile = new SwitchableProfile();
    private DefaultFileStorage storage;

    @BeforeEach
    void setUp() {
        profile.id = "alice";
        storage = new DefaultFileStorage(root.toString(), 1024, profile);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void storedFileReadsBackAndIsReplacedByTheNextStore() {
        assertThat(storage.store("notes", "exports/trip.md", bytes("first"))).isEqualTo(5);
        storage.store("notes", "exports/trip.md", bytes("second"));

        assertThat(storage.read("notes", "exports/trip.md")).isEqualTo(bytes("second"));
        assertThat(root.resolve("profile-alice/notes/exports/trip.md")).exists();
    }

    @Test
    void eachProfileAndEachAppSeesOnlyItsOwnFiles() {
        storage.store("notes", "a.txt", bytes("alice's"));

        profile.id = "bob";
        assertThatThrownBy(() -> storage.read("notes", "a.txt")).isInstanceOf(FileRefused.class)
                .hasMessage("There's no such file.");
        assertThat(storage.list("notes", "")).isEmpty();

        profile.id = "alice";
        assertThatThrownBy(() -> storage.read("diary", "a.txt")).isInstanceOf(FileRefused.class);
        assertThat(storage.list("notes", "")).containsExactly("a.txt");
    }

    @Test
    void aHouseholdScopeKeepsTheHouseholdsFilesApart() {
        UUID household = UUID.randomUUID();
        TenantScope.callAs(household, () -> storage.store("finance", "joint.csv", bytes("shared")));

        assertThat(root.resolve("household-" + household + "/finance/joint.csv")).exists();
        assertThat(storage.list("finance", "")).isEmpty();
        assertThat(TenantScope.callAs(household, () -> storage.read("finance", "joint.csv"))).isEqualTo(bytes("shared"));
    }

    @Test
    void withNobodySignedInNothingIsStored() {
        profile.id = null;

        assertThatThrownBy(() -> storage.store("notes", "a.txt", bytes("x"))).isInstanceOf(FileRefused.class)
                .hasMessage("Nobody is signed in, so there is nowhere to keep files.");
        assertThat(root).isEmptyDirectory();
    }

    @Test
    void aProfileInAReservedNamespaceIsRefused() {
        profile.id = "household:" + UUID.randomUUID();

        assertThatThrownBy(() -> storage.store("notes", "a.txt", bytes("x"))).isInstanceOf(IllegalStateException.class);
        assertThat(root).isEmptyDirectory();
    }

    @Test
    void profileIdsThatDifferOnlyInCaseNeverShareAFolder() {
        profile.id = "Sam";
        storage.store("notes", "a.txt", bytes("upper"));
        profile.id = "sam";

        assertThatThrownBy(() -> storage.read("notes", "a.txt")).isInstanceOf(FileRefused.class);
        assertThat(com.knoden.pim.storage.config.StorageOwner.folderName("Sam")).startsWith("profile~").hasSize("profile~".length() + 64);
    }

    @Test
    void withoutAStorageFolderEveryRequestIsRefused() {
        DefaultFileStorage unset = new DefaultFileStorage("", 1024, profile);

        assertThatThrownBy(() -> unset.store("notes", "a.txt", bytes("x"))).isInstanceOf(FileRefused.class)
                .hasMessage("File storage isn't set up on this installation.");
        assertThatThrownBy(() -> unset.list("notes", "")).isInstanceOf(FileRefused.class);
    }

    @Test
    void aRelativeStorageFolderStopsTheStart() {
        assertThatThrownBy(() -> new DefaultFileStorage("relative/files", 1024, profile))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/etc/passwd", "../escape.txt", "a/../../escape.txt", "a//b.txt", "a/./b.txt",
            "folder/", "back\\slash.txt", "c:drive.txt", "star*.txt", "CON", "nul.txt", "Lpt1.log",
            "trailing.", "trailing ", ".pim-tmp-x", "line\nbreak.txt", ""})
    void namesThatCouldEscapeOrMisbehaveAreRefused(String path) {
        assertThatThrownBy(() -> storage.store("notes", path, bytes("x"))).isInstanceOf(FileRefused.class)
                .hasMessage("That file name isn't allowed.");
        assertThat(root).isEmptyDirectory();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Notes", "../x", "", "a b", "x123456789x123456789x123456789x123456789x123456789x123456789xxxxx"})
    void appNamesOutsideThePatternAreRefused(String context) {
        assertThatThrownBy(() -> storage.store(context, "a.txt", bytes("x"))).isInstanceOf(FileRefused.class)
                .hasMessage("That app can't keep files.");
    }

    @Test
    void ordinaryNamesWithSpacesAndAccentsAreKept() {
        storage.store("documents", "Résumé 2026/Lettre d'été.pdf", bytes("pdf"));

        assertThat(storage.list("documents", "")).containsExactly("Résumé 2026/Lettre d'été.pdf");
    }

    @Test
    void aLinkInsideTheStorageFolderIsNeverFollowed() throws Exception {
        Path outside = Files.createTempDirectory("pim-outside");
        try {
            Files.createDirectories(root.resolve("profile-alice/notes"));
            Files.createSymbolicLink(root.resolve("profile-alice/notes/out"), outside);
            Files.writeString(outside.resolve("secret.txt"), "secret");

            assertThatThrownBy(() -> storage.read("notes", "out/secret.txt")).isInstanceOf(FileRefused.class);
            assertThatThrownBy(() -> storage.store("notes", "out/new.txt", bytes("x"))).isInstanceOf(FileRefused.class);
            assertThat(storage.list("notes", "")).isEmpty();
            assertThat(outside.resolve("new.txt")).doesNotExist();
        } finally {
            Files.deleteIfExists(outside.resolve("secret.txt"));
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void locateNamesTheStoredFileAndOnlyAnExistingOne() {
        storage.store("author", "exports/Book.pdf", bytes("pdf"));

        assertThat(storage.locate("author", "exports/Book.pdf"))
                .isEqualTo(root.resolve("profile-alice/author/exports/Book.pdf").toAbsolutePath());
        assertThatThrownBy(() -> storage.locate("author", "exports/Other.pdf")).isInstanceOf(FileRefused.class)
                .hasMessage("There's no such file.");
        assertThatThrownBy(() -> storage.locate("author", "exports")).isInstanceOf(FileRefused.class);
        profile.id = "bob";
        assertThatThrownBy(() -> storage.locate("author", "exports/Book.pdf")).isInstanceOf(FileRefused.class);
    }

    @Test
    void tooLargeFilesAreRefused() {
        assertThatThrownBy(() -> storage.store("notes", "big.bin", new byte[1025])).isInstanceOf(FileRefused.class)
                .hasMessageContaining("too large");
    }

    @Test
    void listingIsSortedRecursiveAndScopedToTheFolder() {
        storage.store("notes", "b.txt", bytes("b"));
        storage.store("notes", "exports/z.md", bytes("z"));
        storage.store("notes", "exports/a.md", bytes("a"));

        assertThat(storage.list("notes", "")).containsExactly("b.txt", "exports/a.md", "exports/z.md");
        assertThat(storage.list("notes", "exports")).containsExactly("exports/a.md", "exports/z.md");
        assertThat(storage.list("notes", "missing")).isEmpty();
    }

    @Test
    void deleteRemovesTheFileAndDeletingAgainSucceeds() {
        storage.store("notes", "a.txt", bytes("x"));

        storage.delete("notes", "a.txt");
        storage.delete("notes", "a.txt");

        assertThat(storage.list("notes", "")).isEmpty();
    }

    @Test
    void foldersAreNotFiles() {
        storage.store("notes", "exports/a.md", bytes("a"));

        assertThatThrownBy(() -> storage.read("notes", "exports")).isInstanceOf(FileRefused.class)
                .hasMessage("That's a folder, not a file.");
        assertThatThrownBy(() -> storage.delete("notes", "exports")).isInstanceOf(FileRefused.class);
        assertThatThrownBy(() -> storage.store("notes", "exports", bytes("x"))).isInstanceOf(FileRefused.class);
        assertThatThrownBy(() -> storage.store("notes", "exports/a.md/b.md", bytes("x"))).isInstanceOf(FileRefused.class);
    }

    @Test
    void foldersAndFilesAreOwnerOnly() throws Exception {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        storage.store("notes", "exports/a.md", bytes("a"));

        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(root.resolve("profile-alice"))))
                .isEqualTo("rwx------");
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(root.resolve("profile-alice/notes/exports"))))
                .isEqualTo("rwx------");
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(root.resolve("profile-alice/notes/exports/a.md"))))
                .isEqualTo("rw-------");
    }

    static final class SwitchableProfile implements CurrentProfile {
        private volatile String id;

        void setId(String id) {
            this.id = id;
        }

        @Override
        public String profileId() {
            return id;
        }

        @Override
        public Optional<String> boundProfileId() {
            return Optional.ofNullable(id);
        }
    }
}
