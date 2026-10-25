package com.knoden.pim.events;

import java.util.UUID;

/**
 * Told about each conversation the storage module writes, inside the transaction that writes it, so
 * what belongs with the save commits or rolls back with it: the conversation's recall memory, an
 * audit entry. If an observer throws, nothing is written. It gets the save's identity only, never the
 * conversation's content.
 *
 * <p>Observers run in {@code @Order}: slow work (an embedding) first, an audit entry last, since an
 * audit entry holds the audit chain's lock until the transaction ends.
 */
public interface ConversationSaveObserver {

    /**
     * @param recordId       the stored record
     * @param conversationId the conversation it holds
     * @param context        what kind of conversation, e.g. "ai_chat"
     */
    void saved(UUID recordId, UUID conversationId, String context);
}
