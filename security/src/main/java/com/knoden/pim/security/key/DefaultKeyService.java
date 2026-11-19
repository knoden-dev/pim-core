package com.knoden.pim.security.key;

import com.knoden.pim.security.SecurityMode;
import com.knoden.pim.security.crypto.CryptoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.UnrecoverableEntryException;
import java.security.cert.Certificate;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Default implementation of KeyService that supports both secure and non-secure modes.
 * Manages keys and secrets using a KeyStore with configurable security levels.
 *
 * Thread-safety: the KeyStore it holds isn't safe to share, and every entry lives in one file, so
 * each call that reads or changes the store holds this service's lock, and a save replaces the
 * whole file at once (a new file beside it, owner-only, moved over it). Calls once weren't
 * serialized: two writers at once (IM's and Social's vaults, Multiuser's AI keys) could lose one's
 * entry or leave a half-written file, and each edition kept a lock of its own.
 */
// Off when pim.security.keystore.enabled=false (the headless server): nothing there uses a key
// store, so the server touches no key store file at all.
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "pim.security.keystore.enabled", havingValue = "true", matchIfMissing = true)
@Service
public class DefaultKeyService implements KeyService {
    private static final Logger log = LoggerFactory.getLogger(DefaultKeyService.class);

    private static final String KEYSTORE_TYPE = "PKCS12";

    private final KeyStore keyStore;
    private final CryptoService cryptoService;
    private final byte[] keyStorePasswordBytes;
    private final Path keystorePath;

    /**
     * Creates a KeyService instance with the specified security configuration.
     *
     * @param keyStore the KeyStore to use for storage
     * @param cryptoService the CryptoService to use for cryptographic operations
     * @param securityMode the security mode to operate in
     * @param keystorePath path to the keystore file
     * @param keyStorePasswordBytes the keystore password, already derived once by
     *                               SecurityConfiguration's shared bean (SecureMode's derivation is
     *                               a deliberately expensive 210,000-iteration PBKDF2 pass - this
     *                               class used to redundantly re-derive it, doubling that cost on
     *                               every startup for no benefit; see SecurityConfiguration's own
     *                               Javadoc)
     * @throws IllegalArgumentException if required parameters are null or invalid
     */
    // Marked: with changePassword's private constructor beside it, Spring can't otherwise tell
    // which one to use and asked for a default one (PIM Desktop failed to start, 2026-11-18).
    @org.springframework.beans.factory.annotation.Autowired
    public DefaultKeyService(
            @NonNull KeyStore keyStore,
            @NonNull CryptoService cryptoService,
            @NonNull SecurityMode securityMode,
            @Value("${pim.security.keystore.path:file:${user.home}/.pim/keystore.p12}") @NonNull Path keystorePath,
            @NonNull byte[] keyStorePasswordBytes) {

        this(keyStore, cryptoService, keystorePath, keyStorePasswordBytes);
        if (securityMode == null) throw new IllegalArgumentException("SecurityMode cannot be null");

        securityMode.logInitialization(log);
        log.info("KeyService initialized with keystore: {}", keystorePath);
    }

    private DefaultKeyService(KeyStore keyStore, CryptoService cryptoService, Path keystorePath,
                              byte[] keyStorePasswordBytes) {
        if (keyStore == null) throw new IllegalArgumentException("KeyStore cannot be null");
        if (cryptoService == null) throw new IllegalArgumentException("CryptoService cannot be null");
        if (keystorePath == null) throw new IllegalArgumentException("KeystorePath cannot be null");
        if (keyStorePasswordBytes == null) throw new IllegalArgumentException("KeyStorePasswordBytes cannot be null");

        this.keyStore = keyStore;
        this.cryptoService = cryptoService;
        this.keyStorePasswordBytes = keyStorePasswordBytes;
        this.keystorePath = keystorePath;
    }

