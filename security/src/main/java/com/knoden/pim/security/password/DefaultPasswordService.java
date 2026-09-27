package com.knoden.pim.security.password;

import com.knoden.pim.security.crypto.CryptoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class DefaultPasswordService implements PasswordService {

    private static final Logger log = LoggerFactory.getLogger(DefaultPasswordService.class);

    private static final String UPPERCASE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String LOWERCASE_CHARS = "abcdefghijklmnopqrstuvwxyz";
    private static final String NUMBER_CHARS = "0123456789";
    private static final String SPECIAL_CHARS = "!@#$%^&*()_+-=[]{}|;:,.<>?";

    private final CryptoService cryptoService;

    public DefaultPasswordService(CryptoService cryptoService) {
        this.cryptoService = cryptoService;
        log.debug("Initialized DefaultPasswordService");
    }

    @Override
    public boolean verifyPassword(@NonNull String rawPassword, @NonNull String encodedPassword) {
        if (rawPassword.isEmpty() || encodedPassword.isEmpty()) {
            throw new IllegalArgumentException("Passwords cannot be empty");
        }
        if (rawPassword.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password exceeds maximum length");
        }
        return cryptoService.matchesPassword(rawPassword, encodedPassword);
    }

    @Override
    @NonNull
    public String generatePassword(int length) {
        if (length < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                    String.format("Password length must be at least %d characters", MIN_PASSWORD_LENGTH)
            );
        }

        // Use CryptoService's secure random password generation with our requirements
        return cryptoService.generatePassword(length);
    }
}