package com.knoden.pim.ai.vector;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The default vector store backend ({@code pim.ai.vector.store=pgvector}, or unset): both stores are
 * {@link PgVectorStore} tables in the same Postgres schema ({@code PIM_DB_SCHEMA}) storage's JPA
 * entities live in, either auto-provisioned on startup or provisioned by a DBA and only validated -
 * see {@link #initializeSchema}. An edition with another backend sets the property to its own name
 * and declares {@code VectorStore} beans named {@code pimVectorStore} and
 * {@code pimConversationMemoryStore} (see {@link VectorStoreConfig}).
 */
@Configuration
@ConditionalOnProperty(name = "pim.ai.vector.store", havingValue = "pgvector", matchIfMissing = true)
public class PgVectorStoreConfig {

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
}
