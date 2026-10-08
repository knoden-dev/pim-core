package com.knoden.pim.ai.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.util.Assert;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Base implementation of RagService providing common functionality.
 *
 * <p>Provides validation, logging, and template methods for RAG operations.
 * Subclasses implement the specific logic for document processing, querying,
 * and vector store operations.
 */
public abstract class BaseRagService implements RagService {

    protected final Logger log = LoggerFactory.getLogger(getClass());
    protected final ProcessingStats stats;

    protected BaseRagService(ProcessingStats stats) {
        Assert.notNull(stats, "ProcessingStats must not be null");
        this.stats = stats;
    }

    @Override
    public float[] processDocument(Document document) {
        Assert.notNull(document, "Document must not be null");

        log.debug("Processing document: {}", document.getId());

        try {
            float[] embedding = doProcessDocument(document);
            log.debug("Successfully processed document: {}", document.getId());
            return embedding;
        } catch (Exception e) {
            log.error("Failed to process document: {}", document.getId(), e);
            stats.recordFailure("document_processing_error: " + e.getMessage());
            throw new IllegalStateException("Document processing failed", e);
        }
    }

    @Override
    public List<float[]> processDocuments(List<Document> documents) {
        Assert.notNull(documents, "Documents list must not be null");
        Assert.notEmpty(documents, "Documents list must not be empty");

        log.info("Processing batch of {} documents", documents.size());

        try {
            List<float[]> embeddings = doProcessDocuments(documents);
            log.info("Successfully processed {} documents", documents.size());
            return embeddings;
        } catch (Exception e) {
            log.error("Failed to process documents batch", e);
            stats.recordFailure("batch_processing_error: " + e.getMessage());
            throw new IllegalStateException("Batch processing failed", e);
        }
    }

    @Override
    public String query(String question, Map<String, Object> context) throws Exception {
        Assert.hasText(question, "Question must not be null or empty");

        log.debug("Processing query: '{}'", question);

        long startTime = System.currentTimeMillis();

        try {
            String response = doQuery(question, context);
            long duration = System.currentTimeMillis() - startTime;
            stats.recordQuery(java.time.Duration.ofMillis(duration));

            log.debug("Query completed in {} ms", duration);

            return response;
        } catch (Exception e) {
            log.error("Query failed ({} characters)", question == null ? 0 : question.length(), e);
            stats.recordFailure("query_error: " + e.getMessage());
            throw e;
        }
    }

    @Override
    public List<Document> findSimilar(String queryText, int maxResults) {
        Assert.hasText(queryText, "Query text must not be null or empty");
        Assert.isTrue(maxResults > 0, "maxResults must be positive");

        log.debug("Finding similar documents for query: '{}' (max: {})", queryText, maxResults);

        try {
            List<Document> results = doFindSimilar(queryText, maxResults);
            log.debug("Found {} similar documents", results.size());
            return results;
        } catch (Exception e) {
            log.error("Failed to find similar documents", e);
            stats.recordFailure("similarity_search_error: " + e.getMessage());
            throw new IllegalStateException("Similarity search failed", e);
        }
    }

    @Override
    public boolean removeDocument(String documentId) {
        Assert.hasText(documentId, "Document ID must not be null or empty");

        log.debug("Removing document: {}", documentId);

        try {
            boolean removed = doRemoveDocument(documentId);
            if (removed) {
                log.info("Successfully removed document: {}", documentId);
            } else {
                log.warn("Document not found: {}", documentId);
            }
            return removed;
        } catch (Exception e) {
            log.error("Failed to remove document: {}", documentId, e);
            stats.recordFailure("document_removal_error: " + e.getMessage());
            throw new IllegalStateException("Document removal failed", e);
        }
    }

    @Override
    public List<Float> updateDocument(String documentId, Document newContent) {
        Assert.hasText(documentId, "Document ID must not be null or empty");
        Assert.notNull(newContent, "New content must not be null");

        log.debug("Updating document: {}", documentId);

        try {
            List<Float> embedding = doUpdateDocument(documentId, newContent);
            log.info("Successfully updated document: {}", documentId);
            return embedding;
        } catch (Exception e) {
            log.error("Failed to update document: {}", documentId, e);
            stats.recordFailure("document_update_error: " + e.getMessage());
            throw new IllegalStateException("Document update failed", e);
        }
    }

    @Override
    public ProcessingStats getStats() {
        return stats;
    }

    @Override
    public Optional<List<Float>> getEmbedding(String documentId) {
        Assert.hasText(documentId, "Document ID must not be null or empty");

        log.debug("Retrieving embedding for document: {}", documentId);

        return doGetEmbedding(documentId);
    }

    // Template methods for subclasses to implement

    protected abstract float[] doProcessDocument(Document document);

    protected abstract List<float[]> doProcessDocuments(List<Document> documents);

    protected abstract String doQuery(String question, Map<String, Object> context) throws Exception;

    protected abstract List<Document> doFindSimilar(String queryText, int maxResults);

    protected abstract boolean doRemoveDocument(String documentId);

    protected abstract List<Float> doUpdateDocument(String documentId, Document newContent);

    protected abstract Optional<List<Float>> doGetEmbedding(String documentId);
}
