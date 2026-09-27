package com.knoden.pim.ai.vector;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Domain API for PIM's long-term vector memory.
 *
 * <p>Provides two distinct capabilities:
 *
 * <h2>1. Episodic memory (journal / journal entries)</h2>
 * Individual journal entries, notes, and facts are embedded and stored so the AI
 * can later recall semantically similar past experiences — regardless of when
 * they were written. This goes beyond a sliding conversation window: the AI can
 * answer "how have I been feeling about work lately?" by retrieving entries from
 * weeks or months ago that are conceptually related to the current question.
 *
 * <h2>2. Conversation-turn memory</h2>
 * Individual turns from active conversations are stored so
 * {@link org.springframework.ai.chat.client.advisor.vectorstore.VectorStoreChatMemoryAdvisor}
 * can retrieve the most relevant prior exchanges — not just the most recent N
 * messages — before each model call.
 *
 * <h2>Module boundary</h2>
 * This interface lives in the {@code ai} module. All cross-module reads and
 * writes must go through Spring events. Direct calls are only valid within
 * the same module.
 *
 * @see BaseVectorStoreService
 * @see DefaultVectorStoreService
 */
public interface VectorStoreService {

    // ── Write ──────────────────────────────────────────────────────────────────

    /**
     * Embed and store a single memory document.
     *
     * @param document a {@link MemoryDocument} wrapping the text and metadata
     */
    void store(MemoryDocument document);

    /**
     * Embed and store a batch of memory documents in one operation.
     * Prefer this over repeated single calls for large ingestion jobs.
     */
    void storeAll(List<MemoryDocument> documents);

    // ── Read ───────────────────────────────────────────────────────────────────

    /**
     * Retrieve the {@code topK} documents most semantically similar to {@code query}.
     *
     * @param query             natural-language query string
     * @param topK              maximum number of results to return
     * @param similarityThreshold minimum cosine similarity score (0.0–1.0)
     * @return list of matching {@link MemoryDocument}s, ordered by relevance
     */
    List<MemoryDocument> search(String query, int topK, double similarityThreshold);

    /**
     * Retrieve memories scoped to a specific conversation.
     * Uses metadata filtering on {@link MemoryDocument#FIELD_CONVERSATION_ID}.
     *
     * @param conversationId the conversation to scope results to
     * @param query          natural-language query string
     * @param topK           maximum number of results
     */
    List<MemoryDocument> searchByConversation(UUID conversationId, String query, int topK);

    /**
     * Retrieve memories of a specific {@link MemoryDocument.MemoryType}.
     *
     * @param type  the memory type to filter by
     * @param query natural-language query string
     * @param topK  maximum number of results
     */
    List<MemoryDocument> searchByType(MemoryDocument.MemoryType type, String query, int topK);

    /**
     * Retrieve memories of a specific type, additionally scoped to one extra metadata field
     * (e.g. "documentId") — for retrieval that needs to combine a type filter with a scope
     * filter beyond conversation/user (see {@link MemoryDocument.MemoryType#AUTHOR_SEGMENT}).
     *
     * @param type        the memory type to filter by
     * @param metadataKey the extra metadata field to scope by
     * @param metadataValue the required value for that field
     * @param query       natural-language query string
     * @param topK        maximum number of results
     */
    List<MemoryDocument> searchByTypeAndMetadata(MemoryDocument.MemoryType type, String metadataKey,
                                                 String metadataValue, String query, int topK);

    /**
     * Retrieve all memories associated with a user, filtered by metadata.
     * Useful for building a full memory summary or export.
     *
     * @param userId the user whose memories to retrieve
     * @param query  natural-language query for relevance ranking
     * @param topK   maximum number of results
     */
    List<MemoryDocument> searchByUser(String userId, String query, int topK);

    // ── Delete ─────────────────────────────────────────────────────────────────

    /**
     * Delete a specific document by its ID.
     *
     * @param documentId the ID assigned when the document was stored
     */
    void delete(String documentId);

    /**
     * Delete all memories belonging to a specific conversation.
     */
    void deleteByConversation(UUID conversationId);

    // ── Persistence ────────────────────────────────────────────────────────────

    /**
     * Persist the current in-memory vector store to disk.
     * A no-op for implementations backed by an external database.
     */
    void save();

    /**
     * Load a previously persisted vector store from disk.
     * A no-op for implementations backed by an external database.
     */
    void load();

    // ── Introspection ──────────────────────────────────────────────────────────

    /**
     * Returns {@code true} if the store contains at least one document.
     */
    boolean hasMemory();

    /**
     * Returns the total number of documents currently in the store.
     */
    int size();

    /**
     * Expose the underlying Spring AI {@link org.springframework.ai.vectorstore.VectorStore}
     * for direct use with advisors such as
     * {@link org.springframework.ai.chat.client.advisor.vectorstore.VectorStoreChatMemoryAdvisor}
     * and {@link org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor}.
     */
    org.springframework.ai.vectorstore.VectorStore getVectorStore();

    /**
     * Store a complete conversation in the vector store.
     * This is used when persisting entire conversation sessions for later retrieval.
     *
     * @param conversationId the unique identifier for the conversation
     * @param conversationText the complete conversation text to store
     */
    void storeConversation(UUID conversationId, String conversationText);
}