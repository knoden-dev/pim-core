package com.knoden.pim.storage.household;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** One profile's membership of one household - not tenant-scoped, see {@link HouseholdRecord}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "household_member",
        uniqueConstraints = @UniqueConstraint(columnNames = {"household_id", "profile_id"}))
public class HouseholdMemberRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "household_id", nullable = false)
    private UUID householdId;

    @Column(name = "profile_id", nullable = false)
    private String profileId;

    @Column(name = "joined_at", nullable = false)
    private LocalDateTime joinedAt;

    HouseholdMemberRecord(UUID householdId, String profileId) {
        this.householdId = householdId;
        this.profileId = profileId;
        this.joinedAt = LocalDateTime.now();
    }
}
