package com.knoden.pim.storage.household;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** A removal the removed person hasn't been told about yet - deleted once they have, or when they
 * rejoin that household. Not tenant-scoped, see {@link HouseholdRecord}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "household_removal_notice")
public class HouseholdRemovalNoticeRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "household_id", nullable = false)
    private UUID householdId;

    @Column(name = "household_name", nullable = false, length = 60)
    private String householdName;

    @Column(name = "removed_profile_id", nullable = false)
    private String removedProfileId;

    @Column(name = "removed_by_profile_id", nullable = false)
    private String removedByProfileId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    HouseholdRemovalNoticeRecord(UUID householdId, String householdName, String removedProfileId, String removedByProfileId) {
        this.householdId = householdId;
        this.householdName = householdName;
        this.removedProfileId = removedProfileId;
        this.removedByProfileId = removedByProfileId;
        this.createdAt = LocalDateTime.now();
    }
}
