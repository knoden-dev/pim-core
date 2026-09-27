package com.knoden.pim.security.crypto;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for {@link DefaultCryptoService} using Spring Test framework.
 * Tests encryption/decryption and password handling with proper Spring context.
 */
@SpringBootTest(classes = {DefaultCryptoService.class, DefaultCryptoServiceTest.Encoder.class})
@ActiveProfiles("test")
public class DefaultCryptoServiceTest {

    /** The same encoder the application configures, in its FIPS-approved PBKDF2 setting. */
    @org.springframework.boot.test.context.TestConfiguration
    static class Encoder {
        @org.springframework.context.annotation.Bean
        org.springframework.security.crypto.password.PasswordEncoder passwordEncoder() {
            return new com.knoden.pim.security.SecurityConfiguration().passwordEncoder("pbkdf2");
        }
    }


    @Autowired
    private DefaultCryptoService cryptoService;

    @Test
    @DisplayName("Should encrypt and decrypt text successfully")
    void encryptAndDecrypt_shouldWorkWithValidInput() {
        // Given
        String plainText = "test message";
        String key = "test-key-123";

        // When
        String encrypted = cryptoService.encryptText(plainText, key);
        String decrypted = cryptoService.decryptText(encrypted, key);

        // Then
        assertNotNull(encrypted, "Encrypted text should not be null");
        assertNotEquals(plainText, encrypted, "Encrypted text should differ from plain text");
        assertEquals(plainText, decrypted, "Decrypted text should match original");
    }

    @Test
    @DisplayName("Should throw exception when encrypting with null input")
    void encryptText_shouldThrowExceptionForNullInputs() {
        // When/Then for null plainText
        IllegalStateException stateException = assertThrows(
                IllegalStateException.class,
                () -> cryptoService.encryptText(null, "key"),
                "Should throw IllegalStateException wrapping IllegalArgumentException for null plainText"
        );

        assertTrue(stateException.getCause() instanceof IllegalArgumentException,
                "Cause should be IllegalArgumentException");
        assertEquals("Neither plainText nor key can be null.",
                stateException.getCause().getMessage());

        // When/Then for null key
        stateException = assertThrows(
                IllegalStateException.class,
                () -> cryptoService.encryptText("text", null),
                "Should throw IllegalStateException wrapping IllegalArgumentException for null key"
        );

        assertTrue(stateException.getCause() instanceof IllegalArgumentException,
                "Cause should be IllegalArgumentException");
        assertEquals("Neither plainText nor key can be null.",
                stateException.getCause().getMessage());
    }

    @Test
    @DisplayName("Should throw exception when decrypting with null input")
    void decryptText_shouldThrowExceptionForNullInputs() {
        // When/Then for null encryptedText
        IllegalStateException stateException = assertThrows(
                IllegalStateException.class,
                () -> cryptoService.decryptText(null, "key"),
                "Should throw IllegalStateException wrapping IllegalArgumentException for null encryptedText"
        );

        assertTrue(stateException.getCause() instanceof IllegalArgumentException,
                "Cause should be IllegalArgumentException");
        assertEquals("Neither encryptedText nor key can be null.",
                stateException.getCause().getMessage());

        // When/Then for null key
        stateException = assertThrows(
                IllegalStateException.class,
                () -> cryptoService.decryptText("text", null),
                "Should throw IllegalStateException wrapping IllegalArgumentException for null key"
        );

        assertTrue(stateException.getCause() instanceof IllegalArgumentException,
                "Cause should be IllegalArgumentException");
        assertEquals("Neither encryptedText nor key can be null.",
                stateException.getCause().getMessage());
    }

    @Test
    @DisplayName("Should fail to decrypt with incorrect key")
    void decryptText_shouldFailWithIncorrectKey() {
        // Given
        String plainText = "test message";
        String correctKey = "correct-key-123";
        String wrongKey = "wrong-key-456";

        // When
        String encrypted = cryptoService.encryptText(plainText, correctKey);

        // Then
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> cryptoService.decryptText(encrypted, wrongKey),
                "Should throw IllegalStateException when decrypting with wrong key"
        );

