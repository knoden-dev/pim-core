package com.knoden.pim.storage.household;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One household. Like the other two household tables, deliberately NOT tenant-scoped (no
 * {@code @TenantId}): membership is the one thing that spans profiles, so every read goes through
 * {@link DefaultHouseholdDirectory}, which filters by profile explicitly. The household's own shared
 * data lives in the ordinary tenant-scoped tables under its tenant id - see {@link HouseholdTenantScope}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "household")
public class HouseholdRecord {

    @Id
    private UUID id;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Who started it (profile id) - its organizer while they're a member. Null for households
     * started before this was recorded (2026-09-25); their longest-standing member organizes. */
    @Column(name = "created_by")
    private String createdBy;

    HouseholdRecord(UUID id, String name, String createdBy) {
        this.id = id;
        this.name = name;
        this.createdBy = createdBy;
        this.createdAt = LocalDateTime.now();
    }
}
