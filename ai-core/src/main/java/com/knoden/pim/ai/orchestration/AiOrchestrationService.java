package com.knoden.pim.ai.orchestration;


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
    void save(UUID conversationId);
    void close(UUID conversationId);
    String summarize(UUID conversationId);
    String extractConversationHistory(UUID conversationId);
    void commitToVectorStore(UUID conversationId, String conversationText);
}