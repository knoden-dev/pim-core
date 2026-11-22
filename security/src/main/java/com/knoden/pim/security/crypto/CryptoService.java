package com.knoden.pim.security.crypto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.NonNull;
import org.springframework.validation.annotation.Validated;

/**
 * Interface defining cryptographic operations for secure password handling,
 * random value generation, and data encryption/decryption.
 *
 * Implementation requirements:
 * - Password encoding must use a secure hashing algorithm (BCrypt, Argon2, or PBKDF2)
 * - Encryption must use AES-256 in GCM mode with a random IV (authenticated encryption - built-in
 *   tamper detection, no separate MAC needed, no padding-oracle surface)
 * - All operations must be thread-safe
 */
@Validated
public interface CryptoService {

    /**
     * Minimum length for generated passwords
     */
    int MIN_PASSWORD_LENGTH = 8;

    /**
     * Minimum length for encryption keys in bytes
     */
    int MIN_KEY_LENGTH = 32;

    /**
     * Encodes a plain text password using a secure hashing algorithm.
     *
     * @param rawPassword The plain text password to encode
     * @return The securely hashed password
     * @throws IllegalArgumentException if rawPassword is null, empty, or blank
     */
    @NonNull
    String encodePassword(@NotBlank @Size(min = 1) String rawPassword);

    /**
     * Validates if a plain text password matches the encoded password.
     *
     * @param rawPassword The plain text password to verify
     * @param encodedPassword The encoded password to verify against
     * @return true if the passwords match, false otherwise
     * @throws IllegalArgumentException if either password is null, empty, or blank
     */
    boolean matchesPassword(
            @NotBlank @Size(min = 1) String rawPassword,
            @NotBlank String encodedPassword
    );

    /**
     * Generates a cryptographically secure random salt.
     *
     * @return A Base64 encoded string representing a 16-byte salt
     */
    @NonNull
    String generateSalt();

    /**
     * Generates a cryptographically secure random key.
     *
     * @param length The length of the key in bytes (minimum 32 bytes for AES-256)
     * @return A Base64 encoded string representing the generated key
     * @throws IllegalArgumentException if length is less than MIN_KEY_LENGTH
     */
    @NonNull
    String generateKey(@Min(MIN_KEY_LENGTH) int length);

    /**
     * Generates a secure random password containing a mix of uppercase, lowercase,
     * numbers, and special characters.
     *
     * @param length The desired length of the password
     * @return A string containing the generated password
     * @throws IllegalArgumentException if length is less than MIN_PASSWORD_LENGTH
     */
    @NonNull
    String generatePassword(@Min(MIN_PASSWORD_LENGTH) int length);

    /**
     * Encrypts text using AES-256 in GCM mode with a random 12-byte IV/nonce.
     * The IV is prepended to the ciphertext (which includes the GCM authentication tag) and the
     * result is Base64 encoded.
     * <p>
     * <b>The key must already be a strong key.</b> The AES key is a single SHA-256 of {@code key}'s
     * text, with no stretching, so a human-chosen passphrase here falls to a fast offline guess.
     * Pass a random key, or a passphrase run through {@link #deriveKeyFromPassphrase} first (as
     * every caller does: Diary's lock, the key store's secrets from its random password). Changing
     * the derivation would make everything already encrypted unreadable.
     *
     * @param plainText The text to encrypt
     * @param key A strong key as text, at least 44 characters (e.g. Base64 of 32 random bytes, or
     *            {@link #deriveKeyFromPassphrase}'s result) - never a passphrase as typed
     * @return Base64 encoded string containing IV + ciphertext+tag
     * @throws IllegalArgumentException if plainText or key is null, empty, or invalid
     * @throws IllegalStateException if encryption fails
     */
    @NonNull
    String encryptText(
            @NotBlank String plainText,
            @NotBlank @Size(min = 44) String key  // 44 is minimum Base64 length for 32 bytes
    );

    /**
     * Decrypts text that was encrypted using {@link #encryptText}.
     * Expects input in the format: Base64(IV + ciphertext+tag).
     *
     * @param encryptedText The Base64 encoded IV + ciphertext+tag
     * @param key The Base64 encoded encryption key (must match encryption key)
     * @return The decrypted plain text
     * @throws IllegalArgumentException if encryptedText or key is null, empty, or invalid
     * @throws IllegalStateException if decryption fails, the GCM tag doesn't verify, or data is corrupted
     */
    @NonNull
    String decryptText(
            @NotBlank String encryptedText,
            @NotBlank @Size(min = 44) String key
    );

    /**
     * Derives a reproducible encryption key from a user-chosen passphrase and a salt, via
     * PBKDF2WithHmacSHA256 (OWASP-recommended 210,000 iterations). Unlike {@link #encodePassword}
     * (BCrypt, one-way, a fresh random salt embedded on every call - built for credential
     * verification, never reproducible), this always derives the exact same key for the same
     * passphrase+salt pair, making it suitable as the {@code key} argument to
     * {@link #encryptText}/{@link #decryptText} - the standard way to protect data at rest with a
     * short, human-chosen passphrase instead of a raw random key. This is an envelope/key-
     * derivation step feeding the same already-existing AES-256-GCM cipher, not a new encryption
     * primitive.
     *
     * @param passphrase the user-chosen passphrase (e.g. a lock PIN/passcode)
     * @param salt a Base64 salt, e.g. from {@link #generateSalt()} - callers must persist and
     *             reuse the SAME salt for a given passphrase, or every derivation silently
     *             produces a different key
     * @return a Base64 encoded 32-byte key, a valid {@code key} argument to {@link #encryptText}/
     *         {@link #decryptText} (satisfies their own minimum-length requirement)
     * @throws IllegalArgumentException if passphrase or salt is null, empty, or blank
     * @throws IllegalStateException if key derivation fails
     */
    @NonNull
    String deriveKeyFromPassphrase(
            @NotBlank String passphrase,
            @NotBlank String salt
    );
}