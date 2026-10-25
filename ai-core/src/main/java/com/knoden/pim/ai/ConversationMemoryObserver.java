package com.knoden.pim.ai;

import com.knoden.pim.events.ConversationSaveObserver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Commits a saved assistant conversation to the vector store (tier 3, for recall) inside the
 * transaction that writes its relational copy: both vector stores write through the application's
 * database, so if either write fails neither is kept, and nothing is recalled from a conversation the
 * user was told couldn't be remembered. First among the observers: the embedding is slow, and an
 * audit entry after it holds the audit chain's lock until the transaction ends.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ConversationMemoryObserver implements ConversationSaveObserver {

    private final AiService aiService;

    public ConversationMemoryObserver(AiService aiService) {
        this.aiService = aiService;
    }

    @Override
    public void saved(UUID recordId, UUID conversationId, String context) {
        if (!DefaultAiEventService.AI_CHAT_CONTEXT.equals(context)) {
            return;
        }
        if (!aiService.persistMemoryProfile(conversationId)) {
            // The session ended between the save request and the write: the record is kept as asked.
            log.info("Conversation {} had nothing left to commit to recall memory", conversationId);
        }
    }
}
