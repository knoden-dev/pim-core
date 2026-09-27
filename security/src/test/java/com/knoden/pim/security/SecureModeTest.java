package com.knoden.pim.security;

import com.knoden.pim.security.crypto.CryptoService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class SecureModeTest {

    private final SecureMode secureMode = new SecureMode();

    @Mock
    private CryptoService cryptoService;

    @Test
    void getKeyStorePassword_sameMasterPassword_derivesIdenticalBytesEveryCall() {
        byte[] first = secureMode.getKeyStorePassword("correct-horse-battery-staple", cryptoService);
        byte[] second = secureMode.getKeyStorePassword("correct-horse-battery-staple", cryptoService);

        assertThat(first).isEqualTo(second);
    }

    @Test
    void getKeyStorePassword_differentMasterPasswords_deriveDifferentBytes() {
        byte[] first = secureMode.getKeyStorePassword("password-one", cryptoService);
        byte[] second = secureMode.getKeyStorePassword("password-two", cryptoService);

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void getKeyStorePassword_nullMasterPassword_throws() {
        assertThatThrownBy(() -> secureMode.getKeyStorePassword(null, cryptoService))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void getKeyStorePassword_emptyMasterPassword_throws() {
        assertThatThrownBy(() -> secureMode.getKeyStorePassword("", cryptoService))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void getKeyStorePassword_nullCryptoService_throws() {
        assertThatThrownBy(() -> secureMode.getKeyStorePassword("password", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void logInitialization_nullLogger_throws() {
        assertThatThrownBy(() -> secureMode.logInitialization(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void logInitialization_validLogger_doesNotThrow() {
        Logger logger = mock(Logger.class);
        secureMode.logInitialization(logger);
    }

    @Test
    void toString_returnsSecure() {
        assertThat(secureMode.toString()).isEqualTo("secure");
    }
}
