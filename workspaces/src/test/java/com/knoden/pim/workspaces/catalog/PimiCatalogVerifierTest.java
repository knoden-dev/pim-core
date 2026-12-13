package com.knoden.pim.workspaces.catalog;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static com.knoden.pim.workspaces.catalog.CatalogKeys.catalog;
import static com.knoden.pim.workspaces.catalog.CatalogKeys.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiCatalogVerifierTest {

    private static final String HASH = "ab".repeat(32);

    private final CatalogKeys publisher = CatalogKeys.p256();

    @Test
    void signedCatalog_isReadWithEveryField() {
        byte[] bytes = catalog(7, entry("diary", HASH.toUpperCase()),
                "pimi.diary.type=Journal", "pimi.diary.subtype=Personal Reflection",
                "pimi.diary.description=Ein privates Tagebuch – täglich", "pimi.diary.core-min=0.51.0",
                "pimi.diary.apps-min=0.43.0", "pimi.diary.publisher=Knoden", "pimi.diary.licence=free", "catalog.issued=2026-11-02",
                "pimi.diary.keywords=Journal,  my day ,,Feelings");

        PimiCatalog verified = new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(bytes, publisher.sign(bytes));

        assertThat(verified.sequence()).isEqualTo(7);
        PimiCatalog.Entry diary = verified.pimi("diary").orElseThrow();
        assertThat(diary.sha256()).isEqualTo(HASH);
        assertThat(diary.file()).isEqualTo("diary-1.0.0.pimi");
        assertThat(diary.subtype()).isEqualTo("Personal Reflection");
        assertThat(diary.description()).isEqualTo("Ein privates Tagebuch – täglich");
        assertThat(diary.coreMin()).isEqualTo("0.51.0");
        assertThat(diary.coreMax()).isEmpty();
        assertThat(diary.appsMin()).isEqualTo("0.43.0");
        assertThat(diary.appsMax()).isEmpty();
        assertThat(diary.keywords()).containsExactly("journal", "my day", "feelings");
        assertThat(verified.starters()).isEmpty();
        assertThat(diary.importantSince()).isEmpty();
        assertThat(diary.isImportantFor("0.1.0")).isFalse();
    }

    // Only an update crossing the version the publisher marked is told about; any other is just listed.
    @Test
    void anImportantUpdate_isImportantOnlyForThoseOnAnOlderVersionThanTheOneMarked() {
        byte[] bytes = catalog(3, entry("diary", HASH).replace("version=1.0.0", "version=1.4.2"),
                "pimi.diary.important-since=1.4.0", "pimi.diary.important-note=Entries can be locked");

        PimiCatalog.Entry diary = new PimiCatalogVerifier(List.of(publisher.publicKey()))
                .verify(bytes, publisher.sign(bytes)).pimi("diary").orElseThrow();

        assertThat(diary.importantNote()).isEqualTo("Entries can be locked");
        assertThat(diary.isImportantFor("1.3.9")).isTrue();
        assertThat(diary.isImportantFor("1.4.0")).isFalse();
        assertThat(diary.isImportantFor("1.4.1")).isFalse();
    }

    @Test
    void aPaidPimi_isMarkedPaid_withItsReleaseDate() {
        byte[] bytes = catalog(3, entry("alpha", HASH), "pimi.alpha.licence=paid", "pimi.alpha.released=2027-03-01",
                entry("diary", HASH), "pimi.diary.licence=free");

        PimiCatalog verified = new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(bytes, publisher.sign(bytes));

        assertThat(verified.pimi("alpha").orElseThrow().isPaid()).isTrue();
        assertThat(verified.pimi("alpha").orElseThrow().releasedOn()).contains(java.time.LocalDate.of(2027, 3, 1));
        assertThat(verified.pimi("diary").orElseThrow().isPaid()).isFalse();
        assertThat(verified.pimi("diary").orElseThrow().releasedOn()).isEmpty();
    }

    @Test
    void anEditionsNewestRelease_isRead_andComparedWithTheOneRunning() {
        byte[] bytes = catalog(5, entry("diary", HASH),
                "edition.desktop.version=0.93.0", "edition.desktop.note=A security fix",
                "edition.desktop.download=https://gitlab.com/knoden/pim-desktop/-/releases/permalink/latest",
                "edition.desktop.later-field=ignored", "edition.multiuser.version=0.3.31");

        PimiCatalog verified = new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(bytes, publisher.sign(bytes));

        PimiCatalog.Edition desktop = verified.edition("desktop").orElseThrow();
        assertThat(desktop.note()).isEqualTo("A security fix");
        assertThat(desktop.download()).startsWith("https://gitlab.com/");
        assertThat(desktop.isNewerThan("0.92.0")).isTrue();
        assertThat(desktop.isNewerThan("0.93.0")).isFalse();
        assertThat(desktop.isNewerThan("0.94.0")).isFalse();
        assertThat(verified.edition("multiuser").orElseThrow().note()).isEmpty();
        assertThat(verified.edition("gov")).isEmpty();
    }

    @Test
    void aStarterListingMoreThanAWorkspaceHolds_isNotOffered_theCatalogStillVerifies() {
        byte[] bytes = catalog(4, entry("a", HASH), entry("b", HASH), entry("c", HASH), entry("d", HASH),
                entry("e", HASH), entry("f", HASH), entry("g", HASH), entry("h", HASH),
                "workspace.big.name=Big", "workspace.big.pimis=a,b,c,d,e,f,g,h",
                "workspace.full.name=Full", "workspace.full.pimis=a,b,c,d,e,f,g");

        PimiCatalog verified = new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(bytes, publisher.sign(bytes));

        assertThat(verified.starters()).containsOnlyKeys("full");
        assertThat(verified.pimis()).hasSize(8);
    }

    @Test
    void starterWorkspaces_areReadInTheOrderListed() {
        byte[] bytes = catalog(3, entry("diary", HASH), entry("notes", HASH), entry("finance", HASH),
                "workspace.household.name=Household", "workspace.household.description=Money and dates at home",
                "workspace.household.pimis=finance, notes,finance", "workspace.student.name=Student",
                "workspace.student.pimis=notes");

        PimiCatalog verified = new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(bytes, publisher.sign(bytes));

        assertThat(verified.starters()).containsOnlyKeys("household", "student");
        PimiCatalog.Starter household = verified.starters().get("household");
        assertThat(household.name()).isEqualTo("Household");
        assertThat(household.description()).isEqualTo("Money and dates at home");
        assertThat(household.pimiIds()).containsExactly("finance", "notes");
        assertThat(verified.starters().get("student").description()).isEmpty();
        assertThat(verified.pimi("diary").orElseThrow().keywords()).isEmpty();
    }

    @Test
    void oneChangedByte_isRefused() {
        byte[] bytes = catalog(1, entry("diary", HASH));
        byte[] signature = publisher.sign(bytes);
        byte[] tampered = Arrays.copyOf(bytes, bytes.length);
        tampered[tampered.length - 2] ^= 1;

        assertThatThrownBy(() -> new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(tampered, signature))
                .isInstanceOf(PimiCatalogException.class).hasMessageContaining("signature");
    }

    @Test
    void anotherPublishersSignature_isRefused() {
        byte[] bytes = catalog(1, entry("diary", HASH));
        CatalogKeys stranger = CatalogKeys.p256();

        assertThatThrownBy(() -> new PimiCatalogVerifier(List.of(publisher.publicKey())).verify(bytes, stranger.sign(bytes)))
                .isInstanceOf(PimiCatalogException.class);
    }

    @Test
    void duringAKeyRollover_eitherKeyVerifies() {
        CatalogKeys next = CatalogKeys.p256();
        PimiCatalogVerifier verifier = new PimiCatalogVerifier(List.of(publisher.publicKey(), next.publicKey()));
        byte[] bytes = catalog(2, entry("diary", HASH));

        assertThat(verifier.verify(bytes, next.sign(bytes)).sequence()).isEqualTo(2);
        assertThat(verifier.verify(bytes, publisher.sign(bytes)).sequence()).isEqualTo(2);
    }

    @Test
    void withNoKeyConfigured_everyCatalogIsRefused() {
        byte[] bytes = catalog(1, entry("diary", HASH));

        assertThatThrownBy(() -> new PimiCatalogVerifier(List.of()).verify(bytes, publisher.sign(bytes)))
                .isInstanceOf(PimiCatalogException.class).hasMessageContaining("No catalog key");
    }

    @Test
    void aKeyOnAnotherCurve_isRefusedAtConfiguration() {
        String p384 = CatalogKeys.generate("secp384r1").publicKey();

        assertThatThrownBy(() -> new PimiCatalogVerifier(List.of(p384)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("P-256");
    }

    @Test
    void aKeyThatIsntBase64_isRefusedAtConfiguration() {
        assertThatThrownBy(() -> new PimiCatalogVerifier(List.of("not a key!")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSignatureThatIsntBase64_isRefused() {
        byte[] bytes = catalog(1, entry("diary", HASH));

        assertThatThrownBy(() -> new PimiCatalogVerifier(List.of(publisher.publicKey()))
                .verify(bytes, "%%%".getBytes(StandardCharsets.US_ASCII)))
                .isInstanceOf(PimiCatalogException.class).hasMessageContaining("base64");
    }

    @Test
    void signedButMalformedCatalogs_areRefused() {
        PimiCatalogVerifier verifier = new PimiCatalogVerifier(List.of(publisher.publicKey()));
        List<byte[]> malformed = List.of(
                catalog(0, entry("diary", HASH)),
                catalog(1, entry("diary", "not-a-hash")),
                catalog(1, entry("bad/id", HASH)),
                catalog(1, "pimi.diary.name=Diary", "pimi.diary.version=1", "pimi.diary.file=d.pimi"),
                catalog(1, entry("diary", HASH), "pimi.diary=oops"),
                catalog(1, entry("diary", HASH).replace("version=1.0.0", "version=latest")),
                catalog(1, entry("diary", HASH), "pimi.diary.core-min=0.51-rc1"),
                catalog(1, entry("diary", HASH), "pimi.diary.core-max=soon"),
                catalog(1, entry("diary", HASH), "pimi.diary.apps-min=0.43-rc1"),
                catalog(1, entry("diary", HASH), "pimi.diary.apps-max=later"),
                catalog(1, entry("diary", HASH), "pimi.diary.important-since=next"),
                catalog(1, entry("diary", HASH), "pimi.diary.important-since=1.1.0"),
                catalog(1, entry("diary", HASH), "pimi.diary.licence=payed"),
                catalog(1, entry("diary", HASH), "pimi.diary.released=March 2027"),
                catalog(1, entry("diary", HASH), "workspace.home.pimis=diary"),
                catalog(1, entry("diary", HASH), "workspace.home.name=Home"),
                catalog(1, entry("diary", HASH), "workspace.home.name=Home", "workspace.home.pimis=diary, mail"),
                catalog(1, entry("diary", HASH), "workspace.bad/id.name=Home", "workspace.bad/id.pimis=diary"),
                catalog(1, entry("diary", HASH), "workspace.home=oops"),
                catalog(1, entry("diary", HASH), "edition.desktop.note=no version"),
                catalog(1, entry("diary", HASH), "edition.desktop.version=0.93.0-SNAPSHOT"),
                catalog(1, entry("diary", HASH), "edition.desktop.version=0.93.0",
                        "edition.desktop.download=http://example.com/pim.deb"),
                catalog(1, entry("diary", HASH), "edition.desktop.version=0.93.0",
                        "edition.desktop.download=javascript:alert(1)"),
                catalog(1, entry("diary", HASH), "edition.bad/id.version=0.93.0"),
                catalog(1, entry("diary", HASH), "edition.desktop=oops"),
                ("catalog.format=2\ncatalog.sequence=1\n").getBytes(StandardCharsets.UTF_8),
                new byte[]{'c', 'a', 't', (byte) 0xff});

        for (byte[] bytes : malformed) {
            assertThatThrownBy(() -> verifier.verify(bytes, publisher.sign(bytes)))
                    .isInstanceOf(PimiCatalogException.class);
        }
    }
}
