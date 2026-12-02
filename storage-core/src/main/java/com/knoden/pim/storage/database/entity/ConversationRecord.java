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
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * JPA Entity representing a stored AI conversation.
 * Stores both structured message data (JSONB) and human-readable markdown format.
 *
 * <p>Features:
 * <ul>
 *   <li>Optimistic locking using version field</li>
 *   <li>Audit fields with instant precision timestamps</li>
 *   <li>JSON storage for structured messages</li>
 *   <li>Markdown storage for journal-style readability</li>
 *   <li>Metadata support for extensibility</li>
 * </ul>
 */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
@Table(name = "conversations", indexes = {
        @Index(name = "idx_conversation_id", columnList = "conversation_id"),
        @Index(name = "idx_created_at", columnList = "created_at")
})
public class ConversationRecord {

    @TenantId
    @Column(name = "profile_id")
    private String profileId;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    // The conversation's own id, chosen by the client and kept when moved: diary entries and plans
    // refer to it, and memory finds a saved conversation by it.
    @com.knoden.pim.storage.portable.NotAReference
    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    /**
     * Structured messages in JSON format for querying and analysis.
     * Format: [{"role":"USER","content":"...","timestamp":"..."},...]
     */
    // No @Lob: on Postgres it makes Hibernate store the text as a large object and keep only its
    // OID in this column - outside the tenant-tagged row, and orphaned when the row is deleted.
    @Column(name = "messages", nullable = false, columnDefinition = "TEXT")
    private String messages;

    /**
     * Human-readable markdown format for journal entries and export.
     * Generated at save time from structured messages.
     */
    @Column(name = "journal_markdown", columnDefinition = "TEXT")
    private String journalMarkdown;

    /**
     * Context type for categorization (e.g., "ai_chat", "diary", "journal").
     */
    @Column(name = "context", length = 50, nullable = false)
    private String context;

    /**
     * Additional metadata (model version, tags, etc.).
     */
    @Convert(converter = HashMapConverter.class)
    @Column(name = "metadata", columnDefinition = "TEXT")
    private Map<String, String> metadata;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    @Version
    @Column(name = "version")
    private Long version;
}
