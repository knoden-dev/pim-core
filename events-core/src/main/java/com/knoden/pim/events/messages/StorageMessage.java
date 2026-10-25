package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * Global contract for Storage-related activities.
 * Any message implementing this will be archived in the Database by the Storage Module.
 */
public interface StorageMessage extends EventMessage {
    String getContext(); // e.g., "journal", "diary", "ai_chat"

    // Targeted command: persist a completed AI conversation to the relational DB
    record AiConversationSaveCommand(UUID conversationId, String context, String messagesJson) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /** {@link AiConversationSaveCommand}'s follow-up: the conversation is written and committed. */
    record AiConversationSaved(UUID conversationId, String context) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /**
     * {@link AiConversationSaveCommand}'s follow-up: nothing was written.
     *
     * @param reason what to tell the user, from the save observer that failed it; null when nothing
     *               more specific is known
     */
    record AiConversationSaveFailed(UUID conversationId, String context, String reason) implements StorageMessage {
        @Override public String getContext() { return context; }
    }
}