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

/** An invitation nobody has answered yet - deleted on accept or decline, so it never lingers as
 * history. Not tenant-scoped, see {@link HouseholdRecord}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "household_invite",
        uniqueConstraints = @UniqueConstraint(columnNames = {"household_id", "invited_profile_id"}))
public class HouseholdInviteRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "household_id", nullable = false)
    private UUID householdId;

    @Column(name = "invited_profile_id", nullable = false)
    private String invitedProfileId;

    @Column(name = "invited_by_profile_id", nullable = false)
    private String invitedByProfileId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    HouseholdInviteRecord(UUID householdId, String invitedProfileId, String invitedByProfileId) {
        this.householdId = householdId;
        this.invitedProfileId = invitedProfileId;
        this.invitedByProfileId = invitedByProfileId;
        this.createdAt = LocalDateTime.now();
    }
}
