package com.knoden.pim.ai.orchestration;


import java.util.Optional;
import java.util.UUID;

/**
 * Default implementation of AI conversation orchestration.
 * * <p>INTERNAL SERVICE - does not implement EventService.
 * This handles the heavy lifting of LLM interaction and memory management
 * using the locked-in conversationId correlation token.
 */
public interface AiOrchestrationService {
    String chat(UUID conversationId, String input);

    default String chat(UUID conversationId, String input, String context) {
        return chat(conversationId, input);
    }
    /** Whether the conversation has a completed turn to commit to long-term memory. */
    boolean hasSomethingToSave(UUID conversationId);
    /** Commits the conversation to long-term memory.
     * @return false when there was nothing to save (no completed turn) */
    boolean save(UUID conversationId);
    /** Whether what {@link #save} commits is recalled in later conversations: only with a vector store. */
    default boolean learnsFromSaved() {
        return false;
    }
    void close(UUID conversationId);
    String summarize(UUID conversationId);
    String extractConversationHistory(UUID conversationId);
    void commitToVectorStore(UUID conversationId, String conversationText);

    /**
     * The question of the conversation's last turn when PIM looked it up and found nothing that
     * answers it, standing on its own; taken once. Empty otherwise.
     */
    default Optional<String> takeUnanswered(UUID conversationId) {
        return Optional.empty();
    }
}