package com.knoden.pim.security.key;

import jakarta.validation.constraints.Size;
import org.jspecify.annotations.NonNull;
import org.springframework.validation.annotation.Validated;
import java.security.Key;
import java.security.KeyStoreException;
import java.security.cert.Certificate;
import java.util.Set;

/**
 * Service for managing application keys and secrets securely.
 * Uses KeyStore for cryptographic keys and encrypted properties for application secrets.
 * All operations are thread-safe and handle sensitive data securely.
 */
@Validated
public interface KeyService {
    /**
     * Maximum allowed length for key aliases
     */
    int MAX_ALIAS_LENGTH = 256;

    /**
     * Maximum allowed length for secrets
     */
    int MAX_SECRET_LENGTH = 4096;

    /**
     * Stores a cryptographic key in the keystore.
     *
     * @param alias Unique identifier for the key
     * @param key The key to store
     * @param password Password to protect the key
     * @throws KeyStoreException if storing fails
     * @throws IllegalArgumentException if alias exceeds MAX_ALIAS_LENGTH or inputs are null/empty
     */
    void storeKey(@NonNull @Size(max = MAX_ALIAS_LENGTH) String alias,
                  @NonNull Key key,
                  char[] password) throws KeyStoreException;

    /**
     * Retrieves a cryptographic key from the keystore.
     *
     * @param alias Identifier of the key to retrieve
     * @param password Password protecting the key
     * @return The retrieved key
     * @throws KeyStoreException if retrieval fails
     * @throws IllegalArgumentException if alias exceeds MAX_ALIAS_LENGTH or inputs are null/empty
     */
    @NonNull
    Key getKey(@NonNull @Size(max = MAX_ALIAS_LENGTH) String alias,
               char[] password) throws KeyStoreException;

    /**
     * Retrieves a certificate from the keystore.
     *
     * @param alias Identifier of the certificate
     * @return The certificate, or null if not found
     * @throws KeyStoreException if retrieval fails
     * @throws IllegalArgumentException if alias exceeds MAX_ALIAS_LENGTH or is null/empty
     */
    Certificate getCertificate(@NonNull @Size(max = MAX_ALIAS_LENGTH) String alias)
            throws KeyStoreException;

    /**
     * Stores an encrypted secret in the keystore.
     * The secret is encrypted before storage using the service's encryption key.
     *
     * @param key Identifier for the secret
     * @param value The secret value to store
     * @throws KeyStoreException if storing fails
     * @throws IllegalArgumentException if key exceeds MAX_ALIAS_LENGTH, value exceeds
     *         MAX_SECRET_LENGTH, or inputs are null/empty
     */
    void storeSecret(@NonNull @Size(max = MAX_ALIAS_LENGTH) String key,
                     @NonNull @Size(max = MAX_SECRET_LENGTH) String value)
            throws KeyStoreException;

    /**
     * Retrieves and decrypts a secret from the keystore.
     *
     * @param key Identifier of the secret
     * @return The decrypted secret value
     * @throws KeyStoreException if retrieval or decryption fails
     * @throws IllegalArgumentException if key exceeds MAX_ALIAS_LENGTH or is null/empty
     */
    @NonNull
    String getSecret(@NonNull @Size(max = MAX_ALIAS_LENGTH) String key)
            throws KeyStoreException;

    /**
     * Lists all key aliases in the keystore.
     *
     * @return Unmodifiable set of key aliases
     * @throws KeyStoreException if listing fails
     */
    @NonNull
    Set<String> listKeys() throws KeyStoreException;

    /**
     * Checks if a key exists in the keystore.
     *
     * @param alias The alias to check
     * @return true if the key exists, false otherwise
     * @throws KeyStoreException if check fails
     * @throws IllegalArgumentException if alias exceeds MAX_ALIAS_LENGTH or is null/empty
     */
    boolean keyExists(@NonNull @Size(max = MAX_ALIAS_LENGTH) String alias)
            throws KeyStoreException;

    /**
     * Deletes a key from the keystore.
     *
     * @param alias Identifier of the key to delete
     * @throws KeyStoreException if deletion fails
     * @throws IllegalArgumentException if alias exceeds MAX_ALIAS_LENGTH or is null/empty
     */
    void deleteKey(@NonNull @Size(max = MAX_ALIAS_LENGTH) String alias)
            throws KeyStoreException;
}