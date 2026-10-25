package com.knoden.pim.ai;

import com.knoden.pim.events.ConversationSaveObserver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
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
    private final String unreachableReply;

    public ConversationMemoryObserver(AiService aiService, Environment env) {
        this.aiService = aiService;
        this.unreachableReply = DefaultAiEventService.unreachableReply(env);
    }

    @Override
    public void saved(UUID recordId, UUID conversationId, String context) {
        if (!DefaultAiEventService.AI_CHAT_CONTEXT.equals(context)) {
            return;
        }
        boolean committed;
        try {
            committed = aiService.persistMemoryProfile(conversationId);
        } catch (RuntimeException e) {
            if (DefaultAiEventService.isUnreachable(e)) {
                // The embedding needs the model server: tell the user that, not "something went wrong".
                throw new SaveFailure(unreachableReply, e);
            }
            throw e;
        }
        if (!committed) {
            // The session ended between the save request and the write: the record is kept as asked.
            log.info("Conversation {} had nothing left to commit to recall memory", conversationId);
        }
    }
}
