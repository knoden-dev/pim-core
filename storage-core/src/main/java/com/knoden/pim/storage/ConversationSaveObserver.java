package com.knoden.pim.storage;

import java.util.UUID;

/**
 * Told about each conversation the storage module writes, inside the transaction that writes it, so
 * a product can record the save alongside it (an audit entry): if an observer throws, nothing is
 * written. It gets the save's identity only, never the conversation's content.
 */
public interface ConversationSaveObserver {

    /**
     * @param recordId       the stored record
     * @param conversationId the conversation it holds
     * @param context        what kind of conversation, e.g. "ai_chat"
     */
    void saved(UUID recordId, UUID conversationId, String context);
}
