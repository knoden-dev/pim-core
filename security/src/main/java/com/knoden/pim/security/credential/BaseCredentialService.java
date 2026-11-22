package com.knoden.pim.security.credential;

import com.knoden.pim.events.data.CredentialEventData;
import com.knoden.pim.security.password.PasswordService;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

/**
 * Pure infrastructure service - no event bus dependency (see this module's own history: an
 * earlier EventService/@EventListener-based design was deliberately removed in favor of direct
 * Spring injection, matching CLAUDE.md's "Capability Interfaces" rule for cross-cutting
 * infrastructure). Any module needing credentials adds a normal Gradle dependency on :security
 * and injects CredentialService directly - see shell's CredentialCommands.
 */
@Slf4j
@Getter
public abstract class BaseCredentialService implements CredentialService {

    protected final PasswordService passwordService;
    protected final CredentialRepository credentialRepository;

    protected static final int MAX_FAILED_ATTEMPTS = 5;
    protected static final int PASSWORD_EXPIRATION_DAYS = 90;
    protected static final int LOCKOUT_DURATION_MINUTES = 30;

    @Getter(AccessLevel.NONE)
    private volatile String dummyHash;

    protected BaseCredentialService(@NonNull PasswordService passwordService,
                                    @NonNull CredentialRepository credentialRepository) {
        Assert.notNull(passwordService, "PasswordService must not be null");
        Assert.notNull(credentialRepository, "CredentialRepository must not be null");
        this.passwordService = passwordService;
        this.credentialRepository = credentialRepository;
    }

    @Override
    @Transactional
    public CredentialEventData createCredential(@NonNull String username, @NonNull String rawPassword) {
        Assert.hasText(username, "Username must not be empty");
        Assert.hasText(rawPassword, "Password must not be empty");

        // Normalize casing before storage: username is only ever unique per-case in the DB
        // constraint (@Column(unique = true) on CredentialRecord), while lookups everywhere else
        // use findByUsernameIgnoreCase - without this, "alice" and "Alice" could both be created
        // as distinct rows despite being treated as the same identity on login.
        String normalizedUsername = username.toLowerCase(Locale.ROOT);

        if (credentialRepository.findByUsernameIgnoreCase(normalizedUsername).isPresent()) {
            throw new IllegalStateException("Username already exists: " + username);
        }

        String encodedPassword = generateEncodedPassword(rawPassword);

        CredentialEventData credential = new CredentialEventData(normalizedUsername, encodedPassword);
        credential.setCreatedAt(LocalDateTime.now());
        credential.setUpdatedAt(LocalDateTime.now());
        try {
            credential = persist(credential);
        } catch (DataIntegrityViolationException e) {
            // Backstop for a concurrent create racing past the check above with the same
            // normalized username - the DB unique constraint is the actual source of truth.
            throw new IllegalStateException("Username already exists: " + username, e);
        }

        log.info("Created credential: {}", credential.getUsername());
        return credential;
    }

    @Override
    public CredentialEventData getCredentialById(@NonNull Long id) {
        return credentialRepository.findById(id)
                .map(BaseCredentialService::toDomain)
                .orElseThrow(() -> new IllegalArgumentException("Credential not found: " + id));
    }

    @Override
    public CredentialEventData getCredentialByUsername(@NonNull String username) {
        return credentialRepository.findByUsernameIgnoreCase(username)
                .map(BaseCredentialService::toDomain)
                .orElseThrow(() -> new IllegalArgumentException("Credential not found: " + username));
    }

