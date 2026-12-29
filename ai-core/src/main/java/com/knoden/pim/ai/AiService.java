package com.knoden.pim.ai;

import java.util.Optional;
import java.util.UUID;

/**
 * Core functional behavioral contract for the AI Module.
 * Dedicated strictly to LLM execution, context handling, and memory manipulation.
 * Completely decoupled from Spring's application event infrastructure.
 */
public interface AiService {

    /**
     * Executes a user query against the structured conversation session.
     */
    String processQuery(UUID conversationId, String input);

    default String processQuery(UUID conversationId, String input, String context) {
        return processQuery(conversationId, input);
    }

    /**
     * Clears the volatile, short-term session buffer.
     */
    void clearSession(UUID conversationId);

    /**
     * Evicts the session memory completely without side effects.
     */
    void closeSession(UUID conversationId);

    /** Whether the conversation has a completed turn to remember. */
    boolean hasSomethingToRemember(UUID conversationId);

    /**
     * Distills volatile conversational memory and writes it back to long-term storage.
     *
     * @return false when the conversation has nothing to save yet (no completed turn)
     */
    boolean persistMemoryProfile(UUID conversationId);

    /** Whether a saved conversation is recalled in later ones: only where long-term memory is running. */
    default boolean learnsFromSaved() {
        return false;
    }

    /**
     * Compiles a summarized narrative text block from volatile memory segments.
     */
    String generateSummary(UUID conversationId);

    /**
     * Re-hydrates a session's vector/chat memory using historical archive blocks.
     */
    void rehydrateSessionHistory(UUID conversationId, String historyText);

    /**
     * Extracts the full conversation history as formatted text for external persistence (e.g., Journal).
     * Uses the ChatMemoryAdvisor to access conversation context and format it appropriately.
     *
     * @param conversationId the conversation session identifier
     * @return formatted conversation history text
     */
    String extractConversationHistory(UUID conversationId);

    /**
     * Embeds and indexes a plain journal entry in the vector store for future semantic retrieval.
     *
     * @param content the raw text of the entry
     */
    void indexJournalEntry(String content);

    /** See {@link com.knoden.pim.ai.orchestration.AiOrchestrationService#takeUnanswered}. */
    default Optional<String> takeUnanswered(UUID conversationId) {
        return Optional.empty();
    }

    default String getDomain() {
        return "ai";
    }
}