package com.knoden.pim.security;

import com.knoden.pim.security.crypto.CryptoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

/**
 * Implementation of SecurityMode that provides full security features.
 * Requires a master password and uses secure key derivation with a consistent
 * salt for keystore password generation.
 *
 * Thread-safety: This implementation is thread-safe as it maintains no state
 * and uses thread-safe components.
 */
@Component("secureMode")
public class SecureMode implements SecurityMode {
    private static final Logger log = LoggerFactory.getLogger(SecureMode.class);
    private static final String SECURE_MODE_NAME = "secure";

    // Fixed salt for keystore password derivation to ensure consistent password generation
    private static final String KEYSTORE_SALT = "pim-keystore-salt";

    private static final String PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256";
    // OWASP-recommended minimum for PBKDF2-HMAC-SHA256 (2023 guidance)
    private static final int PBKDF2_ITERATIONS = 210_000;
    private static final int DERIVED_KEY_LENGTH_BITS = 256;

    /**
     * Derives a keystore password using the master password and a fixed salt via PBKDF2.
     * This ensures the same keystore password is generated consistently - byte for byte,
     * on every application start - for the same master password.
     *
     * <p>Deliberately does not use {@link CryptoService#encodePassword}: that method wraps
     * BCrypt, which embeds a fresh random salt into its output on every call and is designed
     * for one-way credential storage, not reproducible key derivation. Using it here previously
     * meant the derived keystore password changed on every application restart, permanently
     * locking the keystore file after the first write.
     *
     * @param masterPassword the master password provided by the user
     * @param cryptoService present for interface consistency with {@link NonSecureMode}; not
     *                       used for derivation here since PBKDF2 requires no external service
     * @return the derived keystore password as a byte array (UTF-8 bytes of a Base64 string,
     *         so it round-trips safely through the {@code String}/{@code char[]} conversions
     *         {@code DefaultKeyService} performs on it)
     * @throws IllegalArgumentException if masterPassword or cryptoService is null
     * @throws IllegalStateException if password derivation fails
     */
    @Override
    public byte[] getKeyStorePassword(
            @Nullable String masterPassword,
            @NonNull CryptoService cryptoService) {

        // Validate inputs
        if (cryptoService == null) {
            log.error("CryptoService cannot be null");
            throw new IllegalArgumentException("CryptoService cannot be null");
        }

        if (masterPassword == null || masterPassword.isEmpty()) {
            log.error("Master password is required in secure mode");
            throw new IllegalArgumentException(
                    "Master password is required in secure mode and cannot be empty");
        }

        try {
            log.debug("Deriving keystore password using PBKDF2 with fixed salt");
            SecretKeyFactory factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM);
            PBEKeySpec spec = new PBEKeySpec(
                    masterPassword.toCharArray(),
                    KEYSTORE_SALT.getBytes(StandardCharsets.UTF_8),
                    PBKDF2_ITERATIONS,
                    DERIVED_KEY_LENGTH_BITS);
            byte[] derivedKey = factory.generateSecret(spec).getEncoded();
            String encoded = Base64.getEncoder().encodeToString(derivedKey);
            log.debug("Successfully derived keystore password");
            return encoded.getBytes(StandardCharsets.UTF_8);

        } catch (GeneralSecurityException e) {
            log.error("Failed to derive keystore password from master password", e);
            throw new IllegalStateException(
                    "Failed to generate keystore password from master password", e);
        }
    }

    /**
     * Logs initialization information for secure mode.
     * Provides details about security features and requirements.
     *
     * @param log the logger to use for initialization messages
     * @throws IllegalArgumentException if logger is null
     */
    @Override
    public void logInitialization(@NonNull Logger log) {
        if (log == null) {
            throw new IllegalArgumentException("Logger cannot be null");
        }

        log.info("Initializing security in SECURE mode");
        log.info("Full security features are enabled");
        log.info("Master password is required for all sensitive operations");
        log.debug("Using fixed salt for keystore password derivation");
    }

    /**
     * Returns the name of this security mode.
     *
     * @return the string "secure"
     */
    @Override
    public String toString() {
        return SECURE_MODE_NAME;
    }
}