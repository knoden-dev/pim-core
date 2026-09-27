package com.knoden.pim.security;

import com.knoden.pim.security.crypto.CryptoService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.propertyeditors.PathEditor;

import java.nio.file.Path;
import java.security.KeyStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Regression coverage for the keystore-password bug fixed in SecureMode: the file must be
 * loadable again after a simulated restart (a fresh keyStore() bean call against the same file
 * path, deriving the password from scratch rather than reusing anything held in memory).
 */
@ExtendWith(MockitoExtension.class)
class SecurityConfigurationTest {

    @Mock
    private CryptoService cryptoService;

    @TempDir
    Path tempDir;

    private final SecurityConfiguration configuration = new SecurityConfiguration();

    @Test
    void keyStore_secureMode_reopensSuccessfullyAfterSimulatedRestart() {
        Path keystorePath = tempDir.resolve("secure-test.p12");
        SecurityMode secureMode = new SecureMode();
        String masterPassword = "correct-horse-battery-staple";

        KeyStore firstBoot = configuration.keyStore(keystorePath,
                configuration.keyStorePasswordBytes(secureMode, cryptoService, masterPassword));
        assertThat(firstBoot).isNotNull();

        // Simulate a restart: a brand new keyStore() bean call, deriving the password from
        // scratch again, against the same file the first call already wrote to disk.
        KeyStore secondBoot = configuration.keyStore(keystorePath,
                configuration.keyStorePasswordBytes(secureMode, cryptoService, masterPassword));
        assertThat(secondBoot).isNotNull();
        assertThat(secondBoot.getType()).isEqualTo("PKCS12");
    }

    @Test
    void keyStore_secureMode_wrongMasterPasswordOnRestartFailsToLoad() {
        Path keystorePath = tempDir.resolve("secure-wrong-password.p12");
        SecurityMode secureMode = new SecureMode();

        configuration.keyStore(keystorePath,
                configuration.keyStorePasswordBytes(secureMode, cryptoService, "correct-horse-battery-staple"));

        assertThatThrownBy(() ->
                configuration.keyStore(keystorePath,
                        configuration.keyStorePasswordBytes(secureMode, cryptoService, "a-different-password")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void keyStore_nonSecureMode_reopensSuccessfullyAfterSimulatedRestart() {
        Path keystorePath = tempDir.resolve("non-secure-test.p12");
        SecurityMode nonSecureMode = new NonSecureMode("configured-keystore-password");

        KeyStore firstBoot = configuration.keyStore(keystorePath,
                configuration.keyStorePasswordBytes(nonSecureMode, cryptoService, null));
        assertThat(firstBoot).isNotNull();

        KeyStore secondBoot = configuration.keyStore(keystorePath,
                configuration.keyStorePasswordBytes(nonSecureMode, cryptoService, null));
        assertThat(secondBoot).isNotNull();
    }

    @Test
    void keystorePathDefaultValue_resolvesToAbsolutePath_notALiteralFileColonDirectory() {
        // Regression guard for the bug this bean's Path-typed binding fixes: previously this
        // value was bound as a String and hand-parsed, leaving the "file:" scheme prefix intact
        // and causing Paths.get(...) to create a literal "./file:/home/.../keystore.p12"
        // directory tree under the working directory instead of resolving to an absolute path.
        // Spring resolves the nested ${user.home} placeholder itself before this reaches
        // PathEditor, so this test does the same substitution PathEditor would receive.
        String userHome = System.getProperty("user.home");
        String resolvedDefaultValue = "file:" + userHome + "/.pim/keystore.p12";

        PathEditor pathEditor = new PathEditor();
        pathEditor.setAsText(resolvedDefaultValue);
        Path resolved = (Path) pathEditor.getValue();

        assertThat(resolved).isEqualTo(Path.of(userHome, ".pim", "keystore.p12"));
        assertThat(resolved.toString()).doesNotContain("file:");
    }
}
