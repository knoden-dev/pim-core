package com.knoden.pim.security;

import com.knoden.pim.security.crypto.CryptoService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class NonSecureModeTest {

    @Mock
    private CryptoService cryptoService;

    @Test
    void getKeyStorePassword_returnsConfiguredPasswordRegardlessOfMasterPassword() {
        NonSecureMode nonSecureMode = new NonSecureMode("configured-password");

        byte[] withNullMaster = nonSecureMode.getKeyStorePassword(null, cryptoService);
        byte[] withIgnoredMaster = nonSecureMode.getKeyStorePassword("whatever-is-passed-in", cryptoService);

        assertThat(withNullMaster).isEqualTo("configured-password".getBytes(StandardCharsets.UTF_8));
        assertThat(withIgnoredMaster).isEqualTo(withNullMaster);
    }

    @Test
    void getKeyStorePassword_nullCryptoService_throws() {
        NonSecureMode nonSecureMode = new NonSecureMode("configured-password");

        assertThatThrownBy(() -> nonSecureMode.getKeyStorePassword("master", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** No well-known fallback ("changeit" before): an unset password must stop the keystore opening. */
    @Test
    void getKeyStorePassword_noPasswordConfigured_throwsNamingTheSetting() {
        for (String unset : new String[] {null, "", "  "}) {
            NonSecureMode nonSecureMode = new NonSecureMode(unset);

            assertThatThrownBy(() -> nonSecureMode.getKeyStorePassword(null, cryptoService))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("pim.security.keystore.password");
        }
    }

    @Test
    void logInitialization_nullLogger_throws() {
        NonSecureMode nonSecureMode = new NonSecureMode("configured-password");

        assertThatThrownBy(() -> nonSecureMode.logInitialization(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void logInitialization_validLogger_doesNotThrow() {
        NonSecureMode nonSecureMode = new NonSecureMode("configured-password");
        Logger logger = mock(Logger.class);

        nonSecureMode.logInitialization(logger);
    }
}
