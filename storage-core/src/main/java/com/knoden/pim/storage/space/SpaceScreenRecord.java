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

/**
 * One profile kept off one space - not tenant-scoped, see {@link SpaceRecord}. Kept when that
 * person's account is erased: if an account with the same id ever appears again, it stays screened.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "space_screen", uniqueConstraints = @UniqueConstraint(columnNames = {"space_id", "profile_id"}))
public class SpaceScreenRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "space_id", nullable = false)
    private UUID spaceId;

    @Column(name = "profile_id", nullable = false)
    private String profileId;

    @Column(length = 500)
    private String reason;

    @Column(name = "set_by", nullable = false)
    private String setBy;

    @Column(name = "set_at", nullable = false)
    private LocalDateTime setAt;

    SpaceScreenRecord(UUID spaceId, String profileId, String reason, String setBy) {
        this.spaceId = spaceId;
        this.profileId = profileId;
        this.reason = reason;
        this.setBy = setBy;
        this.setAt = LocalDateTime.now();
    }
}
