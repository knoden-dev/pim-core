package com.knoden.pim.ai.conversation;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Context information for a conversation session.
 *
 * <p>Tracks conversation metadata, state, and configuration. Used by
 * {@link ConversationStore} and memory advisors to maintain conversation
 * history and context across multiple interactions.
 *
 * <p><b>Key Features:</b>
 * <ul>
 *   <li>Unique conversation ID for tracking</li>
 *   <li>User and session identification</li>
 *   <li>Timestamps for creation and last activity</li>
 *   <li>Flexible metadata storage</li>
 *   <li>Conversation state management</li>
 * </ul>
 *
 * <p><b>Usage:</b>
 * <pre>{@code
 * ConversationContext context = ConversationContext.builder()
 *     .conversationId(UUID.randomUUID())
 *     .userId("user123")
 *     .state(ConversationState.ACTIVE)
 *     .build();
 * }</pre>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationContext {

    /**
     * Unique identifier for this conversation.
     */
    private UUID conversationId;

    /**
     * User identifier associated with this conversation.
     */
    private String userId;

    /**
     * Session identifier for grouping related conversations.
     */
    private String sessionId;

    /**
     * Current state of the conversation.
     */
    @Builder.Default
    private ConversationState state = ConversationState.ACTIVE;

    /**
     * When this conversation was created.
     */
    @Builder.Default
    private Instant createdAt = Instant.now();

    /**
     * When this conversation was last updated.
     */
    @Builder.Default
    private Instant lastActivityAt = Instant.now();

    /**
     * Optional title or subject for the conversation.
     */
    private String title;

    /**
     * Additional metadata as key-value pairs.
     * Examples: domain, source, tags, custom properties.
     */
    @Builder.Default
    private Map<String, Object> metadata = new HashMap<>();

    /**
     * Maximum number of messages to retain in memory.
     * Null means use system default.
     */
    private Integer maxMessages;

    /**
     * Whether this conversation is archived.
     */
    @Builder.Default
    private boolean archived = false;

    /**
     * Updates the last activity timestamp to now.
     */
    public void touch() {
        this.lastActivityAt = Instant.now();
    }

    /**
     * Adds or updates a metadata entry.
     */
    public void addMetadata(String key, Object value) {
        this.metadata.put(key, value);
    }

    /**
     * Gets a metadata value by key.
     */
    @SuppressWarnings("unchecked")
    public <T> T getMetadata(String key) {
        return (T) this.metadata.get(key);
    }

    /**
     * Conversation state enum.
     */
    public enum ConversationState {
        /** Conversation is active and accepting new messages */
        ACTIVE,
        /** Conversation is paused */
        PAUSED,
        /** Conversation has ended */
        ENDED,
        /** Conversation encountered an error */
        ERROR
    }
}
