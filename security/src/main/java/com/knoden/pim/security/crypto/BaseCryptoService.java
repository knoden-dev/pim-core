package com.knoden.pim.security.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Abstract base implementation of CryptoService providing secure implementations
 * of salt, key, and password generation. Subclasses must implement the
 * encryption, decryption, and password hashing methods.
 */
public abstract class BaseCryptoService implements CryptoService {

    private static final Logger log = LoggerFactory.getLogger(BaseCryptoService.class);

    /**
     * Character sets for password generation
     */
    private static final String UPPERCASE = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String LOWERCASE = "abcdefghijklmnopqrstuvwxyz";
    private static final String NUMBERS = "0123456789";
    private static final String SPECIAL = "!@#$%^&*()_+-=[]{}|;:,.<>?";

    /**
     * Default salt size in bytes
     */
    private static final int SALT_SIZE = 16;

    private static final String PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256";
    // OWASP-recommended minimum for PBKDF2-HMAC-SHA256 (2023 guidance) - same constant SecureMode
    // already uses for its own, differently-purposed keystore-password derivation.
    private static final int PBKDF2_ITERATIONS = 210_000;
    private static final int DERIVED_KEY_LENGTH_BITS = 256;

    protected final SecureRandom secureRandom;

    public BaseCryptoService() {
        // Use the strongest SecureRandom implementation available
        this.secureRandom = new SecureRandom();
        // Force seeding immediately
        this.secureRandom.nextBytes(new byte[1]);
        log.debug("Initialized BaseCryptoService with SecureRandom provider: {}",
                secureRandom.getProvider().getName());
    }

    @Override
    public String generateSalt() {
        byte[] salt = new byte[SALT_SIZE];
        secureRandom.nextBytes(salt);
        String generatedSalt = Base64.getEncoder().encodeToString(salt);
        log.trace("Generated new salt");
        return generatedSalt;
    }

    @Override
    public String generateKey(int length) {
        if (length < MIN_KEY_LENGTH) {
            log.error("Invalid key length requested: {}", length);
            throw new IllegalArgumentException(
                    String.format("Key length must be at least %d bytes", MIN_KEY_LENGTH)
            );
        }
        byte[] key = new byte[length];
        secureRandom.nextBytes(key);
        String generatedKey = Base64.getEncoder().encodeToString(key);
        log.trace("Generated new key of length: {}", length);
        return generatedKey;
    }

    @Override
    public String generatePassword(int length) {
        if (length < MIN_PASSWORD_LENGTH) {
            log.error("Invalid password length requested: {}", length);
            throw new IllegalArgumentException(
                    String.format("Password length must be at least %d characters", MIN_PASSWORD_LENGTH)
            );
        }

        // Ensure at least one character from each required set
        List<Character> password = new java.util.ArrayList<>(length);
        password.add(randomChar(UPPERCASE));
        password.add(randomChar(LOWERCASE));
        password.add(randomChar(NUMBERS));
        password.add(randomChar(SPECIAL));

        // Fill remaining length with random chars from all sets
        String allChars = UPPERCASE + LOWERCASE + NUMBERS + SPECIAL;
        for (int i = password.size(); i < length; i++) {
            password.add(randomChar(allChars));
        }

        // Shuffle the characters
        Collections.shuffle(password, secureRandom);

        // Convert to string
        String generatedPassword = password.stream()
                .map(String::valueOf)
                .collect(Collectors.joining());

        log.trace("Generated new password of length: {}", length);
        return generatedPassword;
    }

    /**
     * Helper method to get a random character from a string
     */
    private char randomChar(String chars) {
        return chars.charAt(secureRandom.nextInt(chars.length()));
    }

    @Override
    public String deriveKeyFromPassphrase(String passphrase, String salt) {
        if (passphrase == null || passphrase.isBlank() || salt == null || salt.isBlank()) {
            log.error("Attempted key derivation with a null/blank passphrase or salt");
            throw new IllegalArgumentException("Neither passphrase nor salt can be null or blank.");
        }
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM);
            PBEKeySpec spec = new PBEKeySpec(
                    passphrase.toCharArray(),
                    salt.getBytes(StandardCharsets.UTF_8),
                    PBKDF2_ITERATIONS,
                    DERIVED_KEY_LENGTH_BITS);
            byte[] derivedKey = factory.generateSecret(spec).getEncoded();
            log.trace("Derived encryption key from passphrase");
            return Base64.getEncoder().encodeToString(derivedKey);
        } catch (GeneralSecurityException e) {
            log.error("Key derivation failed", e);
            throw new IllegalStateException("Failed to derive key from passphrase", e);
        }
    }

    // Abstract methods that must be implemented by subclasses
    @Override
    public abstract String encodePassword(String rawPassword);

    @Override
    public abstract boolean matchesPassword(String rawPassword, String encodedPassword);

    @Override
    public abstract String encryptText(String plainText, String key);

    @Override
    public abstract String decryptText(String encryptedText, String key);
}