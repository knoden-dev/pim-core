package com.knoden.pim.security;

import com.knoden.pim.security.crypto.CryptoService;
import org.slf4j.Logger;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Defines the security behavior for key storage and encryption.
 * Implementations provide different security levels and behaviors
 * for handling keystore passwords and access.
 *
 * @see SecureMode
 * @see NonSecureMode
 */
public interface SecurityMode {
    /**
     * Gets the password to use for the keystore. Different implementations
     * may handle the password differently (e.g., deriving from master password
     * or using a default value).
     *
     * @param masterPassword optional master password (required for secure mode)
     * @param cryptoService service for cryptographic operations
     * @return byte array containing the keystore password
     * @throws IllegalArgumentException if password requirements are not met
     * @throws IllegalStateException if password generation fails
     */
    byte[] getKeyStorePassword(@Nullable String masterPassword,
                               @NonNull CryptoService cryptoService);

    /**
     * Logs appropriate initialization messages for the security mode.
     * Used to inform administrators and users about the security level
     * being used.
     *
     * @param log logger instance to use for output
     */
    void logInitialization(@NonNull Logger log);
}