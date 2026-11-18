package com.knoden.pim.security.key;

import com.knoden.pim.security.NonSecureMode;
import com.knoden.pim.security.SecureMode;
import com.knoden.pim.security.SecurityConfiguration;
import com.knoden.pim.security.crypto.DefaultCryptoService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.file.Path;
import java.security.KeyStore;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The key store beans as an edition's context wires them: a key store a release before 0.61 left
 * on "changeit" opens under the configured password, its secret intact. Wiring the real beans also
 * catches what calling the classes directly can't (a second constructor once left Spring unable to
 * create DefaultKeyService, and PIM Desktop didn't start).
 */
class KeystorePasswordChangeContextTest {

    @TempDir
    Path temp;

    @Test
    void aKeyStoreOnThePreviousPassword_opensUnderTheNewOne_withItsSecrets() throws Exception {
        Path file = temp.resolve("keystore.p12");
        DefaultCryptoService crypto = new DefaultCryptoService(new BCryptPasswordEncoder());
        KeyStore legacy = KeyStore.getInstance("PKCS12");
        legacy.load(null, "changeit".toCharArray());
        new DefaultKeyService(legacy, crypto, new NonSecureMode("changeit"), file, "changeit".getBytes())
                .storeSecret("ai.key", "sk-123");

        new ApplicationContextRunner()
                .withUserConfiguration(SecurityConfiguration.class, NonSecureMode.class, SecureMode.class,
                        DefaultCryptoService.class, DefaultKeyService.class)
                .withPropertyValues("pim.security.keystore.path=file:" + file,
                        "pim.security.keystore.password=new-random-password",
                        "pim.security.keystore.previous-password=changeit")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(KeyService.class).getSecret("ai.key")).isEqualTo("sk-123");
                });

        // Moved for good: the new password alone opens it now.
        new ApplicationContextRunner()
                .withUserConfiguration(SecurityConfiguration.class, NonSecureMode.class, SecureMode.class,
                        DefaultCryptoService.class, DefaultKeyService.class)
                .withPropertyValues("pim.security.keystore.path=file:" + file,
                        "pim.security.keystore.password=new-random-password")
                .run(context -> assertThat(context.getBean(KeyService.class).getSecret("ai.key")).isEqualTo("sk-123"));
    }
}
