package com.knoden.pim.storage.file;

import com.knoden.pim.storage.file.DefaultFileStorageTest.SwitchableProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Files kept once per content, with the name each is shown under, within space limits. */
class KeptFilesTest {

    @TempDir
    Path root;

    private final SwitchableProfile profile = new SwitchableProfile();
    private DefaultFileStorage storage;

    @BeforeEach
    void setUp() {
        profile.setId("rivera");
        storage = new DefaultFileStorage(root.toString(), 1024 * 1024, profile);
    }

    private static InputStream text(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private KeptFile keep(String content, String name) {
        return storage.keep("documents", "uploads", "pdf", name, text(content), 1000, 10_000);
    }

    @Test
    void aFileIsKeptUnderItsHash_withTheNameItIsShownUnder() {
        KeptFile kept = keep("the lease", "Lease.pdf");

        assertThat(kept.path()).matches("uploads/[0-9a-f]{64}\\.pdf");
        assertThat(kept.size()).isEqualTo(9);
        assertThat(kept.shownName()).isEqualTo("Lease.pdf");
        assertThat(Path.of(kept.location())).isEqualTo(root.resolve("profile-rivera/documents/" + kept.path()).toAbsolutePath());
        assertThat(storage.list("documents", "uploads")).containsExactly(kept.path());
    }

    @Test
    void theSameContentIsKeptOnce_andAnotherFileTakesTheNextFreeName() {
        KeptFile first = keep("the lease", "Lease.pdf");
        KeptFile again = keep("the lease", "Other name.pdf");
        KeptFile second = keep("another lease", "Lease.pdf");

        assertThat(again.path()).isEqualTo(first.path());
        assertThat(again.shownName()).isEqualTo("Lease.pdf");
        assertThat(second.shownName()).isEqualTo("Lease (2).pdf");
        assertThat(storage.list("documents", "uploads")).hasSize(2);
    }

    @Test
    void tooLarge_empty_orOverTheFolderLimit_isRefused_andLeavesNothing() {
        assertThatThrownBy(() -> keep("x".repeat(1001), "big.pdf")).isInstanceOf(FileRefused.class).hasMessageContaining("larger");
        assertThatThrownBy(() -> keep("", "empty.pdf")).isInstanceOf(FileRefused.class).hasMessage("That file is empty.");
        storage.keep("documents", "uploads", "pdf", "a.pdf", text("a".repeat(900)), 1000, 1000);
        assertThatThrownBy(() -> storage.keep("documents", "uploads", "pdf", "b.pdf", text("b".repeat(200)), 1000, 1000))
                .isInstanceOf(FileRefused.class).hasMessageContaining("full");

        assertThat(storage.list("documents", "uploads")).hasSize(1);
        try (var left = Files.list(root.resolve("profile-rivera/documents/uploads"))) {
            assertThat(left.map(p -> p.getFileName().toString())).noneMatch(n -> n.startsWith(".pim-tmp-"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Test
    void aBadExtensionIsRefused() {
        assertThatThrownBy(() -> storage.keep("documents", "uploads", "../pdf", "x", text("x"), 1000, 1000))
                .isInstanceOf(FileRefused.class);
    }

    @Test
    void describe_namesOnlyThisOwnersKeptFiles() throws Exception {
        KeptFile mine = keep("the lease", "Lease.pdf");
        Path stray = Files.writeString(root.resolve("stray.pdf"), "x");
        profile.setId("kim");
        KeptFile theirs = keep("kim's lease", "Lease.pdf");
        profile.setId("rivera");

        List<FileStorage.KeptFileInfo> described = storage.describe("documents",
                List.of(mine.location(), theirs.location(), stray.toString(), "relative.pdf", mine.location() + "/../x"));

        assertThat(described).containsExactly(new FileStorage.KeptFileInfo(mine.location(), mine.path(), "Lease.pdf"));
        assertThat(storage.describe("diary", List.of(mine.location()))).isEmpty();
    }

    @Test
    void findByShownName_findsOnlyThisOwnersFile() {
        KeptFile mine = keep("the lease", "Lease.pdf");

        assertThat(storage.findByShownName("documents", "uploads", "Lease.pdf")).contains(mine.location());
        assertThat(storage.findByShownName("documents", "uploads", "Other.pdf")).isEmpty();
        assertThat(storage.findByShownName("documents", "uploads", Path.of(mine.location()).getFileName().toString()))
                .contains(mine.location());
        profile.setId("kim");
        assertThat(storage.findByShownName("documents", "uploads", "Lease.pdf")).isEmpty();
    }
}
