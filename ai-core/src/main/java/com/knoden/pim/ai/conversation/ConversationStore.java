package com.knoden.pim.ai.conversation;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.Message;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Corrected storage interface.
 * Extends ChatMemory and provides default implementations to bridge String IDs to UUIDs.
 */
public interface ConversationStore extends ChatMemory {

    // ── ChatMemory Implementation ────────────────────────────────────────────

    @Override
    default void add(String conversationId, List<Message> messages) {
        this.saveAll(UUID.fromString(conversationId), messages);
    }

    @Override
    default List<Message> get(String conversationId) {
        return this.get(UUID.fromString(conversationId));
    }

    default List<Message> get(String conversationId, int lastN) {
        return this.get(UUID.fromString(conversationId), lastN);
    }

    @Override
    default void clear(String conversationId) {
        this.clear(UUID.fromString(conversationId));
    }

    // ── Functional Methods (UUID-based) ──────────────────────────────────────

    /**
     * Saves a message to the conversation.
     */
    void save(UUID conversationId, Message message);

    /**
     * Saves multiple messages to the conversation.
     */
    void saveAll(UUID conversationId, List<Message> messages);

    /**
     * Retrieves all messages for a conversation.
     */
    List<Message> get(UUID conversationId);

    /**
     * Retrieves the last N messages for a conversation.
     */
    List<Message> get(UUID conversationId, int limit);

    /**
     * Retrieves the conversation context metadata.
     */
    Optional<ConversationContext> getContext(UUID conversationId);

    /**
     * Saves or updates the conversation context.
     */
    void saveContext(ConversationContext context);

    /**
     * Deletes all messages for a conversation.
     */
    void clear(UUID conversationId);

    /**
     * Checks if a conversation exists.
     */
    boolean exists(UUID conversationId);

    /**
     * Deletes a conversation and all its messages.
     */
    void delete(UUID conversationId);

    /**
     * Gets the total number of messages in a conversation.
     */
    int getMessageCount(UUID conversationId);

    /**
     * Lists all conversation IDs for a user.
     */
    List<UUID> listConversationsByUser(String userId);
}