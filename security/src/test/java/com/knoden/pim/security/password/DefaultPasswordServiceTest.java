package com.knoden.pim.security.password;

import com.knoden.pim.security.crypto.CryptoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link DefaultPasswordService}.
 */
class DefaultPasswordServiceTest {

    @Mock
    private CryptoService cryptoService;

    @InjectMocks
    private DefaultPasswordService passwordService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    /**
     * Test for verifying passwords using the CryptoService.
     */
    @Test
    void testVerifyPassword_Success() {
        String rawPassword = "password123";
        String encodedPassword = "encodedPassword123";

        when(cryptoService.matchesPassword(rawPassword, encodedPassword)).thenReturn(true);

        boolean result = passwordService.verifyPassword(rawPassword, encodedPassword);

        assertTrue(result, "Passwords should match");
        verify(cryptoService).matchesPassword(rawPassword, encodedPassword);
    }

    /**
     * Test for verifying password failure.
     */
    @Test
    void testVerifyPassword_Failure() {
        String rawPassword = "password123";
        String encodedPassword = "wrongEncodedPassword";

        when(cryptoService.matchesPassword(rawPassword, encodedPassword)).thenReturn(false);

        boolean result = passwordService.verifyPassword(rawPassword, encodedPassword);

        assertFalse(result, "Passwords should not match");
        verify(cryptoService).matchesPassword(rawPassword, encodedPassword);
    }

    /**
     * Test for password verification when input is empty.
     */
    @Test
    void testVerifyPassword_EmptyInput() {
        Exception exception = assertThrows(IllegalArgumentException.class, () ->
                passwordService.verifyPassword("", "encodedPassword")
        );

        assertEquals("Passwords cannot be empty", exception.getMessage());
    }

    /**
     * Test for password generation with valid input.
     */
    @Test
    void testGeneratePassword_ValidLength() {
        int length = 12;
        String generatedPassword = "securePass123!";

        when(cryptoService.generatePassword(length)).thenReturn(generatedPassword);

        String result = passwordService.generatePassword(length);

        assertEquals(generatedPassword, result, "Generated password should match the expected value");
        verify(cryptoService).generatePassword(length);
    }

    /**
     * Test for password generation with invalid length.
     */
    @Test
    void testGeneratePassword_InvalidLength() {
        int invalidLength = 5; // Replace with the actual MIN_PASSWORD_LENGTH if not 8
        String expectedMessage = String.format(
                "Password length must be at least %d characters",
                DefaultPasswordService.MIN_PASSWORD_LENGTH // Replace with the actual constant if required
        );

        Exception exception = assertThrows(IllegalArgumentException.class, () ->
                passwordService.generatePassword(invalidLength)
        );

        assertEquals(expectedMessage, exception.getMessage(), "Exception message should match the expected format");
    }

    /**
     * Test for password verification when length exceeds maximum.
     */
    @Test
    void testVerifyPassword_ExceedsMaxLength() {
        String longPassword = "a".repeat(DefaultPasswordService.MAX_PASSWORD_LENGTH + 1); // Replace with the actual constant
        String encodedPassword = "encodedPassword";

        String expectedMessage = "Password exceeds maximum length";

        Exception exception = assertThrows(IllegalArgumentException.class, () ->
                passwordService.verifyPassword(longPassword, encodedPassword)
        );

        assertEquals(expectedMessage, exception.getMessage(), "Exception message should match the expected format");
    }

}
