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
}