package com.knoden.pim.security;

import com.knoden.pim.security.crypto.CryptoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import java.nio.charset.StandardCharsets;

/**
 * Default implementation of SecurityMode suitable for personal/local usage.
 * Uses the configured keystore password directly without additional derivation.
 * This mode is appropriate for single-user environments where the keystore
 * provides basic encryption without requiring additional password management.
 *
 * Thread-safety: This implementation is thread-safe as it maintains only
 * immutable state and uses thread-safe dependencies.
 */
@Component("nonSecureMode")
public class NonSecureMode implements SecurityMode {
    private static final Logger log = LoggerFactory.getLogger(NonSecureMode.class);

    private final String keystorePassword;

    /**
     * Creates a NonSecureMode instance using the configured keystore password.
     *
     * @param keystorePassword the password from application configuration
     */
    public NonSecureMode(
            @Value("${pim.security.keystore.password:${PIM_KEYSTORE_PASSWORD:changeit}}") String keystorePassword) {
        this.keystorePassword = keystorePassword;
        log.debug("Initialized NonSecureMode with configured keystore password");
    }

    /**
     * Returns the keystore password as configured in application properties.
     * In this mode, the master password is ignored as we use the direct
     * keystore password from configuration.
     *
     * @param masterPassword ignored in this mode
     * @param cryptoService not used in this mode but validated for consistency
     * @return the configured keystore password as UTF-8 bytes
     * @throws IllegalArgumentException if cryptoService is null
     */
    @Override
    public byte[] getKeyStorePassword(@Nullable String masterPassword,
                                      @NonNull CryptoService cryptoService) {
        if (cryptoService == null) {
            log.error("CryptoService cannot be null");
            throw new IllegalArgumentException("CryptoService cannot be null");
        }

        log.debug("Using configured keystore password");
        return keystorePassword.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Logs initialization information for default security mode.
     * Provides clear information about the security characteristics
     * of this mode.
     *
     * @param log the logger to use for initialization messages
     * @throws IllegalArgumentException if logger is null
     */
    @Override
    public void logInitialization(@NonNull Logger log) {
        if (log == null) {
            throw new IllegalArgumentException("Logger cannot be null");
        }

        log.info("Initializing default security mode");
        log.info("Using keystore-based encryption for data protection");
        log.info("Suitable for personal/local usage");
        log.debug("Password management handled through application configuration");
    }
}