        assertEquals("Failed to decrypt text", exception.getMessage());
    }

    @Test
    @DisplayName("Should encode and verify password successfully")
    void passwordEncodingAndVerification_shouldWork() {
        // Given
        String rawPassword = "testPassword123";

        // When
        String encoded = cryptoService.encodePassword(rawPassword);

        // Then
        assertNotNull(encoded, "Encoded password should not be null");
        assertNotEquals(rawPassword, encoded, "Encoded password should differ from raw password");
        assertTrue(cryptoService.matchesPassword(rawPassword, encoded),
                "Password verification should succeed with correct password");
        assertFalse(cryptoService.matchesPassword("wrongPassword", encoded),
                "Password verification should fail with wrong password");
    }

    @Test
    @DisplayName("Should throw exception for null password inputs")
    void password_shouldThrowExceptionForNullInputs() {
        // When/Then
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> cryptoService.encodePassword(null),
                "Should throw IllegalArgumentException for null raw password in encoding"
        );

        assertEquals("The raw password cannot be null.", exception.getMessage());

        exception = assertThrows(
                IllegalArgumentException.class,
                () -> cryptoService.matchesPassword(null, "encoded"),
                "Should throw IllegalArgumentException for null raw password in matching"
        );

        assertEquals("Neither the raw password nor the encoded password can be null.",
                exception.getMessage());

        exception = assertThrows(
                IllegalArgumentException.class,
                () -> cryptoService.matchesPassword("raw", null),
                "Should throw IllegalArgumentException for null encoded password in matching"
        );

        assertEquals("Neither the raw password nor the encoded password can be null.",
                exception.getMessage());
    }

    // ── deriveKeyFromPassphrase (added for Diary's lock/encryption feature) ────────────────────

    @Test
    @DisplayName("Should derive the same key for the same passphrase and salt every time")
    void deriveKeyFromPassphrase_sameInputs_alwaysDerivesTheSameKey() {
        String salt = cryptoService.generateSalt();

        String first = cryptoService.deriveKeyFromPassphrase("correct horse battery staple", salt);
        String second = cryptoService.deriveKeyFromPassphrase("correct horse battery staple", salt);

        assertEquals(first, second);
    }

    @Test
    @DisplayName("Should derive different keys for different passphrases with the same salt")
    void deriveKeyFromPassphrase_differentPassphrases_deriveDifferentKeys() {
        String salt = cryptoService.generateSalt();

        String first = cryptoService.deriveKeyFromPassphrase("1234", salt);
        String second = cryptoService.deriveKeyFromPassphrase("5678", salt);

        assertNotEquals(first, second);
    }

    @Test
    @DisplayName("Should derive different keys for the same passphrase with different salts")
    void deriveKeyFromPassphrase_differentSalts_deriveDifferentKeys() {
        String first = cryptoService.deriveKeyFromPassphrase("1234", cryptoService.generateSalt());
        String second = cryptoService.deriveKeyFromPassphrase("1234", cryptoService.generateSalt());

        assertNotEquals(first, second);
    }

    @Test
    @DisplayName("A derived key should work as a real encryptText/decryptText key")
    void deriveKeyFromPassphrase_derivedKey_worksAsAnEncryptionKey() {
        String salt = cryptoService.generateSalt();
        String key = cryptoService.deriveKeyFromPassphrase("1234", salt);

        String encrypted = cryptoService.encryptText("Dear diary, today was a good day.", key);
        String decrypted = cryptoService.decryptText(encrypted, key);

        assertEquals("Dear diary, today was a good day.", decrypted);
    }

    @Test
    @DisplayName("Should throw exception for null/blank passphrase or salt")
    void deriveKeyFromPassphrase_shouldThrowExceptionForBlankInputs() {
        assertThrows(IllegalArgumentException.class, () -> cryptoService.deriveKeyFromPassphrase(null, "salt"));
        assertThrows(IllegalArgumentException.class, () -> cryptoService.deriveKeyFromPassphrase(" ", "salt"));
        assertThrows(IllegalArgumentException.class, () -> cryptoService.deriveKeyFromPassphrase("1234", null));
        assertThrows(IllegalArgumentException.class, () -> cryptoService.deriveKeyFromPassphrase("1234", " "));
    }
}