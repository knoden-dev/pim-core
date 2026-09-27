package com.knoden.pim.security.password;

import org.jspecify.annotations.NonNull;
import jakarta.validation.constraints.Size;

/**
 * Service for password operations including generation and validation.
 * Uses CryptoService for underlying cryptographic operations.
 */
public interface PasswordService {

    /**
     * Minimum length for generated passwords
     */
    int MIN_PASSWORD_LENGTH = 12;

    /**
     * Maximum length for passwords
     */
    int MAX_PASSWORD_LENGTH = 128;

    /**
     * Verifies if a raw password matches the encoded password.
     *
     * @param rawPassword the raw password to check
     * @param encodedPassword the encoded password to check against
     * @return true if the passwords match, false otherwise
     * @throws IllegalArgumentException if either password is null or empty
     */
    boolean verifyPassword(
            @NonNull String rawPassword,
            @NonNull String encodedPassword
    );

    /**
     * Generates a secure random password meeting the following requirements:
     * - At least one uppercase letter
     * - At least one lowercase letter
     * - At least one number
     * - At least one special character
     * - Minimum length as specified
     *
     * @param length desired password length (must be >= MIN_PASSWORD_LENGTH)
     * @return the generated password
     * @throws IllegalArgumentException if length is less than MIN_PASSWORD_LENGTH
     */
    @NonNull
    String generatePassword(@Size(min = MIN_PASSWORD_LENGTH) int length);
}