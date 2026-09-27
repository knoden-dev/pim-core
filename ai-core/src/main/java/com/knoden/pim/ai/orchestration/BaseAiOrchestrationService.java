package com.knoden.pim.ai.orchestration;

import com.knoden.pim.ai.vector.VectorStoreService;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.jspecify.annotations.Nullable;

/**
 * Abstract base for AI orchestration services.
 *
 * <p>This is an INTERNAL service within the ai module for managing conversation lifecycle.
 * It does NOT implement EventService - that is only for inter-module communication.
 *
 * <p>Provides core infrastructure wiring for stateful conversation management:
 * <ul>
 *   <li>{@link ChatMemory} — for transient in-memory conversation state</li>
 *   <li>{@link VectorStoreService} — for persistent conversation archival</li>
 *   <li>{@link ChatModel} — for LLM interaction</li>
 * </ul>
 *
 * <p>Subclasses implement the {@link AiOrchestrationService} operations (chat, save, close, summarize).
 */
@Slf4j
@Getter
public abstract class BaseAiOrchestrationService implements AiOrchestrationService {

    // ── Core infrastructure ────────────────────────────────────────────────────

    protected final ChatModel chatModel;

    // ── Stateful conversation dependencies ─────────────────────────────────────

    @Nullable
    protected ChatMemory chatMemory;

    @Nullable
    protected VectorStoreService vectorStoreService;

    // ── Constructor ────────────────────────────────────────────────────────────

    protected BaseAiOrchestrationService(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    // ── Optional setter injection ──────────────────────────────────────────────

    @Autowired(required = false)
    public void setChatMemory(ChatMemory chatMemory) {
        this.chatMemory = chatMemory;
        log.info("ChatMemory injected: {}", chatMemory.getClass().getSimpleName());
    }

    @Autowired(required = false)
    public void setVectorStoreService(VectorStoreService vectorStoreService) {
        this.vectorStoreService = vectorStoreService;
        log.info("VectorStoreService injected");
    }

    // ── Helper methods ─────────────────────────────────────────────────────────

    protected boolean hasChatMemory() {
        return chatMemory != null;
    }

    protected boolean hasVectorStoreService() {
        return vectorStoreService != null;
    }
}
