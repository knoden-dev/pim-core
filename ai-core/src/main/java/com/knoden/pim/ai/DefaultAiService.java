package com.knoden.pim.ai;

import com.knoden.pim.ai.conversation.ConversationStore;
import com.knoden.pim.ai.orchestration.AiOrchestrationService;
import com.knoden.pim.ai.vector.MemoryDocument;
import com.knoden.pim.ai.vector.VectorStoreService;
import lombok.extern.slf4j.Slf4j;
import jakarta.annotation.Nullable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Default implementation of the AI processing layer.
 * Updated for Spring AI 2.0.0 with manual conversation memory management.
 *
 * <p>Spring AI 2.0.0 no longer supports per-conversation MessageChatMemoryAdvisor.
 * This implementation delegates to AiOrchestrationService for complex operations
 * and provides simple fallback implementations when orchestration is unavailable.
 */
@Slf4j
@Service
public class DefaultAiService extends BaseAiService {

    private final ConversationStore conversationStore;
    private final ChatClient chatClient;
    private final AiOrchestrationService orchestrationService;

    @Autowired(required = false)
    public void setVectorStoreService(VectorStoreService vectorStoreService) {
        this.vectorStoreService = vectorStoreService;
    }

    public DefaultAiService(final ChatModel chatModel,
                            final ConversationStore conversationStore,
                            final Environment environment,
                            final ApplicationContext context,
                            @Nullable AiOrchestrationService orchestrationService) {

        super(chatModel, environment, context);
        this.conversationStore = conversationStore;
        this.orchestrationService = orchestrationService;

        // Initialize ChatClient with immutable builder
        // Manual memory management is used instead of MessageChatMemoryAdvisor
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    @Override
    public String processQuery(UUID conversationId, String input, String context) {
        if (orchestrationService != null) {
            return orchestrationService.chat(conversationId, input, context);
        }
        return fallbackChat(conversationId, input);
    }

    @Override
    public boolean takeShown(UUID conversationId) {
        return orchestrationService != null && orchestrationService.takeShown(conversationId);
    }

    @Override
    public Optional<String> takeUnanswered(UUID conversationId) {
        return orchestrationService == null ? Optional.empty() : orchestrationService.takeUnanswered(conversationId);
    }

    @Override
    public String processQuery(UUID conversationId, String input) {
        if (orchestrationService != null) {
            return orchestrationService.chat(conversationId, input);
        }
        return fallbackChat(conversationId, input);
    }

    private String fallbackChat(UUID conversationId, String input) {
        // Fallback: manual memory management when orchestration is unavailable
        log.warn("OrchestrationService not available. Using basic ChatClient with manual memory.");

        // 1. Retrieve conversation history
        var history = conversationStore.get(conversationId);
        var requestSpec = chatClient.prompt().user(input);

        // 2. Inject history as system context if available
        if (!history.isEmpty()) {
            var historyText = history.stream()
                    .map(msg -> msg.getMessageType().getValue() + ": " + msg.getText())
                    .collect(java.util.stream.Collectors.joining("\n"));
            requestSpec.system("Previous conversation:\n" + historyText);
        }

        // 3. Call LLM
        String response = requestSpec.call().content();

        // 4. Save the exchange manually
        conversationStore.save(conversationId, new org.springframework.ai.chat.messages.UserMessage(input));
        conversationStore.save(conversationId, new org.springframework.ai.chat.messages.AssistantMessage(response));

        return response;
    }

    @Override
    public void clearSession(UUID conversationId) {
        log.debug("Clearing session memory for conversation: {}", conversationId);
        conversationStore.clear(conversationId);
    }

    @Override
    public void closeSession(UUID conversationId) {
        if (orchestrationService != null) {
            orchestrationService.close(conversationId);
        } else {
            log.debug("Closing session and deleting conversation: {}", conversationId);
            conversationStore.delete(conversationId);
        }
    }

    @Override
    public boolean hasSomethingToRemember(UUID conversationId) {
        return orchestration().hasSomethingToSave(conversationId);
    }

    @Override
    public boolean persistMemoryProfile(UUID conversationId) {
        return orchestration().save(conversationId);
    }

    private AiOrchestrationService orchestration() {
        if (orchestrationService == null) {
            // Not "nothing to save": the user would believe there was nothing worth keeping.
            throw new IllegalStateException("OrchestrationService not available. Cannot persist to vector store.");
        }
        return orchestrationService;
    }

    @Override
    public String generateSummary(UUID conversationId) {
        if (orchestrationService != null) {
            return orchestrationService.summarize(conversationId);
        }
        log.warn("OrchestrationService not available. Cannot generate summary.");
        return "I can't make summaries in this setup.";
    }

    @Override
    public void rehydrateSessionHistory(UUID conversationId, String historyText) {
        log.debug("Rehydrating session history for conversation: {}", conversationId);
        // Parse historyText and restore to conversation store
        // For now, this is a placeholder implementation
        log.warn("Session rehydration not yet implemented");
    }

    @Override
    public String extractConversationHistory(UUID conversationId) {
        if (orchestrationService != null) {
            return orchestrationService.extractConversationHistory(conversationId);
        }
        log.warn("OrchestrationService not available. Using basic extraction.");
        var messages = conversationStore.get(conversationId);
        return messages.stream()
                .map(msg -> msg.getMessageType().getValue() + ": " + msg.getText())
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    @Override
    public void indexJournalEntry(String content) {
        if (vectorStoreService == null) {
            log.warn("VectorStoreService unavailable — journal entry not indexed in vector store.");
            return;
        }
        vectorStoreService.store(MemoryDocument.journalEntry("", content));
        log.info("Journal entry indexed in vector store.");
    }
}