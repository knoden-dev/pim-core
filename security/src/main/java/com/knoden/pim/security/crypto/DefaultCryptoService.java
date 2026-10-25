package com.knoden.pim.security.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

/**
 * Default implementation of the CryptoService; password hashing uses the application's PasswordEncoder
 * and AES-256-GCM for text encryption/decryption.
 */
@Service
@Primary
public class DefaultCryptoService extends BaseCryptoService {

    private static final Logger log = LoggerFactory.getLogger(DefaultCryptoService.class);
    private static final String CIPHER_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String KEY_ALGORITHM = "AES";
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    // The same encoder that hashes new credentials (SecurityConfiguration), so hashing and
    // verification can never disagree on the algorithm.
    private final PasswordEncoder passwordEncoder;
    // Reuses the force-seeded instance BaseCryptoService's constructor already creates - this
    // used to shadow it with a second, separately-constructed SecureRandom of the same name (a
    // real bug found by code review, 2026-09-04), wasting an allocation and leaving the parent's
    // already-initialized instance silently unused.

    /**
     * Constructs the default service using a BCrypt password encoder.
     */
    public DefaultCryptoService(PasswordEncoder passwordEncoder) {
        super();
        this.passwordEncoder = passwordEncoder;
        log.debug("Initialized DefaultCryptoService with the application's PasswordEncoder");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String encodePassword(String rawPassword) {
        if (rawPassword == null) {
            log.error("Attempted to encode null password");
            throw new IllegalArgumentException("The raw password cannot be null.");
        }
        log.trace("Encoding password");
        return passwordEncoder.encode(rawPassword);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean matchesPassword(String rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null) {
            log.error("Attempted to match with null password(s)");
            throw new IllegalArgumentException("Neither the raw password nor the encoded password can be null.");
        }
        log.trace("Matching password");
        try {
            return passwordEncoder.matches(rawPassword, encodedPassword);
        } catch (AssertionError refused) {
            // A FIPS 140-3 module in approved-only mode (Bouncy Castle FIPS) refuses to run PBKDF2 on a
            // password under 112 bits, as an AssertionError: such a password can't be the account's
            // (they need 15 characters), so it doesn't match - refused, audited and counted like any
            // wrong password, instead of escaping as a server error.
            log.warn("The cryptographic module refused to check a password: {}", refused.getMessage());
            return false;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String encryptText(String plainText, String key) {
        try {
            if (plainText == null || key == null) {
                log.error("Attempted encryption with null plainText or key");
                throw new IllegalArgumentException("Neither plainText nor key can be null.");
            }

            SecretKeySpec secretKey = deriveKey(key);
            byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));

            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);

            log.trace("Successfully encrypted text");
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            log.error("Encryption failed", e);
            throw new IllegalStateException("Failed to encrypt text", e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String decryptText(String encryptedText, String key) {
        try {
            if (encryptedText == null || key == null) {
                log.error("Attempted decryption with null encryptedText or key");
                throw new IllegalArgumentException("Neither encryptedText nor key can be null.");
            }

            byte[] combined = Base64.getDecoder().decode(encryptedText);
            byte[] iv = Arrays.copyOfRange(combined, 0, GCM_IV_LENGTH_BYTES);
            byte[] ciphertext = Arrays.copyOfRange(combined, GCM_IV_LENGTH_BYTES, combined.length);

            SecretKeySpec secretKey = deriveKey(key);
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            byte[] decrypted = cipher.doFinal(ciphertext);

            log.trace("Successfully decrypted text");
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("Decryption failed", e);
            throw new IllegalStateException("Failed to decrypt text", e);
        }
    }

    /** Full 32-byte SHA-256 digest, not truncated - AES-256, matching what this class claims. */
    private static SecretKeySpec deriveKey(String key) throws java.security.NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] keyBytes = digest.digest(key.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(keyBytes, KEY_ALGORITHM);
    }
}