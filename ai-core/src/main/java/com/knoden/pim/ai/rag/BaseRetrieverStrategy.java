package com.knoden.pim.ai.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.util.Assert;

import java.util.List;

/**
 * Base implementation of RetrieverStrategy providing common functionality.
 *
 * <p>Provides validation, logging, and common patterns for document retrieval.
 * Subclasses implement the specific retrieval logic.
 */
public abstract class BaseRetrieverStrategy implements RetrieverStrategy {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    @Override
    public List<Document> retrieve(String query) {
        Assert.hasText(query, "Query must not be null or empty");

        log.debug("Retrieving documents for query: '{}'", query);

        List<Document> documents = doRetrieve(query);

        log.debug("Retrieved {} documents", documents.size());

        return documents;
    }

    /**
     * Template method for actual document retrieval.
     * Subclasses implement the specific retrieval logic.
     *
     * @param query the search query (guaranteed to be non-null and non-empty)
     * @return list of relevant documents
     */
    protected abstract List<Document> doRetrieve(String query);

    /**
     * Validates retrieval results.
     *
     * @param documents documents to validate
     * @return the validated documents
     * @throws IllegalStateException if documents is null
     */
    protected List<Document> validateResults(List<Document> documents) {
        if (documents == null) {
            throw new IllegalStateException("Retrieval returned null results");
        }
        return documents;
    }
}
