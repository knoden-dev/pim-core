package com.knoden.pim.workspaces.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import static com.knoden.pim.workspaces.catalog.CatalogKeys.catalog;
import static com.knoden.pim.workspaces.catalog.CatalogKeys.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiInstallerTest {

    @TempDir
    Path tempDir;

    private final CatalogKeys publisher = CatalogKeys.p256();

    @Test
    void theBuildTheCatalogVouchesFor_isInstalledAndTrusted() throws IOException {
        Path fetched = write("fetched.pimi", "diary build 1");
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)));
        Path pimis = tempDir.resolve("pimis");
        Path trustFile = tempDir.resolve("installed-trust.properties");

        Path installed = new PimiInstaller(pimis, new InstalledPimiTrust(trustFile)).install(catalog, "diary", fetched);

        assertThat(installed).isEqualTo(pimis.resolve("diary.pimi"));
        assertThat(Files.readString(installed)).isEqualTo("diary build 1");
        assertThat(InstalledPimiTrust.read(trustFile)).containsEntry("diary", sha256Hex(fetched));
        assertThat(leftovers(pimis)).isEmpty();
    }

    @Test
    void aFileThatIsntTheVouchedBuild_leavesNoFileAndNoTrust() throws IOException {
        Path vouched = write("vouched.pimi", "diary build 1");
        Path fetched = write("fetched.pimi", "something else");
        PimiCatalog catalog = verified(entry("diary", sha256Hex(vouched)));
        Path pimis = tempDir.resolve("pimis");
        Path trustFile = tempDir.resolve("installed-trust.properties");

        assertThatThrownBy(() -> new PimiInstaller(pimis, new InstalledPimiTrust(trustFile)).install(catalog, "diary", fetched))
                .isInstanceOf(PimiCatalogException.class).hasMessageContaining("isn't the build");
        assertThat(Files.exists(pimis.resolve("diary.pimi"))).isFalse();
        assertThat(Files.exists(trustFile)).isFalse();
        assertThat(leftovers(pimis)).isEmpty();
    }

    @Test
    void aPimiTheCatalogDoesntOffer_isRefused() throws IOException {
        Path fetched = write("fetched.pimi", "notes");
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)));

        assertThatThrownBy(() -> new PimiInstaller(tempDir.resolve("pimis"),
                new InstalledPimiTrust(tempDir.resolve("trust.properties"))).install(catalog, "notes", fetched))
                .isInstanceOf(PimiCatalogException.class).hasMessageContaining("doesn't offer");
    }

    @Test
    void aNewerBuild_replacesTheOldOnesTrust_andKeepsOtherPimis() throws IOException {
        Path pimis = tempDir.resolve("pimis");
        InstalledPimiTrust trust = new InstalledPimiTrust(tempDir.resolve("trust.properties"));
        Path diary1 = write("d1.pimi", "diary 1");
        Path notes = write("n.pimi", "notes 1");
        Path diary2 = write("d2.pimi", "diary 2");
        PimiInstaller installer = new PimiInstaller(pimis, trust);
        installer.install(verified(entry("diary", sha256Hex(diary1)), entry("notes", sha256Hex(notes))), "diary", diary1);
        installer.install(verified(entry("diary", sha256Hex(diary1)), entry("notes", sha256Hex(notes))), "notes", notes);

        installer.install(verified(entry("diary", sha256Hex(diary2))), "diary", diary2);

        assertThat(trust.read()).containsEntry("diary", sha256Hex(diary2)).containsEntry("notes", sha256Hex(notes)).hasSize(2);
        assertThat(Files.readString(pimis.resolve("diary.pimi"))).isEqualTo("diary 2");
    }

    private PimiCatalog verified(String... entries) {
        byte[] bytes = catalog(1, entries);
        return new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(bytes, publisher.sign(bytes));
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(tempDir.resolve(name), content, StandardCharsets.UTF_8);
    }

    private static List<Path> leftovers(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(file -> file.getFileName().toString().endsWith(".tmp")).toList();
        }
    }

    private static String sha256Hex(Path file) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
