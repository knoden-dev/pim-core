package com.knoden.pim.workspaces.catalog;

import com.knoden.pim.workspaces.PimAppsVersion;
import com.knoden.pim.workspaces.PimiTestPackages;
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
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import static com.knoden.pim.workspaces.catalog.CatalogKeys.catalog;
import static com.knoden.pim.workspaces.catalog.CatalogKeys.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiInstallerTest {

    @TempDir
    Path tempDir;

    private static final String CONTENT_ENTRY = "fixture.txt";

    private final CatalogKeys publisher = CatalogKeys.p256();

    @Test
    void theBuildTheCatalogVouchesFor_isInstalledAndTrusted() throws IOException {
        Path fetched = write("fetched.pimi", "diary build 1");
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)));
        Path pimis = tempDir.resolve("pimis");
        Path trustFile = tempDir.resolve("installed-trust.properties");

        Path installed = new PimiInstaller(pimis, new InstalledPimiTrust(trustFile)).install(catalog, "diary", fetched);

        assertThat(installed).isEqualTo(pimis.resolve("diary.pimi"));
        assertThat(content(installed)).isEqualTo("diary build 1");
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
        assertThat(content(pimis.resolve("diary.pimi"))).isEqualTo("diary 2");
    }

    private PimiCatalog verified(String... entries) {
        byte[] bytes = catalog(1, entries);
        return new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(bytes, publisher.sign(bytes));
    }

    /** A pimi package, as every download is, distinguished by {@code content} (see {@link #content}). */
    private Path write(String name, String content) throws IOException {
        Path packaged = PimiTestPackages.write(tempDir.resolve("fixtures").resolve(name), "fixture", "1.0.0",
                Map.of(), Map.of(CONTENT_ENTRY, content));
        return Files.move(packaged, tempDir.resolve(name));
    }

    private static String content(Path pimi) throws IOException {
        try (ZipFile zip = new ZipFile(pimi.toFile())) {
            return new String(zip.getInputStream(zip.getEntry(CONTENT_ENTRY)).readAllBytes(), StandardCharsets.UTF_8);
        }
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

    @Test
    void aBuildThatNeedsANewerCore_isntInstalled() throws IOException {
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.0.0", Map.of(), Map.of());
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)), "pimi.diary.core-min=0.52");
        Path pimis = tempDir.resolve("pimis");

        assertThatThrownBy(() -> installer(pimis).install(catalog, "diary", fetched))
                .isInstanceOf(PimiInstallRefusedException.class).hasMessage("diary 1.0.0 needs a newer PIM");
        assertThat(Files.exists(pimis.resolve("diary.pimi"))).isFalse();
    }

    @Test
    void aBuildForAnOlderCore_isntInstalled() throws IOException {
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.0.0", Map.of(), Map.of());
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)), "pimi.diary.core-max=0.50");

        assertThatThrownBy(() -> installer(tempDir.resolve("pimis")).install(catalog, "diary", fetched))
                .isInstanceOf(PimiInstallRefusedException.class).hasMessage("diary 1.0.0 was made for an older PIM");
    }

    @Test
    void aBuildThatNeedsNewerApps_isntInstalled() throws IOException {
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.0.0", Map.of(), Map.of());
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)), "pimi.diary.apps-min=0.44");
        Path pimis = tempDir.resolve("pimis");

        assertThatThrownBy(() -> installerOnApps(pimis, PimAppsVersion.of("0.43.0")).install(catalog, "diary", fetched))
                .isInstanceOf(PimiInstallRefusedException.class).hasMessage("diary 1.0.0 needs a newer PIM");
        assertThat(Files.exists(pimis.resolve("diary.pimi"))).isFalse();
    }

    @Test
    void aBuildWithAnAppsRange_isntInstalled_whereNoAppsAreShipped() throws IOException {
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.0.0", Map.of(), Map.of());
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)), "pimi.diary.apps-min=0.43");

        assertThatThrownBy(() -> installerOnApps(tempDir.resolve("pimis"), PimAppsVersion.NONE)
                .install(catalog, "diary", fetched))
                .isInstanceOf(PimiInstallRefusedException.class)
                .hasMessage("diary 1.0.0 needs apps this edition of PIM doesn't include");
    }

    // The loader checks the package's own pimi.properties: a catalog that lists no range mustn't get past that.
    @Test
    void aPackageThatNeedsNewerApps_isntInstalled_evenWhenTheCatalogListsNoRange() throws IOException {
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.0.0",
                Map.of("apps-min", "0.44"), Map.of());
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)));
        Path pimis = tempDir.resolve("pimis");
        Path trustFile = tempDir.resolve("trust.properties");

        assertThatThrownBy(() -> new PimiInstaller(pimis, List.of(), new InstalledPimiTrust(trustFile),
                Optional.of("0.51.0"), PimAppsVersion.of("0.43.0"), Optional.empty()).install(catalog, "diary", fetched))
                .isInstanceOf(PimiInstallRefusedException.class).hasMessage("diary 1.0.0 needs a newer PIM");
        assertThat(Files.exists(pimis.resolve("diary.pimi"))).isFalse();
        assertThat(Files.exists(trustFile)).isFalse();
        assertThat(leftovers(pimis)).isEmpty();
    }

    @Test
    void aBuildWithinItsAppsRange_isInstalled() throws IOException {
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.0.0",
                Map.of("apps-min", "0.43"), Map.of());
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)), "pimi.diary.apps-min=0.43");
        Path pimis = tempDir.resolve("pimis");

        assertThat(installerOnApps(pimis, PimAppsVersion.of("0.43.1")).install(catalog, "diary", fetched))
                .isEqualTo(pimis.resolve("diary.pimi"));
    }

    private PimiInstaller installerOnApps(Path pimis, PimAppsVersion apps) {
        return new PimiInstaller(pimis, List.of(), new InstalledPimiTrust(tempDir.resolve("trust.properties")),
                Optional.of("0.51.0"), apps, Optional.empty());
    }

    // The newer build's database steps may already have run: the older code wouldn't match the data.
    @Test
    void anOlderBuildThanTheOneHere_isntInstalled() throws IOException {
        Path pimis = tempDir.resolve("pimis");
        Path here = PimiTestPackages.write(pimis, "diary", "1.2.0", Map.of(), Map.of());
        byte[] before = Files.readAllBytes(here);
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.0.0", Map.of(), Map.of());
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)));

        assertThatThrownBy(() -> installer(pimis).install(catalog, "diary", fetched))
                .isInstanceOf(PimiInstallRefusedException.class)
                .hasMessage("diary 1.0.0 is older than the 1.2.0 already here, whose data it might not read");
        assertThat(Files.readAllBytes(here)).isEqualTo(before);
        assertThat(leftovers(pimis)).isEmpty();
    }

    // The build an application ships (another pimi folder) counts as the one here, too.
    @Test
    void anUpdateThatEditsAnAppliedMigration_isntInstalled() throws IOException {
        Path shipped = tempDir.resolve("bundled");
        PimiTestPackages.write(shipped, "diary", "1.0.0", Map.of(),
                Map.of("db/pimi/diary/V1__entries.sql", "create table diary_entry (id uuid);"));
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.1.0", Map.of(),
                Map.of("db/pimi/diary/V1__entries.sql", "create table diary_entry (id uuid, mood int);"));
        PimiCatalog catalog = verified(version(entry("diary", sha256Hex(fetched)), "1.1.0"));
        Path pimis = tempDir.resolve("pimis");

        assertThatThrownBy(() -> installer(pimis, shipped).install(catalog, "diary", fetched))
                .isInstanceOf(PimiInstallRefusedException.class)
                .hasMessage("diary 1.1.0 changes database steps the 1.0.0 already here may have run "
                        + "(V1__entries.sql), so it can't replace it safely");
        assertThat(Files.exists(pimis.resolve("diary.pimi"))).isFalse();
    }

    @Test
    void anUpdateThatDropsAnAppliedMigration_isntInstalled() throws IOException {
        Path pimis = tempDir.resolve("pimis");
        PimiTestPackages.write(pimis, "diary", "1.0.0", Map.of(),
                Map.of("db/pimi/diary/V1__entries.sql", "create table diary_entry (id uuid);"));
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.1.0", Map.of(), Map.of());
        PimiCatalog catalog = verified(version(entry("diary", sha256Hex(fetched)), "1.1.0"));

        assertThatThrownBy(() -> installer(pimis).install(catalog, "diary", fetched))
                .isInstanceOf(PimiInstallRefusedException.class).hasMessageContaining("(V1__entries.sql)");
    }

    // New steps on top of the applied ones are what an update brings; the loader runs them at the next start.
    @Test
    void anUpdateThatAddsMigrations_isInstalledAndTrusted() throws IOException {
        Path shipped = tempDir.resolve("bundled");
        String v1 = "create table diary_entry (id uuid);";
        PimiTestPackages.write(shipped, "diary", "1.0.0", Map.of(), Map.of("db/pimi/diary/V1__entries.sql", v1));
        Path fetched = PimiTestPackages.write(tempDir.resolve("download"), "diary", "1.1.0", Map.of(),
                Map.of("db/pimi/diary/V1__entries.sql", v1,
                        "db/pimi/diary/V2__mood.sql", "alter table diary_entry add column mood int;",
                        "db/pimi-grants/diary/R__grants.sql", "grant select on diary_entry to ${appRole};"));
        PimiCatalog catalog = verified(version(entry("diary", sha256Hex(fetched)), "1.1.0"));
        Path pimis = tempDir.resolve("pimis");
        InstalledPimiTrust trust = new InstalledPimiTrust(tempDir.resolve("trust.properties"));

        Path installed = new PimiInstaller(pimis, List.of(shipped), trust, Optional.of("0.51.0"))
                .install(catalog, "diary", fetched);

        assertThat(Files.readAllBytes(installed)).isEqualTo(Files.readAllBytes(fetched));
        assertThat(trust.read()).containsEntry("diary", sha256Hex(fetched));
    }

    // Paid pimis: only the install looks at a licence, and only its updates-until against the build's release date.

    private final CatalogKeys licenceIssuer = CatalogKeys.p256();

    private PimiLicenceStore licences(String... pimisAndUntil) {
        PimiLicenceStore store = new PimiLicenceStore(tempDir.resolve("licences"),
                new PimiLicenceVerifier(List.of(licenceIssuer.publicKey())));
        for (int i = 0; i < pimisAndUntil.length; i += 2) {
            byte[] licence = PimiLicenceTest.licence("lic-" + i, pimisAndUntil[i], pimisAndUntil[i + 1]);
            store.importSigned(PimiCatalogStore.signedForm(licence, licenceIssuer.sign(licence)));
        }
        return store;
    }

    private PimiInstaller paidInstaller(Path pimis, PimiLicenceStore licences) {
        return new PimiInstaller(pimis, List.of(), new InstalledPimiTrust(tempDir.resolve("trust.properties")),
                Optional.of("0.51.0"), Optional.of(licences));
    }

    @Test
    void aPaidBuildReleasedWithinTheLicencesUpdates_isInstalled() throws IOException {
        Path fetched = write("alpha.pimi", "alpha build");
        PimiCatalog catalog = verified(entry("alpha", sha256Hex(fetched)), "pimi.alpha.licence=paid",
                "pimi.alpha.released=2027-12-07");
        Path pimis = tempDir.resolve("pimis");

        Path installed = paidInstaller(pimis, licences("alpha", "2027-12-07")).install(catalog, "alpha", fetched);

        assertThat(installed).isEqualTo(pimis.resolve("alpha.pimi"));
    }

    @Test
    void aPaidBuildReleasedAfterTheLicencesUpdatesEnded_isntInstalled() throws IOException {
        Path fetched = write("alpha.pimi", "alpha build");
        PimiCatalog catalog = verified(entry("alpha", sha256Hex(fetched)), "pimi.alpha.licence=paid",
                "pimi.alpha.released=2027-12-08");
        Path pimis = tempDir.resolve("pimis");

        assertThatThrownBy(() -> paidInstaller(pimis, licences("alpha", "2027-12-07")).install(catalog, "alpha", fetched))
                .isInstanceOf(PimiInstallRefusedException.class)
                .hasMessage("alpha 1.0.0 was released on 2027-12-08, after your licence's updates ended on 2027-12-07; "
                        + "renew it to install this build");
        assertThat(Files.exists(pimis.resolve("alpha.pimi"))).isFalse();
    }

    @Test
    void aRenewal_letsTheLaterBuildIn() throws IOException {
        Path fetched = write("alpha.pimi", "alpha build");
        PimiCatalog catalog = verified(entry("alpha", sha256Hex(fetched)), "pimi.alpha.licence=paid",
                "pimi.alpha.released=2028-03-01");

        paidInstaller(tempDir.resolve("pimis"), licences("alpha", "2027-12-07", "alpha", "2028-12-07"))
                .install(catalog, "alpha", fetched);
    }

    @Test
    void aPaidPimiWithNoLicenceForIt_isntInstalled() throws IOException {
        Path fetched = write("alpha.pimi", "alpha build");
        PimiCatalog catalog = verified(entry("alpha", sha256Hex(fetched)), "pimi.alpha.licence=paid",
                "pimi.alpha.released=2027-01-01");

        assertThatThrownBy(() -> paidInstaller(tempDir.resolve("pimis"), licences("gamma", "2099-01-01"))
                .install(catalog, "alpha", fetched))
                .isInstanceOf(PimiInstallRefusedException.class)
                .hasMessage("alpha needs a licence: import yours, then install it");
    }

    // An edition that takes no licences (no licence key) installs free pimis only.
    @Test
    void withoutALicenceStore_noPaidPimiIsInstalled() throws IOException {
        Path fetched = write("alpha.pimi", "alpha build");
        PimiCatalog catalog = verified(entry("alpha", sha256Hex(fetched)), "pimi.alpha.licence=PAID",
                "pimi.alpha.released=2027-01-01");

        assertThatThrownBy(() -> installer(tempDir.resolve("pimis")).install(catalog, "alpha", fetched))
                .isInstanceOf(PimiInstallRefusedException.class).hasMessageContaining("needs a licence");
    }

    // A catalog mistake must not open a paid pimi to everyone.
    @Test
    void aPaidEntryWithNoReleaseDate_isntInstalled() throws IOException {
        Path fetched = write("alpha.pimi", "alpha build");
        PimiCatalog catalog = verified(entry("alpha", sha256Hex(fetched)), "pimi.alpha.licence=paid");

        assertThatThrownBy(() -> paidInstaller(tempDir.resolve("pimis"), licences("alpha", "2099-01-01"))
                .install(catalog, "alpha", fetched))
                .isInstanceOf(PimiInstallRefusedException.class)
                .hasMessage("alpha 1.0.0 can't be installed: the catalog doesn't say when it was released");
    }

    @Test
    void aFreePimi_needsNoLicence() throws IOException {
        Path fetched = write("diary.pimi", "diary build");
        PimiCatalog catalog = verified(entry("diary", sha256Hex(fetched)), "pimi.diary.licence=free");

        paidInstaller(tempDir.resolve("pimis"), licences()).install(catalog, "diary", fetched);
    }

    private PimiInstaller installer(Path pimis, Path... otherFolders) {
        return new PimiInstaller(pimis, List.of(otherFolders),
                new InstalledPimiTrust(tempDir.resolve("trust.properties")), Optional.of("0.51.0"));
    }

    private static String version(String entry, String version) {
        return entry.replace("version=1.0.0", "version=" + version);
    }
}
