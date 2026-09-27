package com.knoden.pim.ai.rag;

import org.springframework.ai.document.Document;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Interface for Retrieval-Augmented Generation (RAG) operations.
 * Handles document processing, embedding generation, storage, and retrieval
 * using Spring AI and local storage capabilities.
 */
public interface RagService {

    /**
     * Processes a document for RAG operations by generating embeddings and storing
     * them with their associated content.
     *
     * @param document The document to process
     * @return The embedding vector for the document
     * @throws IllegalArgumentException if document is null or invalid
     * @throws IllegalStateException if embedding service is not available
     */
    float[] processDocument(Document document);

    /**
     * Processes multiple documents in batch for efficiency.
     *
     * @param documents List of documents to process
     * @return List of embedding vectors for each document
     * @throws IllegalArgumentException if documents list is null or empty
     * @throws IllegalStateException if embedding service is not available
     */
    List<float[]> processDocuments(List<Document> documents);

    /**
     * Queries the RAG system using the provided question and optional context.
     * Retrieves relevant documents and generates a response using the AI model.
     *
     * @param question The query text
     * @param context Optional context parameters to guide the response
     * @return The generated response based on retrieved context
     * @throws IllegalArgumentException if question is null or empty
     * @throws IllegalStateException if AI service is not available
     */
    String query(String question, Map<String, Object> context) throws Exception;

    /**
     * Retrieves the most similar documents for a given query text.
     *
     * @param queryText The text to find similar documents for
     * @param maxResults Maximum number of results to return
     * @return List of similar documents
     * @throws IllegalArgumentException if queryText is null or maxResults is negative
     */
    List<Document> findSimilar(String queryText, int maxResults);

    /**
     * Removes a document and its embeddings from the RAG system.
     *
     * @param documentId The ID of the document to remove
     * @return true if document was successfully removed, false if not found
     * @throws IllegalArgumentException if documentId is null
     */
    boolean removeDocument(String documentId);

    /**
     * Updates an existing document's content and embeddings.
     *
     * @param documentId The ID of the document to update
     * @param newContent The new document content
     * @return The updated embedding vector
     * @throws IllegalArgumentException if documentId is null or newContent is invalid
     * @throws IllegalStateException if embedding service is not available
     */
    List<Float> updateDocument(String documentId, Document newContent);

    /**
     * Retrieves processing statistics for monitoring and diagnostics.
     *
     * @return Current processing statistics
     */
    ProcessingStats getStats();

    /**
     * Checks if the RAG service is properly initialized and available.
     *
     * @return true if service is operational
     */
    boolean isAvailable();

    /**
     * Retrieves the vector embedding for a specific document.
     *
     * @param documentId The ID of the document
     * @return Optional containing the embedding if found
     * @throws IllegalArgumentException if documentId is null
     */
    Optional<List<Float>> getEmbedding(String documentId);
}