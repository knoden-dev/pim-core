package com.knoden.pim.events.data;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.jspecify.annotations.NonNull;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
public class CredentialEventData {

    private Long id;

    private String username;

    private String passwordHash;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private LocalDateTime lastPasswordChange;

    private int failedAttempts;

    private LocalDateTime lastFailedAttempt;

    private Long version;

    public CredentialEventData(String username, String passwordHash) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.lastPasswordChange = LocalDateTime.now();
        this.failedAttempts = 0;
    }

    public void updatePassword(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
        this.lastPasswordChange = LocalDateTime.now();
        this.failedAttempts = 0;
        this.lastFailedAttempt = null;
    }

    public void recordFailedAttempt() {
        this.failedAttempts++;
        this.lastFailedAttempt = LocalDateTime.now();
    }

    public void resetFailedAttempts() {
        this.failedAttempts = 0;
        this.lastFailedAttempt = null;
    }
}