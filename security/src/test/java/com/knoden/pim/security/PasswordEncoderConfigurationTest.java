package com.knoden.pim.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordEncoderConfigurationTest {

    private final PasswordEncoder pbkdf2 = new SecurityConfiguration().passwordEncoder("pbkdf2");

    @Test
    void newHashesUsePbkdf2AndVerify() {
        String hash = pbkdf2.encode("a long enough passphrase");

        assertThat(hash).startsWith("{pbkdf2}");
        assertThat(pbkdf2.matches("a long enough passphrase", hash)).isTrue();
        assertThat(pbkdf2.matches("something else entirely", hash)).isFalse();
        assertThat(pbkdf2.upgradeEncoding(hash)).isFalse();
    }

    @Test
    void upstreamPlainBcryptHashesStillVerifyAndAreMarkedForUpgrade() {
        String legacy = new BCryptPasswordEncoder().encode("a long enough passphrase");

        assertThat(pbkdf2.matches("a long enough passphrase", legacy)).isTrue();
        assertThat(pbkdf2.upgradeEncoding(legacy)).isTrue();
    }

    @Test
    void anUnknownAlgorithmIsRefused() {
        assertThatThrownBy(() -> new SecurityConfiguration().passwordEncoder("md5")).isInstanceOf(IllegalStateException.class);
    }
}
