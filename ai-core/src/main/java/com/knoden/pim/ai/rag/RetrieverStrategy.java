package com.knoden.pim.ai.rag;

import org.springframework.ai.document.Document;

import java.util.List;

/**
 * Strategy interface for document retrieval in RAG operations.
 *
 * <p>Defines how documents are retrieved based on a query. Implementations can use
 * different strategies such as vector similarity search, keyword search, hybrid search,
 * or custom retrieval logic.
 *
 * <p><b>Common Implementations:</b>
 * <ul>
 *   <li>Vector similarity search using embeddings</li>
 *   <li>Keyword-based search</li>
 *   <li>Hybrid search combining multiple strategies</li>
 *   <li>Filtered retrieval with metadata constraints</li>
 * </ul>
 *
 * <p><b>Usage:</b>
 * <pre>{@code
 * RetrieverStrategy strategy = new VectorSimilarityRetrieverStrategy(vectorStore, 5, 0.7);
 * List<Document> results = strategy.retrieve("What is Spring AI?");
 * }</pre>
 */
@FunctionalInterface
public interface RetrieverStrategy {

    /**
     * Retrieves documents relevant to the given query.
     *
     * @param query the search query
     * @return list of relevant documents
     * @throws IllegalArgumentException if query is null or empty
     */
    List<Document> retrieve(String query);

    /**
     * Returns the name of this retrieval strategy.
     * Default implementation returns the class simple name.
     *
     * @return strategy name
     */
    default String getName() {
        return getClass().getSimpleName();
    }
}
