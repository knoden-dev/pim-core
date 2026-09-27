package com.knoden.pim.ai.conversation;

import java.util.UUID;

/**
 * The key for any per-conversation state held in memory. Conversation ids are chosen by clients,
 * so an id alone must never find state: it is always paired with the authenticated profile, and a
 * different profile using the same id reaches a different (empty) conversation.
 */
public record ScopedConversationId(String profileId, UUID conversationId) {
}
