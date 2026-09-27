package com.knoden.pim.ai.vector;

import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.VectorStoreChatMemoryAdvisor;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Spring {@link Configuration} for PIM's vector store infrastructure.
 *
 * <h2>Beans declared</h2>
 * <ul>
 *   <li>{@link VectorStore} ({@code pimVectorStore}) — the primary long-term
 *       episodic memory store. Used by {@link DefaultVectorStoreService}
 *       and exposed to advisors.</li>
 *   <li>{@link VectorStore} ({@code pimConversationMemoryStore}) — a separate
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
 * Both stores are {@link PgVectorStore} tables in the same Postgres schema ({@code PIM_DB_SCHEMA})
 * storage's JPA entities live in. They are either auto-provisioned on startup or provisioned by a
 * DBA and only validated - see {@link #initializeSchema}. The headless edition is Postgres-only, so
 * upstream's H2-profile variants are not included (see UPSTREAM.md).
 */
@Configuration
public class VectorStoreConfig {

    @Value("${pim.ai.vector.rag.top-k:5}")
    private int ragTopK;

    @Value("${pim.ai.vector.rag.similarity-threshold:0.65}")
    private double ragSimilarityThreshold;

    @Value("${pim.ai.vector.memory.top-k:8}")
    private int memoryTopK;

    @Value("${PIM_DB_SCHEMA:public}")
    private String dbSchema;

    /**
     * Whether the stores create their own extensions, schema and tables at startup (upstream
     * behaviour). That needs database-level CREATE privilege, which a least-privilege application
     * role shouldn't have: with this off, a DBA provisions the tables once and the stores only
     * validate that they exist, failing startup fast if they don't.
     */
    @Value("${pim.ai.vector.initialize-schema:true}")
    private boolean initializeSchema;

    // ── Vector stores ─────────────────────────────────────────────────────────

    /**
     * Primary episodic memory store — journal entries, facts, notes, author
     * segments, high-signal mail. {@code idType(TEXT)} because document ids
     * aren't always UUIDs (e.g. DefaultMailArchiveService keys mail by its raw
     * Message-ID header, not a UUID) - PgVectorStore defaults to a uuid column.
     * Named explicitly so it can be {@code @Qualifier}-injected when
     * a second store is also in context.
     */
    @Bean(name = "pimVectorStore")
    public VectorStore pimVectorStorePostgres(JdbcTemplate jdbcTemplate, EmbeddingModel embeddingModel) {
        return PgVectorStore.builder(jdbcTemplate, embeddingModel)
                .schemaName(dbSchema)
                .vectorTableName("pim_vector_store")
                .idType(PgVectorStore.PgIdType.TEXT)
                // Pinned to nomic-embed-text's actual output size. Without this, PgVectorStore
                // probes the embedding model at startup to infer it and falls back to 1536 (the
                // OpenAI default) if that probe fails - e.g. Ollama isn't up yet. Since
                // initializeSchema provisions the vector column on first run, an unlucky startup
                // race would silently bake in the wrong dimension and every later insert would
                // fail with a dimension-mismatch error once Ollama actually answers.
                .dimensions(768)
                .initializeSchema(initializeSchema)
                .vectorTableValidationsEnabled(!initializeSchema)
                .build();
    }

    /**
     * Dedicated conversation-turn store.
     * Isolated from the episodic store so conversation memory and journal
     * content don't interfere with each other's similarity searches.
     */
    @Bean(name = "pimConversationMemoryStore")
    public VectorStore pimConversationMemoryStorePostgres(JdbcTemplate jdbcTemplate, EmbeddingModel embeddingModel) {
        return PgVectorStore.builder(jdbcTemplate, embeddingModel)
                .schemaName(dbSchema)
                .vectorTableName("pim_conversation_memory_store")
                .idType(PgVectorStore.PgIdType.TEXT)
                // See pimVectorStorePostgres above for why this is pinned rather than auto-probed.
                .dimensions(768)
                .initializeSchema(initializeSchema)
                .vectorTableValidationsEnabled(!initializeSchema)
                .build();
    }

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