package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * Clean intent-based messaging contract for AI-related operations.
 * Purged of domain-level string manipulation properties to maintain strict data purity.
 * The conversationId acts as the correlation token across all service layers.
 */
public interface AiMessage extends EventMessage {

    // UI -> AI: "Process this user prompt"
    record Submit(UUID conversationId, String input, String context) implements AiMessage, ClientRequest {
        public Submit(UUID conversationId, String input) {
            this(conversationId, input, null);
        }
    }

    // UI -> AI: "Clear the volatile session buffer"
    record Clear(UUID conversationId) implements AiMessage, ClientRequest {}

    // UI -> AI: "Evict session without persistence"
    record Close(UUID conversationId) implements AiMessage, ClientRequest {}
    // UI -> AI: "Transition session memory to long-term storage"
    record Save(UUID conversationId) implements AiMessage, ClientRequest {}

    // UI -> AI: "Generate summary text from volatile memory"
    record Summarize(UUID conversationId) implements AiMessage {}

    // Storage Layer -> Event Bus: "Here is the reconstructed raw history block; re-hydrate your memory"
    record ExtractResponse(UUID conversationId, String matchingHistoryText) implements AiMessage {}

    /**
     * AI -> editions, a broadcast after the reply: PIM looked this general-chat question about the
     * world up and found nothing that answers it. {@code question} stands on its own (a follow-up
     * names its subject) and is never about the user, so an edition may offer to ask it elsewhere -
     * only with the user's approval, showing them exactly what would be sent.
     */
    record Unanswered(UUID conversationId, String question) implements AiMessage {}
}