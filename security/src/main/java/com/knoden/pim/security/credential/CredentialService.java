package com.knoden.pim.security.credential;

import com.knoden.pim.events.data.CredentialEventData;
import org.jspecify.annotations.NonNull;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * Service for managing user credentials.
 * Handles authentication, password management, and security tracking.
 */
public interface CredentialService {

    /**
     * Creates a new credential with the given username and password.
     *
     * @param username the username for the new credential
     * @param rawPassword the raw password to be encoded
     * @return the created credential
     * @throws IllegalStateException if username already exists
     * @throws IllegalArgumentException if username is null or empty, or if password is null
     */
    @NonNull
    CredentialEventData createCredential(@NonNull String username, @NonNull String rawPassword);

    /**
     * Retrieves a credential by its ID.
     *
     * @param id the credential ID
     * @return the credential
     * @throws UsernameNotFoundException if credential is not found
     * @throws IllegalArgumentException if id is null
     */
    @NonNull
    CredentialEventData getCredentialById(@NonNull Long id);

    /**
     * Retrieves a credential by username.
     *
     * @param username the username
     * @return the credential
     * @throws UsernameNotFoundException if credential is not found
     * @throws IllegalArgumentException if username is null
     */
    @NonNull
    CredentialEventData getCredentialByUsername(@NonNull String username);

    /**
     * Updates a credential's password after verifying the current password.
     *
     * @param id the credential ID
     * @param currentPassword the current password for verification
     * @param newPassword the new password
     * @throws UsernameNotFoundException if credential is not found
     * @throws BadCredentialsException if current password is invalid
     * @throws IllegalArgumentException if any parameter is null
     */
    void updatePassword(@NonNull Long id, @NonNull String currentPassword, @NonNull String newPassword);

    /**
     * Sets a new password without the current one - an administrator's reset. Also clears any
     * failed-attempt lockout and restarts the expiry clock.
     */
    void resetPassword(@NonNull String username, @NonNull String newPassword);

    /**
     * Verifies a credential's username and password.
     * On failed verification, records the attempt.
     *
     * @param username the username
     * @param password the password to verify
     * @return true if credentials are valid
     * @throws IllegalArgumentException if username or password is null
     */
    boolean verifyCredential(@NonNull String username, @NonNull String password);

    /**
     * Deletes a credential by ID.
     *
     * @param id the credential ID
     * @throws UsernameNotFoundException if credential is not found
     * @throws IllegalArgumentException if id is null
     */
    void deleteCredential(@NonNull Long id);

    /**
     * Resets the failed login attempts counter for a credential.
     *
     * @param username the username of the credential
     * @throws UsernameNotFoundException if credential is not found
     * @throws IllegalArgumentException if username is null
     */
    void resetFailedAttempts(@NonNull String username);
}