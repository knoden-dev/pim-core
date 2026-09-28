package com.knoden.pim.ai.vector;

import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.VectorStoreChatMemoryAdvisor;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring {@link Configuration} for PIM's vector store infrastructure.
 *
 * <h2>Beans declared</h2>
 * <ul>
 *   <li>{@link VectorStore} ({@code pimVectorStore}, from the backend) — the primary long-term
 *       episodic memory store. Used by {@link DefaultVectorStoreService}
 *       and exposed to advisors.</li>
 *   <li>{@link VectorStore} ({@code pimConversationMemoryStore}, from the backend) — a separate
 *       store dedicated to per-conversation turn memory, used by
 *       {@link VectorStoreChatMemoryAdvisor}. Keeping it separate avoids journal
 *       entries polluting conversation-context retrieval.</li>
 *   <li>{@link QuestionAnswerAdvisor} ({@code pimRagAdvisor}) — pre-configured
 *       advisor that performs RAG lookups against the episodic store. Attach to
 *       any {@code ChatClient} that needs factual recall.</li>
 *   <li>{@link VectorStoreChatMemoryAdvisor} ({@code pimMemoryAdvisor}) —
 *       pre-configured advisor for semantically relevant conversation history.
 *       Attach to any {@code ChatClient} that should recall past turns.</li>
 * </ul>
 *
 * <h2>Configuration properties</h2>
 * <pre>
 *   pim.ai.vector.rag.top-k               (default: 5)
 *   pim.ai.vector.rag.similarity-threshold (default: 0.65)
 *   pim.ai.vector.memory.top-k            (default: 8)
 * </pre>
 *
 * <h2>Persistence</h2>
 * The two stores come from the configured backend, {@code pim.ai.vector.store}: {@code pgvector}
 * (the default, {@link PgVectorStoreConfig}), or another backend an edition supplies - it declares
 * {@code VectorStore} beans with the same two names (e.g. pim-desktop's embedded H2 store). The
 * advisors here work with either.
 */
@Configuration
public class VectorStoreConfig {

    @Value("${pim.ai.vector.rag.top-k:5}")
    private int ragTopK;

    @Value("${pim.ai.vector.rag.similarity-threshold:0.65}")
    private double ragSimilarityThreshold;

    @Value("${pim.ai.vector.memory.top-k:8}")
    private int memoryTopK;

    // ── Advisors ───────────────────────────────────────────────────────────────

    /**
     * RAG advisor: retrieves semantically relevant episodic memories and injects
     * them into the prompt context before each model call.
     *
     * <p>Attach per-request via:
     * <pre>{@code
     * chatClient.prompt(p)
     *     .advisors(pimRagAdvisor)
     *     .call();
     * }</pre>
     */
    @Bean(name = "pimRagAdvisor")
    public QuestionAnswerAdvisor pimRagAdvisor(
            @org.springframework.beans.factory.annotation.Qualifier("pimVectorStore")
            VectorStore pimVectorStore) {

        return QuestionAnswerAdvisor.builder(pimVectorStore)
                .searchRequest(SearchRequest.builder()
                        .query("")          // query is overridden at call-time by the advisor
                        .topK(ragTopK)
                        .similarityThreshold(ragSimilarityThreshold)
                        .build())
                .build();
    }

    /**
     * Semantic conversation-memory advisor: uses the vector store to surface the
     * most relevant prior turns rather than just the last N messages.
     *
     * <p>Attach as a default advisor on the chat client:
     * <pre>{@code
     * chatClient = ChatClient.builder(chatModel)
     *     .defaultAdvisors(pimMemoryAdvisor)
     *     .build();
     * }</pre>
     */
    @Bean(name = "pimMemoryAdvisor")
    public VectorStoreChatMemoryAdvisor pimMemoryAdvisor(
            @org.springframework.beans.factory.annotation.Qualifier("pimConversationMemoryStore")
            VectorStore pimConversationMemoryStore) {

        return VectorStoreChatMemoryAdvisor.builder(pimConversationMemoryStore)
                .build();
    }
}