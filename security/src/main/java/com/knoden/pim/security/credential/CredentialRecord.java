package com.knoden.pim.security.credential;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * JPA Entity backing CredentialService. Previously an in-memory HashMap (BaseCredentialService's
 * old `cache` field) - every credential created via e.g. shell's `store-openai-key` command was
 * lost on restart. This is a plain, security-module-owned entity rather than routing through
 * storage's generic StorageService/DatabaseStorage capability: credential lookups need real
 * queries (find by username), not opaque blob storage, and security stays self-contained with no
 * new inter-module dependency (matching this module's own git history of deliberately removing
 * cross-module coupling - see BaseCredentialService's Javadoc).
 */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "credential_record")
public class CredentialRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false)
    private String passwordHash;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime lastPasswordChange;
    private int failedAttempts;
    private LocalDateTime lastFailedAttempt;

    @Version
    private Long version;
}
