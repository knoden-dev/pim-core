package com.knoden.pim.security.crypto;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test suite for BaseCryptoService.
 * Verifies cryptographic operations including salt, key, and password generation.
 */
class BaseCryptoServiceTest {

    private static final Logger logger = LoggerFactory.getLogger(BaseCryptoServiceTest.class);
    private static final int SAMPLE_SIZE = 1000;
    private TestCryptoService cryptoService;

    /**
     * Test implementation of BaseCryptoService.
     * Implements abstract methods with placeholder behavior for testing base functionality.
     */
    private static class TestCryptoService extends BaseCryptoService {
        @Override
        public String encodePassword(String rawPassword) {
            return "encoded:" + rawPassword;
        }

        @Override
        public boolean matchesPassword(String rawPassword, String encodedPassword) {
            return encodedPassword.equals("encoded:" + rawPassword);
        }

        @Override
        public String encryptText(String plainText, String key) {
            return "encrypted:" + plainText;
        }

        @Override
        public String decryptText(String encryptedText, String key) {
            return encryptedText.substring("encrypted:".length());
        }
    }

    @BeforeEach
    void setUp() {
        logger.info("Initializing TestCryptoService");
        cryptoService = new TestCryptoService();
    }

    /**
     * Tests key generation with various lengths.
     */
    @ParameterizedTest
    @ValueSource(ints = {128, 192, 256, 512})
    void generateKey_shouldCreateValidKeys(int length) {
        logger.info("Testing key generation with length: {}", length);

        String key = cryptoService.generateKey(length);

        // Verify it's valid Base64
        assertDoesNotThrow(() -> Base64.getDecoder().decode(key),
                "Generated key should be valid Base64");

        // Test uniqueness for same length
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            assertTrue(keys.add(cryptoService.generateKey(length)),
                    "Generated keys should be unique");
        }
    }

    /**
     * Verifies that key generation fails with invalid lengths.
     */
    @Test
    void generateKey_shouldThrowExceptionForInvalidLength() {
        logger.info("Testing key generation with invalid length");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> cryptoService.generateKey(1) // Using very small length that should be invalid
        );

        assertTrue(exception.getMessage().contains("Key length must be at least"),
                "Exception message should mention minimum length");
    }

    /**
     * Verifies that generated salts are:
     * 1. Always valid Base64
     * 2. Of consistent length
     * 3. Unique across multiple generations
     */
    @Test
    void generateSalt_shouldCreateUniqueValidSalts() {
        logger.info("Testing salt generation uniqueness and validity");

        Set<String> salts = new HashSet<>();
        int firstSaltLength = -1;

        for (int i = 0; i < SAMPLE_SIZE; i++) {
            String salt = cryptoService.generateSalt();

            // Test Base64 validity
            assertDoesNotThrow(() -> Base64.getDecoder().decode(salt),
                    "Generated salt should be valid Base64");

            // Test consistent length
            if (firstSaltLength == -1) {
                firstSaltLength = salt.length();
            } else {
                assertEquals(firstSaltLength, salt.length(),
                        "All salts should have consistent length");
            }

            // Test uniqueness
            assertTrue(salts.add(salt),
                    "Generated salts should be unique");
        }

        logger.debug("Successfully generated and validated {} unique salts", SAMPLE_SIZE);
    }

    /**
     * Tests password generation requirements:
     * 1. Minimum length
     * 2. Character set requirements
     * 3. Uniqueness
     */
    @ParameterizedTest
    @ValueSource(ints = {12, 16, 20, 32})
    void generatePassword_shouldCreateCompliantPasswords(int length) {
        logger.info("Testing password generation with length: {}", length);

        Set<String> passwords = new HashSet<>();

        for (int i = 0; i < 100; i++) {
            String password = cryptoService.generatePassword(length);

            assertEquals(length, password.length(),
                    "Password should be exactly the requested length");

            assertTrue(password.matches(".*[A-Z].*"),
                    "Password should contain uppercase letters");
            assertTrue(password.matches(".*[a-z].*"),
                    "Password should contain lowercase letters");
            assertTrue(password.matches(".*[0-9].*"),
                    "Password should contain numbers");
            assertTrue(password.matches(".*[!@#$%^&*()_+\\-=\\[\\]{}|;:,.<>?].*"),
                    "Password should contain special characters");

            assertTrue(passwords.add(password),
                    "Generated passwords should be unique");
        }
    }

    /**
     * Verifies that password generation fails with invalid lengths.
     */
    @Test
    void generatePassword_shouldThrowExceptionForInvalidLength() {
        logger.info("Testing password generation with invalid length");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> cryptoService.generatePassword(1) // Using very small length that should be invalid
        );

        assertTrue(exception.getMessage().contains("Password length must be at least"),
                "Exception message should mention minimum length");
    }

    /**
     * Tests the randomness quality of generated passwords by checking
     * character distribution in a large sample.
     */
    @Test
    void generatePassword_shouldHaveGoodDistribution() {
        logger.info("Testing password character distribution");

        int length = 32;
        int[] charCounts = new int[128];  // ASCII character counts

        // Generate a large sample of passwords
        for (int i = 0; i < SAMPLE_SIZE; i++) {
            String password = cryptoService.generatePassword(length);
            for (char c : password.toCharArray()) {
                charCounts[c]++;
            }
        }

        // Check that all required character sets are well-represented
        boolean hasUppercase = false;
        boolean hasLowercase = false;
        boolean hasNumbers = false;
        boolean hasSpecial = false;

        for (int i = 0; i < charCounts.length; i++) {
            if (charCounts[i] > 0) {
                char c = (char) i;
                if (Character.isUpperCase(c)) hasUppercase = true;
                if (Character.isLowerCase(c)) hasLowercase = true;
                if (Character.isDigit(c)) hasNumbers = true;
                if ("!@#$%^&*()_+-=[]{}|;:,.<>?".indexOf(c) >= 0) hasSpecial = true;
            }
        }

        assertTrue(hasUppercase, "Should use uppercase characters");
        assertTrue(hasLowercase, "Should use lowercase characters");
        assertTrue(hasNumbers, "Should use numbers");
        assertTrue(hasSpecial, "Should use special characters");
    }
}