    /**
     * Moves the key store file at {@code file} from password {@code from} to {@code to}. The
     * secrets in it are re-encrypted too, since each is encrypted with a key made from the store's
     * password as well as kept under it; other key entries and certificates are carried over. The
     * new file is written beside the old one, owner only, and then moved over it, so a stop half
     * way leaves the old file as it was.
     *
     * @return false, changing nothing, when {@code from} doesn't open the file (or there is none)
     */
    public static boolean changePassword(@NonNull Path file, byte @NonNull [] from, byte @NonNull [] to,
                                         @NonNull CryptoService cryptoService) throws KeyStoreException {
        char[] fromChars = new String(from, StandardCharsets.UTF_8).toCharArray();
        char[] toChars = new String(to, StandardCharsets.UTF_8).toCharArray();
        Path temporary = file.resolveSibling(file.getFileName() + ".new");
        try {
            if (!java.nio.file.Files.exists(file)) {
                return false;
            }
            KeyStore old = KeyStore.getInstance(KEYSTORE_TYPE);
            try (java.io.InputStream in = java.nio.file.Files.newInputStream(file)) {
                old.load(in, fromChars);
            } catch (java.io.IOException notThisPassword) {
                return false;
            }
            DefaultKeyService reading = new DefaultKeyService(old, cryptoService, file, from);
            KeyStore next = KeyStore.getInstance(KEYSTORE_TYPE);
            next.load(null, toChars);
            java.nio.file.Files.deleteIfExists(temporary);
            java.nio.file.Files.createFile(temporary);
            ownerOnly(temporary);
            DefaultKeyService writing = new DefaultKeyService(next, cryptoService, temporary, to);
            for (String alias : Collections.list(old.aliases())) {
                if (old.isCertificateEntry(alias)) {
                    next.setCertificateEntry(alias, old.getCertificate(alias));
                    continue;
                }
                Key key = old.getKey(alias, fromChars);
                if (key instanceof SecretData || reading.storedSecret(key.getEncoded()).isPresent()) {
                    writing.storeSecret(alias, reading.getSecret(alias));
                } else {
                    next.setKeyEntry(alias, key, toChars, old.getCertificateChain(alias));
                }
            }
            writing.persistKeyStore();
            try {
                java.nio.file.Files.move(temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                java.nio.file.Files.move(temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            log.info("Key store moved to its new password: {}", file);
            return true;
        } catch (java.io.IOException | java.security.GeneralSecurityException e) {
            throw new KeyStoreException("Failed to change the key store's password", e);
        } finally {
            Arrays.fill(fromChars, '\0');
            Arrays.fill(toChars, '\0');
            try {
                java.nio.file.Files.deleteIfExists(temporary);
            } catch (java.io.IOException ignored) {
                // Only a leftover beside the key store; the next change deletes it first.
            }
        }
    }

    private static void ownerOnly(Path file) throws java.io.IOException {
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            java.nio.file.Files.setPosixFilePermissions(file,
                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        }
    }

    @Override
    public synchronized void storeKey(String alias, Key key, char[] password) throws KeyStoreException {
        validateAlias(alias);
        if (key == null) {
            throw new IllegalArgumentException("Key cannot be null");
        }
        validatePassword(password);

        char[] passwordCopy = null;
        try {
            passwordCopy = Arrays.copyOf(password, password.length);
            keyStore.setKeyEntry(alias, key, passwordCopy, null);
            persistKeyStore();
            log.debug("Stored key with alias: {}", alias);
        } finally {
            if (passwordCopy != null) {
                Arrays.fill(passwordCopy, '\0');
            }
        }
    }

    @Override
    public synchronized Key getKey(String alias, char[] password) throws KeyStoreException {
        validateAlias(alias);
        validatePassword(password);

        char[] passwordCopy = null;
        try {
            passwordCopy = Arrays.copyOf(password, password.length);
            Key key = keyStore.getKey(alias, passwordCopy);
            if (key == null) {
                throw new KeyStoreException("No key found for alias: " + alias);
            }
            return key;
        } catch (NoSuchAlgorithmException | UnrecoverableEntryException e) {
            log.error("Failed to retrieve key: alias={}", alias, e);
            throw new KeyStoreException("Failed to retrieve key: " + alias, e);
        } finally {
            if (passwordCopy != null) {
                Arrays.fill(passwordCopy, '\0');
            }
        }
    }

    @Override
    public synchronized Certificate getCertificate(String alias) throws KeyStoreException {
        validateAlias(alias);
        return keyStore.getCertificate(alias);
    }

    @Override
    public synchronized void storeSecret(String key, String value) throws KeyStoreException {
        validateAlias(key);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("Secret value cannot be null or empty");
        }
        if (value.length() > MAX_SECRET_LENGTH) {
            throw new IllegalArgumentException("Secret value exceeds maximum length");
        }

        try {
            String salt = cryptoService.generateSalt();
            SecretData secretData = new SecretData(value, salt, keyStorePasswordBytes);
            keyStore.setKeyEntry(key, secretData,
                    new String(keyStorePasswordBytes, StandardCharsets.UTF_8).toCharArray(), null);
            persistKeyStore();
            log.debug("Stored secret with key: {}", key);
        } catch (Exception e) {
            log.error("Failed to store secret: key={}", key, e);
            throw new KeyStoreException("Failed to store secret", e);
        }
    }

    @Override
    public synchronized String getSecret(String key) throws KeyStoreException {
        validateAlias(key);

        try {
            Key keyEntry = keyStore.getKey(key, new String(keyStorePasswordBytes, StandardCharsets.UTF_8).toCharArray());

            if (keyEntry == null) {
                throw new KeyStoreException("No secret found for key: " + key);
            }

            // A secret read back in this run is still a SecretData; one read from the keystore file
            // comes back as a plain key holding SecretData's encoded form (salt and ciphertext).
            // Before 0.21.0 that form was the ciphertext alone, and this returned it as the secret.
            if (keyEntry instanceof SecretData secretData) {
                return secretData.decryptValue(keyStorePasswordBytes);
            }
            return storedSecret(keyEntry.getEncoded())
                    .map(stored -> stored.decryptValue(keyStorePasswordBytes))
                    .orElseThrow(() -> new KeyStoreException("Not a stored secret: " + key));

        } catch (NoSuchAlgorithmException | UnrecoverableEntryException e) {
            log.error("Failed to retrieve secret: key={}", key, e);
            throw new KeyStoreException("Failed to retrieve secret: " + key, e);
        }
    }

    @Override
    public synchronized Set<String> listKeys() throws KeyStoreException {
        return Collections.list(keyStore.aliases())
                .stream()
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public synchronized boolean keyExists(String alias) throws KeyStoreException {
        validateAlias(alias);
        return keyStore.containsAlias(alias);
    }

    @Override
    public synchronized void deleteKey(String alias) throws KeyStoreException {
        validateAlias(alias);
        keyStore.deleteEntry(alias);
        persistKeyStore();
        log.debug("Deleted key with alias: {}", alias);
    }

    private void validateAlias(String alias) {
        if (alias == null || alias.isEmpty()) {
            throw new IllegalArgumentException("Alias cannot be null or empty");
        }
        if (alias.length() > MAX_ALIAS_LENGTH) {
            throw new IllegalArgumentException("Alias length exceeds maximum allowed");
        }
    }

    private void validatePassword(char[] password) {
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Password cannot be null or empty");
        }
    }

    /** Writes the store to a new owner-only file beside the old one and moves it over it, so a crash
     * mid-write leaves the old file whole. Called with the lock held. */
    private void persistKeyStore() throws KeyStoreException {
        Path temp = null;
        try {
            Path folder = keystorePath.toAbsolutePath().getParent();
            temp = java.nio.file.Files.createTempFile(folder, keystorePath.getFileName().toString(), ".tmp");
            ownerOnly(temp);
            try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(temp)) {
                keyStore.store(out, new String(keyStorePasswordBytes, StandardCharsets.UTF_8).toCharArray());
            }
            try {
                java.nio.file.Files.move(temp, keystorePath, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                java.nio.file.Files.move(temp, keystorePath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            temp = null;
        } catch (Exception e) {
            throw new KeyStoreException("Failed to persist keystore", e);
        } finally {
            if (temp != null) {
                try {
                    java.nio.file.Files.deleteIfExists(temp);
                } catch (java.io.IOException ignored) {
                    // Only a leftover temp file; the store itself is unchanged.
                }
            }
        }
    }

    /** The stored secret in {@code encoded} (see SecretData#getEncoded), or empty when it isn't
     * one (a key stored some other way). */
    private java.util.Optional<SecretData> storedSecret(byte[] encoded) {
        if (encoded == null || encoded.length <= SecretData.MAGIC.length
                || !Arrays.equals(Arrays.copyOf(encoded, SecretData.MAGIC.length), SecretData.MAGIC)) {
            return java.util.Optional.empty();
        }
        int saltLength = encoded[SecretData.MAGIC.length] & 0xff;
        int saltStart = SecretData.MAGIC.length + 1;
        if (encoded.length < saltStart + saltLength) {
            return java.util.Optional.empty();
        }
        String storedSalt = new String(encoded, saltStart, saltLength, StandardCharsets.UTF_8);
        return java.util.Optional.of(new SecretData(
                Arrays.copyOfRange(encoded, saltStart + saltLength, encoded.length), storedSalt));
    }

    /**
     * Internal class for storing encrypted secrets.
     * Implements SecretKey to allow storage in KeyStore.
     * Ensures encryption keys meet minimum length requirements.
     */
    private class SecretData implements SecretKey {
        private static final long serialVersionUID = 1L;
        /** Starts the encoded form: "PIMS" and a format version. Then the salt's length (one
         * byte), the salt (UTF-8) and the ciphertext. */
        private static final byte[] MAGIC = {'P', 'I', 'M', 'S', 1};
        private final byte[] encryptedData;
        private final String salt;

        private SecretData(byte[] encryptedData, String salt) {
            this.encryptedData = encryptedData;
            this.salt = salt;
        }

        SecretData(String value, String salt, byte[] password) {
            this.salt = salt;
            // Create a properly sized key using both password and salt
            String keyMaterial = Base64.getEncoder().encodeToString(password)
                    + Base64.getEncoder().encodeToString(salt.getBytes(StandardCharsets.UTF_8));

            // Ensure minimum length
            while (keyMaterial.length() < 44) {
                keyMaterial += keyMaterial;
            }

            try {
                String encrypted = cryptoService.encryptText(value, keyMaterial);
                this.encryptedData = Base64.getDecoder().decode(encrypted);
            } finally {
                Arrays.fill(keyMaterial.toCharArray(), '\0');
            }
        }

        String decryptValue(byte[] password) {
            // Use same key derivation as above
            String keyMaterial = Base64.getEncoder().encodeToString(password)
                    + Base64.getEncoder().encodeToString(salt.getBytes(StandardCharsets.UTF_8));

            while (keyMaterial.length() < 44) {
                keyMaterial += keyMaterial;
            }

            try {
                return cryptoService.decryptText(
                        Base64.getEncoder().encodeToString(encryptedData),
                        keyMaterial
                );
            } finally {
                Arrays.fill(keyMaterial.toCharArray(), '\0');
            }
        }

        @Override
        public String getAlgorithm() {
            return "AES";
        }

        @Override
        public String getFormat() {
            return null;
        }

        /** What the keystore file keeps: {@link #MAGIC}, the salt and the ciphertext, so a reload
         * can decrypt it (see DefaultKeyService#storedSecret). */
        @Override
        public byte[] getEncoded() {
            byte[] saltBytes = salt.getBytes(StandardCharsets.UTF_8);
            if (saltBytes.length > 255) {
                throw new IllegalStateException("Salt too long");
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            out.writeBytes(MAGIC);
            out.write(saltBytes.length);
            out.writeBytes(saltBytes);
            out.writeBytes(encryptedData);
            return out.toByteArray();
        }
    }
}