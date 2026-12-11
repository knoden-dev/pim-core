package com.knoden.pim.workspaces.catalog;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimiLicenceTest {

    private final CatalogKeys issuer = CatalogKeys.p256();

    static byte[] licence(String id, String pimis, String updatesUntil, String... extra) {
        StringBuilder text = new StringBuilder("licence.format=1\nlicence.id=" + id + "\nlicence.issued=2026-12-07\n"
                + "licensee.name=Example & Partners LLP\npimi=" + pimis + "\nupdates-until=" + updatesUntil + "\n");
        for (String line : extra) {
            text.append(line).append('\n');
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    private PimiLicence verified(byte[] bytes) {
        return new PimiLicenceVerifier(List.of(issuer.publicKey())).verify(bytes, issuer.sign(bytes));
    }

    @Test
    void aSignedLicence_isRead() {
        PimiLicence licence = verified(licence("lic-1", "beta, alpha", "2027-12-07",
                "licensee.contact=office@example.com", "seats=5"));

        assertThat(licence.id()).isEqualTo("lic-1");
        assertThat(licence.issued()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(licence.licenseeName()).isEqualTo("Example & Partners LLP");
        assertThat(licence.licenseeContact()).isEqualTo("office@example.com");
        assertThat(licence.pimiIds()).containsExactly("beta", "alpha");
        assertThat(licence.updatesUntil()).isEqualTo(LocalDate.of(2027, 12, 7));
        assertThat(licence.seats()).isEqualTo(5);
        assertThat(licence.covers("alpha")).isTrue();
        assertThat(licence.covers("diary")).isFalse();
    }

    @Test
    void seatsAndContact_areOptional() {
        PimiLicence licence = verified(licence("lic-1", "alpha", "2027-12-07"));

        assertThat(licence.seats()).isZero();
        assertThat(licence.licenseeContact()).isEmpty();
    }

    @Test
    void aLicenceSignedWithAnotherKey_isRefused() {
        byte[] bytes = licence("lic-1", "alpha", "2027-12-07");
        CatalogKeys someoneElse = CatalogKeys.p256();

        assertThatThrownBy(() -> new PimiLicenceVerifier(List.of(issuer.publicKey())).verify(bytes, someoneElse.sign(bytes)))
                .isInstanceOf(PimiLicenceException.class).hasMessageContaining("doesn't match");
    }

    @Test
    void aChangedLicence_isRefused() {
        byte[] bytes = licence("lic-1", "alpha", "2027-12-07");
        byte[] signature = issuer.sign(bytes);
        byte[] extended = licence("lic-1", "alpha", "2099-12-07");

        assertThatThrownBy(() -> new PimiLicenceVerifier(List.of(issuer.publicKey())).verify(extended, signature))
                .isInstanceOf(PimiLicenceException.class);
    }

    @Test
    void withNoKey_everyLicenceIsRefused() {
        byte[] bytes = licence("lic-1", "alpha", "2027-12-07");

        assertThatThrownBy(() -> new PimiLicenceVerifier(List.of()).verify(bytes, issuer.sign(bytes)))
                .isInstanceOf(PimiLicenceException.class).hasMessageContaining("No licence key");
    }

    @Test
    void aMissingField_isRefused() {
        byte[] noUntil = "licence.format=1\nlicence.id=x\nlicence.issued=2026-12-07\nlicensee.name=A\npimi=alpha\n"
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> verified(noUntil)).isInstanceOf(PimiLicenceException.class)
                .hasMessage("The licence has no updates-until");
    }

    @Test
    void aDateThatIsntOne_isRefused() {
        assertThatThrownBy(() -> verified(licence("lic-1", "alpha", "next year")))
                .isInstanceOf(PimiLicenceException.class).hasMessageContaining("isn't a date");
    }

    @Test
    void noPimi_isRefused() {
        assertThatThrownBy(() -> verified(licence("lic-1", " , ", "2027-12-07")))
                .isInstanceOf(PimiLicenceException.class).hasMessage("The licence names no pimi");
    }

    @Test
    void seatsBelowOne_areRefused() {
        assertThatThrownBy(() -> verified(licence("lic-1", "alpha", "2027-12-07", "seats=0")))
                .isInstanceOf(PimiLicenceException.class).hasMessageContaining("seats");
    }

    @Test
    void anIdThatCouldEscapeTheLicenceFolder_isRefused() {
        assertThatThrownBy(() -> verified(licence("../../etc/x", "alpha", "2027-12-07")))
                .isInstanceOf(PimiLicenceException.class).hasMessageContaining("id isn't valid");
    }
}
