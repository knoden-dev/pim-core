package com.knoden.pim.storage.database.entity;

import com.knoden.pim.storage.database.HashMapConverter;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.TenantId;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.Map;

/**
 * JPA Entity representing stored data in the H2 database.
 * Implements optimistic locking, auditing, and automatic size calculation.
 *
 * <p>Features:
 * <ul>
 *   <li>Optimistic locking using version field</li>
 *   <li>Audit fields with instant precision timestamps</li>
 *   <li>Binary storage using H2 BLOB type</li>
 *   <li>JSON storage for metadata using custom converter</li>
 *   <li>Automatic size tracking and validation</li>
 * </ul>
 *
 * <p>Keys belong to a profile: the id is (profile, key), so two profiles can use the same key, and
 * an update or delete (which Hibernate issues by id) never reaches another profile's row.
 */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
@Table(name = "storage_data")
@IdClass(StorageDataId.class)
public class StorageData {

    @Id
    @TenantId
    @Column(name = "profile_id")
    private String profileId;

    @Id
    @Column(name = "storage_key", length = 255, nullable = false)
    private String key;

    // Plain bytea, no @Lob: on Postgres @Lob routes the value through a large object (an OID in
    // place of the data, outside the tenant-tagged row, orphaned on delete). bytea works natively
    // under both Postgres and H2's MODE=PostgreSQL.
    @Column(name = "data", nullable = false, columnDefinition = "bytea")
    private byte[] data;

    @Convert(converter = HashMapConverter.class)
    @Column(name = "metadata", columnDefinition = "TEXT")
    private Map<String, String> metadata;

    @Column(name = "content_type", length = 100)
    private String contentType;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    @LastModifiedBy
    @Column(name = "last_modified_by", length = 50)
    private String lastModifiedBy;

    @Column(name = "size", nullable = false)
    private long size;

    @Version
    @Column(name = "version")
    private Long version;

    /**
     * Pre-persist/update hook to ensure size is set.
     * Automatically calculates and sets the size field based on data length.
     */
    @PrePersist
    @PreUpdate
    protected void onSave() {
        if (data != null) {
            this.size = data.length;
        } else {
            throw new IllegalStateException("Data cannot be null");
        }
    }

    /**
     * Gets last modified time of the entry.
     * Returns creation time if no updates have been made.
     *
     * @return instant representing last modification time
     */
    public Instant getLastModifiedTime() {
        return updatedAt != null ? updatedAt : createdAt;
    }
}