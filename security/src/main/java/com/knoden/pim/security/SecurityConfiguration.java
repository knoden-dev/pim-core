package com.knoden.pim.security;

import com.knoden.pim.security.crypto.CryptoService;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;

import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.security.KeyStore;
import com.knoden.pim.security.key.DefaultKeyService;

@Configuration
public class SecurityConfiguration {
    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);
    private static final String KEYSTORE_TYPE = "PKCS12";

    @Bean
    @Primary
    public SecurityMode securityMode(
            @Value("${pim.security.enabled:false}") boolean securityEnabled,
            @Qualifier("secureMode") SecurityMode secureMode,
            @Qualifier("nonSecureMode") SecurityMode nonSecureMode) {

        SecurityMode selectedMode = securityEnabled ? secureMode : nonSecureMode;
        log.info("Security mode: {}", securityEnabled ? "SECURE" : "NON-SECURE");
        return selectedMode;
    }

    /**
     * Derives the keystore password once, so it's computed a single time at startup rather than
     * independently by both this configuration's {@code keyStore} bean and {@code DefaultKeyService}'s
     * constructor (a real, confirmed duplicate finding from code review, 2026-09-04: SecureMode's
     * derivation is a deliberately expensive 210,000-iteration PBKDF2 pass, so computing it twice
     * doubled an already-intentional multi-hundred-millisecond startup cost for no benefit - the
     * result is a pure function of masterPassword/securityMode, safe to share as a bean).
     */
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "pim.security.keystore.enabled", havingValue = "true", matchIfMissing = true)
    public byte[] keyStorePasswordBytes(
            SecurityMode securityMode,
            CryptoService cryptoService,
            @Value("${pim.security.master-password:${PIM_MASTER_PASSWORD:}}") @Nullable String masterPassword) {
        return securityMode.getKeyStorePassword(masterPassword, cryptoService);
    }

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "pim.security.keystore.enabled", havingValue = "true", matchIfMissing = true)
    public KeyStore keyStore(
            // Bound directly as a Path (not String) so Spring's PathEditor parses the "file:" URI
            // scheme correctly via Paths.get(URI) - binding this as a String and hand-rolling the
            // parsing previously left the "file:" prefix intact, so Paths.get(String) treated it
            // as a literal relative path segment and silently created a "./file:/home/.../keystore.p12"
            // directory tree under the process's working directory instead of ~/.pim/keystore.p12.
            @Value("${pim.security.keystore.path:file:${user.home}/.pim/keystore.p12}") Path keystoreFilePath,
            byte[] keyStorePasswordBytes,
            // A password the file may still be on (PIM Desktop before 0.92.2: "changeit"): one that
            // opens it is replaced by keyStorePasswordBytes, secrets included, before it's loaded.
            @Value("${pim.security.keystore.previous-password:}") @Nullable String previousPassword,
            CryptoService cryptoService) {

        if (keystoreFilePath == null) {
            throw new IllegalArgumentException("Keystore path must be specified");
        }

        try {
            // The SAME password DefaultKeyService uses to re-persist this file - previously this
            // bean opened the file with a separate, static config value while DefaultKeyService
            // re-saved it via SecurityMode's derivation, so in secure mode the file became
            // unreadable the moment anything triggered a save.
            char[] password = new String(keyStorePasswordBytes, StandardCharsets.UTF_8).toCharArray();
            log.debug("Password length: {}", password.length);

            KeyStore keyStore = KeyStore.getInstance(KEYSTORE_TYPE);
            createKeystoreDirectory(keystoreFilePath);

            if (Files.exists(keystoreFilePath)) {
                log.debug("Loading existing keystore from: {}", keystoreFilePath);
                try {
                    load(keyStore, keystoreFilePath, password);
                } catch (java.io.IOException wrongPassword) {
                    if (previousPassword == null || previousPassword.isEmpty()
                            || !DefaultKeyService.changePassword(keystoreFilePath,
                                    previousPassword.getBytes(StandardCharsets.UTF_8), keyStorePasswordBytes, cryptoService)) {
                        log.error("Failed to load keystore: {}", wrongPassword.getMessage());
                        throw wrongPassword;
                    }
                    load(keyStore, keystoreFilePath, password);
                }
            } else {
                log.debug("Creating new keystore at: {}", keystoreFilePath);
                keyStore.load(null, password);
                storeNew(keyStore, keystoreFilePath, password);
                log.debug("Successfully stored new keystore");
            }

            return keyStore;

        } catch (Exception e) {
            log.error("Failed to setup keystore with error: {}", e.getMessage(), e);
            throw new IllegalStateException("Failed to setup keystore", e);
        }
    }

    /**
     * Writes a new key store owner-only from the start: to a temporary file beside it, made
     * owner-only before anything is written, then moved into place (as DefaultKeyService's
     * persistKeyStore does). Writing the file first and restricting it after left it readable by
     * others, under the usual umask, while it was written.
     */
    static void storeNew(KeyStore keyStore, Path file, char[] password) throws Exception {
        Path temp = Files.createTempFile(file.toAbsolutePath().getParent(), file.getFileName().toString(), ".tmp");
        try {
            ownerOnly(temp, "rw-------");
            try (java.io.OutputStream out = Files.newOutputStream(temp)) {
                keyStore.store(out, password);
            }
            try {
                Files.move(temp, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, file);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void load(KeyStore keyStore, Path file, char[] password) throws Exception {
        try (FileInputStream fis = new FileInputStream(file.toFile())) {
            keyStore.load(fis, password);
        }
    }

    /**
     * Makes {@code path} readable by its owner only where the file system has POSIX permissions.
     * Windows (NTFS) has none: setting them throws, which stopped every first start there; a
     * folder in the user's own profile is already private to them.
     */
    static void ownerOnly(Path path, String permissions) throws java.io.IOException {
        if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(path, java.nio.file.attribute.PosixFilePermissions.fromString(permissions));
        }
    }

    private void createKeystoreDirectory(Path keystorePath) throws Exception {
        Path directory = keystorePath.getParent();
        if (!Files.exists(directory)) {
            Files.createDirectories(directory);
            ownerOnly(directory, "rwx------");
            log.info("Created secure keystore directory: {}", directory);
        }
    }

    @Bean
    public PasswordEncoder passwordEncoder(@Value("${pim.security.password-hash:bcrypt}") String algorithm) {
        // Stored hashes carry their algorithm as a {prefix}; new ones use the configured algorithm.
        // "pbkdf2" (PBKDF2-HMAC-SHA256, 310,000 iterations) is FIPS 140-3 approved; BCrypt is not.
        // Hashes without a prefix are upstream PIM's plain BCrypt and still verify; a successful
        // login re-hashes them with the configured algorithm (see BaseCredentialService).
        Map<String, PasswordEncoder> encoders = Map.of(
                "bcrypt", new BCryptPasswordEncoder(12),
                "pbkdf2", Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8());
        if (!encoders.containsKey(algorithm)) {
            throw new IllegalStateException("pim.security.password-hash must be one of " + encoders.keySet());
        }
        DelegatingPasswordEncoder encoder = new DelegatingPasswordEncoder(algorithm, encoders);
        encoder.setDefaultPasswordEncoderForMatches(encoders.get("bcrypt"));
        return encoder;
    }
}