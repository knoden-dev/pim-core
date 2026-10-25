package com.knoden.pim.security.crypto;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Under a FIPS 140-3 module in approved-only mode (Bouncy Castle FIPS), PBKDF2 on a password under
 * 112 bits throws FipsUnapprovedOperationError, an AssertionError. Found running PIM Gov on BC-FJA
 * 2.1.1: a short wrong password for a real account was an HTTP 500, neither audited nor counted.
 */
class DefaultCryptoServiceModuleRefusalTest {

    @Test
    void aPasswordTheModuleRefusesToCheckDoesNotMatch() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.matches(any(), any())).thenThrow(new AssertionError("password must be at least 112 bits"));

        assertThat(new DefaultCryptoService(encoder).matchesPassword("short", "{pbkdf2}stored")).isFalse();
    }
}
