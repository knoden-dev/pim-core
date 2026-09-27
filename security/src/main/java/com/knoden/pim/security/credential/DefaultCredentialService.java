package com.knoden.pim.security.credential;

import com.knoden.pim.security.password.PasswordService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.jspecify.annotations.NonNull;
import org.springframework.util.Assert;

/**
 * Default implementation of CredentialService with Spring Security integration.
 */
@Slf4j
@Service
public class DefaultCredentialService extends BaseCredentialService {

    private final PasswordEncoder passwordEncoder;

    public DefaultCredentialService(
            @NonNull PasswordService passwordService,
            @NonNull CredentialRepository credentialRepository,
            @NonNull PasswordEncoder passwordEncoder) {
        super(passwordService, credentialRepository);
        Assert.notNull(passwordEncoder, "PasswordEncoder must not be null");
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @NonNull
    protected String generateEncodedPassword(@NonNull String rawPassword) {
        Assert.hasText(rawPassword, "Password must not be empty");
        try {
            return passwordEncoder.encode(rawPassword);
        } catch (Exception e) {
            log.error("Failed to encode password", e);
            throw new RuntimeException("Password encoding failed", e);
        }
    }

    @Override
    protected boolean needsRehash(@NonNull String encodedPassword) {
        return passwordEncoder.upgradeEncoding(encodedPassword);
    }

    @Override
    public void deleteCredential(@NonNull Long id) {
        getCredentialById(id);
        credentialRepository.deleteById(id);
        log.info("Credential deleted: {}", id);
    }
}
