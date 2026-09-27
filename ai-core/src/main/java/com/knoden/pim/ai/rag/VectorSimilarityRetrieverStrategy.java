package com.knoden.pim.ai.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.util.Assert;

import java.util.List;

/**
 * Default retriever strategy using vector similarity search.
 *
 * <p>Uses a {@link VectorStore} to find documents similar to the query using
 * embedding-based semantic search.
 *
 * <p><b>Features:</b>
 * <ul>
 *   <li>Configurable top-K results</li>
 *   <li>Similarity threshold filtering</li>
 *   <li>Optional metadata filtering</li>
 * </ul>
 */
public class VectorSimilarityRetrieverStrategy extends BaseRetrieverStrategy {

    private final VectorStore vectorStore;
    private final int topK;
    private final double similarityThreshold;

    /**
     * Creates a vector similarity retriever with default settings (topK=5, threshold=0.7).
     *
     * @param vectorStore the vector store to search
     */
    public VectorSimilarityRetrieverStrategy(VectorStore vectorStore) {
        this(vectorStore, 5, 0.7);
    }

    /**
     * Creates a vector similarity retriever with custom settings.
     *
     * @param vectorStore         the vector store to search
     * @param topK                number of documents to retrieve
     * @param similarityThreshold minimum similarity threshold (0.0 to 1.0)
     */
    public VectorSimilarityRetrieverStrategy(VectorStore vectorStore, int topK, double similarityThreshold) {
        Assert.notNull(vectorStore, "VectorStore must not be null");
        Assert.isTrue(topK > 0, "topK must be positive");
        Assert.isTrue(similarityThreshold >= 0.0 && similarityThreshold <= 1.0,
                "similarityThreshold must be between 0.0 and 1.0");

        this.vectorStore = vectorStore;
        this.topK = topK;
        this.similarityThreshold = similarityThreshold;
    }

    @Override
    protected List<Document> doRetrieve(String query) {
        SearchRequest searchRequest = SearchRequest.builder()
                .query(query)
                .topK(topK)
                .similarityThreshold(similarityThreshold)
                .build();

        List<Document> documents = vectorStore.similaritySearch(searchRequest);

        return validateResults(documents);
    }

    @Override
    public String getName() {
        return "VectorSimilarity(topK=" + topK + ",threshold=" + similarityThreshold + ")";
    }
}
