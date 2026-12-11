package com.knoden.pim.workspaces.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static com.knoden.pim.workspaces.catalog.CatalogKeys.catalog;
import static com.knoden.pim.workspaces.catalog.CatalogKeys.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiCatalogSignerTest {

    private static final char[] PASSPHRASE = "correct horse battery".toCharArray();

    @TempDir
    Path dir;

    @Test
    void aCatalogSignedWithAGeneratedKey_verifiesUnderItsPublicKey() throws IOException {
        Path key = dir.resolve("catalog-key.pem");
        String publicKey = PimiCatalogSigner.generateKey(key, PASSPHRASE);
        byte[] bytes = catalog(4, entry("diary", "ab".repeat(32)));

        byte[] signature = PimiCatalogSigner.sign(bytes, key, PASSPHRASE);

        assertThat(new PimiCatalogVerifier(List.of(publicKey)).verify(bytes, signature).sequence()).isEqualTo(4);
        assertThat(Files.readString(Path.of(key + ".pub")).strip()).isEqualTo(publicKey);
    }

    @Test
    void thePrivateKeyIsWrittenEncryptedAndOwnerOnly() throws IOException {
        Path key = dir.resolve("catalog-key.pem");
        PimiCatalogSigner.generateKey(key, PASSPHRASE);

        String pem = Files.readString(key, StandardCharsets.US_ASCII);
        assertThat(pem).startsWith("-----BEGIN ENCRYPTED PRIVATE KEY-----").doesNotContain("BEGIN PRIVATE KEY");
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(key))).isEqualTo("rw-------");
        }
    }

    @Test
    void theWrongPassphrase_signsNothing() throws IOException {
        Path key = dir.resolve("catalog-key.pem");
        PimiCatalogSigner.generateKey(key, PASSPHRASE);
        byte[] bytes = catalog(1, entry("diary", "ab".repeat(32)));

        assertThatThrownBy(() -> PimiCatalogSigner.sign(bytes, key, "wrong passphrase!".toCharArray()))
                .isInstanceOf(PimiCatalogException.class).hasMessageContaining("passphrase");
    }

    @Test
    void anExistingKey_isNeverOverwritten() throws IOException {
        Path key = dir.resolve("catalog-key.pem");
        PimiCatalogSigner.generateKey(key, PASSPHRASE);
        String before = Files.readString(key);

        assertThatThrownBy(() -> PimiCatalogSigner.generateKey(key, PASSPHRASE)).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(Files.readString(key)).isEqualTo(before);
    }

    @Test
    void aShortPassphrase_isRefused() {
        assertThatThrownBy(() -> PimiCatalogSigner.generateKey(dir.resolve("k.pem"), "short".toCharArray()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.exists(dir.resolve("k.pem"))).isFalse();
    }

    @Test
    void aCatalogAnApplicationWouldRefuse_isNotSigned() throws IOException {
        Path key = dir.resolve("catalog-key.pem");
        PimiCatalogSigner.generateKey(key, PASSPHRASE);

        assertThatThrownBy(() -> PimiCatalogSigner.sign(catalog(1, entry("diary", "not-a-hash")), key, PASSPHRASE))
                .isInstanceOf(PimiCatalogException.class);
    }

    @Test
    void aPaidPimiWithNoReleaseDate_isNotSigned() throws IOException {
        Path key = dir.resolve("catalog-key.pem");
        PimiCatalogSigner.generateKey(key, PASSPHRASE);

        assertThatThrownBy(() -> PimiCatalogSigner.sign(catalog(1, entry("alpha", "ab".repeat(32)), "pimi.alpha.licence=paid"),
                key, PASSPHRASE))
                .isInstanceOf(PimiCatalogException.class).hasMessage("'alpha' is paid but has no released date");
    }

    @Test
    void aLicenceSignedWithALicenceKey_isImported() throws IOException {
        Path key = dir.resolve("licence-key.pem");
        String publicKey = PimiCatalogSigner.generateKey(key, PASSPHRASE);
        byte[] licence = PimiLicenceTest.licence("lic-1", "alpha", "2027-12-07");

        byte[] signature = PimiLicenceSigner.sign(licence, key, PASSPHRASE);

        PimiLicenceStore store = new PimiLicenceStore(dir.resolve("licences"), new PimiLicenceVerifier(List.of(publicKey)));
        assertThat(store.importSigned(PimiCatalogStore.signedForm(licence, signature)).id()).isEqualTo("lic-1");
    }

    @Test
    void aLicenceAnApplicationWouldRefuse_isNotSigned() throws IOException {
        Path key = dir.resolve("licence-key.pem");
        PimiCatalogSigner.generateKey(key, PASSPHRASE);

        assertThatThrownBy(() -> PimiLicenceSigner.sign(PimiLicenceTest.licence("lic-1", "alpha", "someday"), key, PASSPHRASE))
                .isInstanceOf(PimiLicenceException.class);
        assertThatThrownBy(() -> PimiLicenceSigner.sign(PimiLicenceTest.licence("lic-1", "alpha", "2027-12-07"), key,
                "wrong passphrase!".toCharArray()))
                .isInstanceOf(PimiLicenceException.class).hasMessageContaining("passphrase");
    }
}