    @Override
    @Transactional
    public void updatePassword(@NonNull Long id, @NonNull String currentPassword, @NonNull String newPassword) {
        CredentialEventData credential = getCredentialById(id);

        if (!passwordService.verifyPassword(currentPassword, credential.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid current password");
        }

        credential.updatePassword(generateEncodedPassword(newPassword));
        credential.setUpdatedAt(LocalDateTime.now());
        persist(credential);

        log.info("Password updated for: {}", credential.getUsername());
    }

    @Override
    @Transactional
    public void resetPassword(@NonNull String username, @NonNull String newPassword) {
        Assert.hasText(newPassword, "Password must not be empty");
        CredentialEventData credential = getCredentialByUsername(username);
        credential.updatePassword(generateEncodedPassword(newPassword));
        credential.resetFailedAttempts();
        credential.setUpdatedAt(LocalDateTime.now());
        persist(credential);
        log.info("Password reset for: {}", credential.getUsername());
    }

    @Override
    @Transactional
    public boolean verifyCredential(@NonNull String username, @NonNull String password) {
        Assert.hasText(username, "Username must not be empty");
        Assert.hasText(password, "Password must not be empty");

        log.debug("Verifying credentials for username: {}", username);

        // Every refusal costs one real password check, so the response time doesn't tell an
        // unknown name, a locked account or an expired password apart from a wrong password.
        try {
            Optional<CredentialEventData> found = credentialRepository.findByUsernameIgnoreCase(username)
                    .map(BaseCredentialService::toDomain);
            if (found.isEmpty()) {
                passwordService.verifyPassword(password, dummyHash());
                log.debug("No credential for: {}", username);
                return false;
            }
            CredentialEventData credential = found.get();
            boolean matches = passwordService.verifyPassword(password, credential.getPasswordHash());

            if (isAccountLocked(credential)) {
                log.warn("Account locked: {}", username);
                return false;
            }

            if (isPasswordExpired(credential)) {
                log.warn("Password expired for: {}", username);
                return false;
            }

            // Only what changes is written, each in one atomic statement (see CredentialRepository):
            // saving the whole record made two sign-ins at the same moment conflict.
            if (matches) {
                if (credential.getFailedAttempts() != 0 || credential.getLastFailedAttempt() != null) {
                    credentialRepository.clearFailedAttempts(credential.getId());
                }
                if (needsRehash(credential.getPasswordHash())) {
                    // Upgrade an older hash (e.g. BCrypt) to the configured algorithm, now that the
                    // plaintext is at hand. Leaves the password-expiry clock alone.
                    credentialRepository.upgradePasswordHash(credential.getId(), credential.getPasswordHash(),
                            generateEncodedPassword(password), LocalDateTime.now());
                }
                return true;
            } else {
                credentialRepository.recordFailedAttempt(credential.getId(), LocalDateTime.now());
                return false;
            }
        } catch (RuntimeException e) {
            // Fail closed, but say what happened: a database fault is not a wrong password.
            log.error("Credential check failed for {}: {}", username, e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * A hash of a random secret in the configured algorithm, made once, so checking a password
     * against it costs what checking a real one does. (Checking a password against itself, as
     * before, returned at once: the string is not a hash.)
     */
    protected String dummyHash() {
        String hash = dummyHash;
        if (hash == null) {
            synchronized (this) {
                hash = dummyHash;
                if (hash == null) {
                    byte[] secret = new byte[32];
                    new SecureRandom().nextBytes(secret);
                    hash = generateEncodedPassword(HexFormat.of().formatHex(secret));
                    dummyHash = hash;
                }
            }
        }
        return hash;
    }

    @Override
    @Transactional
    public void resetFailedAttempts(@NonNull String username) {
        CredentialEventData credential = getCredentialByUsername(username);
        credential.resetFailedAttempts();
        credential.setUpdatedAt(LocalDateTime.now());
        persist(credential);
        log.info("Failed attempts reset: {}", username);
    }

    protected boolean isAccountLocked(CredentialEventData credential) {
        return credential.getFailedAttempts() >= MAX_FAILED_ATTEMPTS &&
                credential.getLastFailedAttempt() != null &&
                LocalDateTime.now().isBefore(
                        credential.getLastFailedAttempt().plusMinutes(LOCKOUT_DURATION_MINUTES)
                );
    }

    protected boolean isPasswordExpired(CredentialEventData credential) {
        return credential.getLastPasswordChange()
                .plusDays(PASSWORD_EXPIRATION_DAYS)
                .isBefore(LocalDateTime.now());
    }

    protected abstract String generateEncodedPassword(String rawPassword);

    /** Whether a stored hash should be replaced by one in the configured algorithm. */
    protected abstract boolean needsRehash(String encodedPassword);

    private CredentialEventData persist(CredentialEventData credential) {
        CredentialRecord record = CredentialRecord.builder()
                .id(credential.getId())
                .username(credential.getUsername())
                .passwordHash(credential.getPasswordHash())
                .createdAt(credential.getCreatedAt())
                .updatedAt(credential.getUpdatedAt())
                .lastPasswordChange(credential.getLastPasswordChange())
                .failedAttempts(credential.getFailedAttempts())
                .lastFailedAttempt(credential.getLastFailedAttempt())
                .version(credential.getVersion())
                .build();
        return toDomain(credentialRepository.save(record));
    }

    private static CredentialEventData toDomain(CredentialRecord record) {
        CredentialEventData data = new CredentialEventData(record.getUsername(), record.getPasswordHash());
        data.setId(record.getId());
        data.setCreatedAt(record.getCreatedAt());
        data.setUpdatedAt(record.getUpdatedAt());
        data.setLastPasswordChange(record.getLastPasswordChange());
        data.setFailedAttempts(record.getFailedAttempts());
        data.setLastFailedAttempt(record.getLastFailedAttempt());
        data.setVersion(record.getVersion());
        return data;
    }
}
