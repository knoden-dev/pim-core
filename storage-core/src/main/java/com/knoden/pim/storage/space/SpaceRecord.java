package com.knoden.pim.storage.space;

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
 * One shared space. Like the other space tables, deliberately NOT tenant-scoped (no
 * {@code @TenantId}): membership is what spans profiles, so every read goes through
 * {@link DefaultSpaceDirectory}, which filters by profile explicitly. The space's own data lives in
 * the ordinary tenant-scoped tables under its tenant id - see {@link SpaceTenantScope}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "space")
public class SpaceRecord {

    @Id
    private UUID id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "created_by", nullable = false)
    private String createdBy;

    /** When it was closed (read-only from then on); null while open. */
    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    /** Set when a manager confirmed deleting it: from then nobody enters it except to purge it. */
    @Column(name = "deleting_since")
    private LocalDateTime deletingSince;

    SpaceRecord(UUID id, String name, String createdBy) {
        this.id = id;
        this.name = name;
        this.createdBy = createdBy;
        this.createdAt = LocalDateTime.now();
    }
}
