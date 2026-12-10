package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Abstract base implementation of {@link VectorStoreService}.
 *
 * <p>Owns all search mechanics, metadata-filter construction, and
 * {@link Document} ↔ {@link MemoryDocument} conversion so subclasses focus
 * only on lifecycle concerns (wiring the store, persistence, configuration).
 *
 * <h2>What this class provides</h2>
 * <ul>
 *   <li>Full implementations of {@link #store}, {@link #storeAll},
 *       {@link #search}, {@link #searchByConversation}, {@link #searchByType},
 *       {@link #delete}, {@link #deleteByConversation},
 *       {@link #hasMemory}, and {@link #size}</li>
 *   <li>Protected {@link #doSearch} helper for building {@link SearchRequest}s
 *       with optional metadata filters</li>
 * </ul>
 *
 * <h2>What subclasses provide</h2>
 * <ul>
 *   <li>{@link #getVectorStore()} — return the configured Spring AI
 *       {@link VectorStore} bean</li>
 *   <li>{@link #save()} / {@link #load()} — persistence strategy
 *       (file, no-op, external DB, etc.)</li>
 * </ul>
 *
 * <h2>Typical implementations</h2>
 * <ul>
 *   <li>{@code DefaultVectorStoreService} — wraps a {@code PgVectorStore}
 *       bean; persistence is handled by Postgres, so {@code save()}/{@code
 *       load()} are no-ops</li>
 *   <li>A test implementation backed by a mocked or in-memory
 *       {@code VectorStore}</li>
 * </ul>
 */
@Slf4j
public abstract class BaseVectorStoreService implements VectorStoreService {

    // Default search tunables — subclasses may override via constructors/setters
    protected static final int    DEFAULT_TOP_K               = 5;
    protected static final double DEFAULT_SIMILARITY_THRESHOLD = 0.65;

    private final CurrentProfile currentProfile;

    protected BaseVectorStoreService(CurrentProfile currentProfile) {
        this.currentProfile = currentProfile;
    }

    // ── Store / delete ─────────────────────────────────────────────────────────

    @Override
    public void store(MemoryDocument document) {
        // Always overwrite, never trust/merge a caller-supplied userId - no call site can get
        // this wrong, and every document in the store is scoped to whoever is running right now.
        MemoryDocument scoped = document.toBuilder().userId(MemoryOwner.of(currentProfile)).build();
        log.debug("Storing memory document: {}", scoped);
        getVectorStore().add(List.of(scoped.toDocument()));
    }

    @Override
    public void storeAll(List<MemoryDocument> documents) {
        if (documents == null || documents.isEmpty()) return;
        log.debug("Storing {} memory documents", documents.size());
        List<Document> docs = documents.stream()
                .map(d -> d.toBuilder().userId(MemoryOwner.of(currentProfile)).build())
                .map(MemoryDocument::toDocument)
                .toList();
        getVectorStore().add(docs);
    }

    @Override
    public void delete(String documentId) {
        log.debug("Deleting memory document: {}", documentId);
        getVectorStore().delete(List.of(documentId));
    }

    @Override
    public void deleteByConversation(UUID conversationId) {
        log.debug("Deleting all memories for conversation: {}", conversationId);
        // Retrieve the IDs, then delete them — VectorStore does not yet support
        // filter-based bulk delete in all implementations. The search is the current profile's,
        // so a reused conversation id never deletes someone else's memories.
        List<String> ids = searchByConversation(conversationId, "*", Integer.MAX_VALUE)
                .stream()
                .map(MemoryDocument::getId)
                .toList();
        if (!ids.isEmpty()) {
            getVectorStore().delete(ids);
            log.debug("Deleted {} documents for conversation {}", ids.size(), conversationId);
        }
    }

    @Override
    public void deleteAll() {
        // A filter delete, so nothing has to be searched (and embedded) first; the filter is the
        // current profile's, so it never reaches anyone else's memories.
        getVectorStore().delete(new FilterExpressionBuilder()
                .eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile))
                .build());
        log.info("Deleted every memory of the current profile");
    }

    // ── Search ─────────────────────────────────────────────────────────────────

    @Override
    public List<MemoryDocument> search(String query, int topK, double similarityThreshold) {
        var filter = new FilterExpressionBuilder()
                .eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile))
                .build();
        return doSearch(query, topK, similarityThreshold, filter);
    }

    @Override
    public List<MemoryDocument> searchByConversation(UUID conversationId,
                                                     String query,
                                                     int topK) {
        // The conversation id is the client's: alone it would reach anyone's conversation.
        var b = new FilterExpressionBuilder();
        var filter = b.and(
                b.eq(MemoryDocument.FIELD_CONVERSATION_ID, conversationId.toString()),
                b.eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile))
        ).build();
        return doSearch(query, topK, DEFAULT_SIMILARITY_THRESHOLD, filter);
    }

    @Override
    public List<MemoryDocument> searchByType(MemoryDocument.MemoryType type,
                                             String query,
                                             int topK) {
        var b = new FilterExpressionBuilder();
        var filter = b.and(
                b.eq(MemoryDocument.FIELD_TYPE, type.name()),
                b.eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile))
        ).build();
        return doSearch(query, topK, DEFAULT_SIMILARITY_THRESHOLD, filter);
    }

    @Override
    public List<MemoryDocument> searchByTypeAndMetadata(MemoryDocument.MemoryType type, String metadataKey,
                                                        String metadataValue, String query, int topK) {
        var b = new FilterExpressionBuilder();
        var filter = b.and(b.and(b.eq(MemoryDocument.FIELD_TYPE, type.name()), b.eq(metadataKey, metadataValue)),
                b.eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile))).build();
        return doSearch(query, topK, DEFAULT_SIMILARITY_THRESHOLD, filter);
    }

    // ── Introspection ──────────────────────────────────────────────────────────

    @Override
    public boolean hasMemory() {
        // A broad low-threshold search reveals whether any documents exist
        return !search("*", 1, 0.0).isEmpty();
    }

    @Override
    public int size() {
        // Best-effort count via a broad search - VectorStore has no direct count().
        return search("*", Integer.MAX_VALUE, 0.0).size();
    }

    // ── Protected helpers ──────────────────────────────────────────────────────

    /**
     * Core search helper: builds a {@link SearchRequest}, executes it against
     * the vector store, and converts results back to {@link MemoryDocument}s.
     *
     * @param query               natural-language query
     * @param topK                max results
     * @param similarityThreshold minimum score
     * @param filterExpression    metadata filter; it must include the current profile
     */
    protected List<MemoryDocument> doSearch(
            String query,
            int topK,
            double similarityThreshold,
            org.springframework.ai.vectorstore.filter.Filter.Expression filterExpression) {

        SearchRequest.Builder requestBuilder = SearchRequest.builder()
                .query(query)
                .topK(topK)
                .similarityThreshold(similarityThreshold);

        if (filterExpression != null) {
            requestBuilder.filterExpression(filterExpression);
        }

        List<Document> docs = getVectorStore().similaritySearch(requestBuilder.build());
        if (docs == null) return List.of();

        return docs.stream()
                .map(MemoryDocument::fromDocument)
                .toList();
    }

    @Override
    public List<MemoryDocument> datedWithin(java.time.LocalDate first, java.time.LocalDate last, String query, int limit) {
        var b = new FilterExpressionBuilder();
        // About any of those days: it starts by the last of them and ends on or after the first.
        var filter = b.and(
                b.and(b.eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile)),
                        b.eq(MemoryDocument.FIELD_TYPE, MemoryDocument.MemoryType.APP_RECORD.name())),
                b.and(b.lte(MemoryDocument.FIELD_FIRST_DAY, last.toEpochDay()),
                        b.gte(MemoryDocument.FIELD_LAST_DAY, first.toEpochDay()))).build();
        return doSearch(query == null || query.isBlank() ? "day" : query, limit,
                SearchRequest.SIMILARITY_THRESHOLD_ACCEPT_ALL, filter);
    }

    @Override
    public List<MemoryDocument> about(java.util.Collection<String> words, String query, int limit) {
        if (words.isEmpty()) {
            return List.of();
        }
        var b = new FilterExpressionBuilder();
        var filter = b.and(
                b.and(b.eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile)),
                        b.eq(MemoryDocument.FIELD_TYPE, MemoryDocument.MemoryType.APP_RECORD.name())),
                b.in(MemoryDocument.FIELD_PEOPLE, List.copyOf(words).toArray())).build();
        return doSearch(query == null || query.isBlank() ? "person" : query, limit,
                SearchRequest.SIMILARITY_THRESHOLD_ACCEPT_ALL, filter);
    }

    @Override
    public List<MemoryDocument> allOfProfile(int limit) {
        // The stores can't list, only search: a search that accepts every score returns them all.
        var filter = new FilterExpressionBuilder()
                .eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile))
                .build();
        return doSearch("memory", limit, SearchRequest.SIMILARITY_THRESHOLD_ACCEPT_ALL, filter);
    }

    @Override
    public void storeConversation(UUID conversationId, String conversationText) {
        log.info("Storing conversation {} in vector store", conversationId);
        
        // One document per (profile, conversation): saving again replaces it, like an app record
        // (AppMemoryService), instead of adding a second transcript that recall returns beside it.
        String name = "conversation\u0000" + MemoryOwner.of(currentProfile) + "\u0000" + conversationId;
        MemoryDocument memoryDoc = MemoryDocument.builder()
                .id(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString())
                .text(conversationText)
                .conversationId(conversationId)
                .type(MemoryDocument.MemoryType.CONVERSATION_SUMMARY)
                .build();
        
        store(memoryDoc);
        log.debug("Conversation {} stored successfully", conversationId);
    }
}