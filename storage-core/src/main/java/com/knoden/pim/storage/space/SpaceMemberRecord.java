package com.knoden.pim.storage.space;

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

/** One profile on one space - not tenant-scoped, see {@link SpaceRecord}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "space_member", uniqueConstraints = @UniqueConstraint(columnNames = {"space_id", "profile_id"}))
public class SpaceMemberRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "space_id", nullable = false)
    private UUID spaceId;

    @Column(name = "profile_id", nullable = false)
    private String profileId;

    @Column(nullable = false)
    private boolean manager;

    @Column(name = "added_by", nullable = false)
    private String addedBy;

    @Column(name = "added_at", nullable = false)
    private LocalDateTime addedAt;

    SpaceMemberRecord(UUID spaceId, String profileId, boolean manager, String addedBy) {
        this.spaceId = spaceId;
        this.profileId = profileId;
        this.manager = manager;
        this.addedBy = addedBy;
        this.addedAt = LocalDateTime.now();
    }
}
