package com.knoden.pim.workspaces.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static com.knoden.pim.workspaces.catalog.PimiLicenceTest.licence;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiLicenceStoreTest {

    @TempDir
    Path dir;

    private final CatalogKeys issuer = CatalogKeys.p256();

    private PimiLicenceStore store() {
        return new PimiLicenceStore(dir.resolve("licences"), new PimiLicenceVerifier(List.of(issuer.publicKey())));
    }

    private byte[] signed(byte[] licence) {
        return PimiCatalogStore.signedForm(licence, issuer.sign(licence));
    }

    @Test
    void anImportedLicence_isKeptAndCounts() {
        PimiLicenceStore store = store();

        PimiLicence licence = store.importSigned(signed(licence("lic-1", "alpha", "2027-12-07")));

        assertThat(licence.id()).isEqualTo("lic-1");
        assertThat(Files.isRegularFile(dir.resolve("licences/lic-1.licence"))).isTrue();
        assertThat(store().licences()).extracting(PimiLicence::id).containsExactly("lic-1");
        assertThat(store().updatesUntil("alpha")).contains(LocalDate.of(2027, 12, 7));
        assertThat(store().updatesUntil("gamma")).isEmpty();
    }

    @Test
    void aRenewal_extendsUpdates_andTheOlderFileStillCountsForWhatItAloneCovers() {
        PimiLicenceStore store = store();
        store.importSigned(signed(licence("lic-1", "alpha, gamma", "2027-12-07")));
        store.importSigned(signed(licence("lic-2", "alpha", "2028-12-07")));

        assertThat(store.updatesUntil("alpha")).contains(LocalDate.of(2028, 12, 7));
        assertThat(store.updatesUntil("gamma")).contains(LocalDate.of(2027, 12, 7));
        assertThat(store.licences()).extracting(PimiLicence::id).containsExactly("lic-2", "lic-1");
    }

    @Test
    void theSameFileTwice_isAccepted() {
        PimiLicenceStore store = store();
        byte[] file = signed(licence("lic-1", "alpha", "2027-12-07"));
        store.importSigned(file);

        assertThat(store.importSigned(file).id()).isEqualTo("lic-1");
        assertThat(store.licences()).hasSize(1);
    }

    @Test
    void aDifferentLicenceUnderAKeptId_isRefused() {
        PimiLicenceStore store = store();
        store.importSigned(signed(licence("lic-1", "alpha", "2027-12-07")));

        assertThatThrownBy(() -> store.importSigned(signed(licence("lic-1", "alpha", "2030-12-07"))))
                .isInstanceOf(PimiLicenceException.class).hasMessageContaining("already here");
        assertThat(store.updatesUntil("alpha")).contains(LocalDate.of(2027, 12, 7));
    }

    @Test
    void aLicenceNotSignedByTheIssuer_isntKept() {
        byte[] licence = licence("lic-1", "alpha", "2027-12-07");
        byte[] forged = PimiCatalogStore.signedForm(licence, CatalogKeys.p256().sign(licence));

        assertThatThrownBy(() -> store().importSigned(forged)).isInstanceOf(PimiLicenceException.class);
        assertThat(Files.exists(dir.resolve("licences/lic-1.licence"))).isFalse();
    }

    @Test
    void aFileWithNoSignatureLine_isRefused() {
        assertThatThrownBy(() -> store().importSigned("licence.format=1".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(PimiLicenceException.class).hasMessageContaining("no signature line");
    }

    // Pushing updates-until forward by editing the kept file makes it no licence at all.
    @Test
    void aKeptLicenceEditedOnDisk_nolongerCounts() throws IOException {
        PimiLicenceStore store = store();
        store.importSigned(signed(licence("lic-1", "alpha", "2027-12-07")));
        Path file = dir.resolve("licences/lic-1.licence");
        Files.writeString(file, Files.readString(file).replace("2027-12-07", "2099-12-07"));

        assertThat(store.licences()).isEmpty();
        assertThat(store.updatesUntil("alpha")).isEmpty();
    }

    @Test
    void aCopyUnderAnotherName_countsOnce() throws IOException {
        PimiLicenceStore store = store();
        store.importSigned(signed(licence("lic-1", "alpha", "2027-12-07")));
        Files.copy(dir.resolve("licences/lic-1.licence"), dir.resolve("licences/copy.licence"));

        assertThat(store.licences()).hasSize(1);
    }

    @Test
    void noFolderYet_meansNoLicences() {
        assertThat(store().licences()).isEmpty();
    }
}
