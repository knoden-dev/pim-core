package com.knoden.pim.ai.rag;

import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.ai.vectorstore.VectorStore;

/**
 * Factory interface for creating RAG advisors.
 *
 * <p>Creates Spring AI advisor instances for Retrieval-Augmented Generation (RAG) patterns.
 * Supports both {@code QuestionAnswerAdvisor} and {@code RetrievalAugmentationAdvisor}.
 *
 * <p><b>Advisor Types:</b>
 * <ul>
 *   <li>{@code QuestionAnswerAdvisor} — Simple RAG with automatic context retrieval</li>
 *   <li>{@code RetrievalAugmentationAdvisor} — Advanced modular RAG with customizable pipeline</li>
 * </ul>
 *
 * <p><b>Usage:</b>
 * <pre>{@code
 * Advisor ragAdvisor = ragAdvisorFactory.createQuestionAnswerAdvisor(vectorStore);
 * ChatClient client = ChatClient.builder(chatModel)
 *     .defaultAdvisors(ragAdvisor)
 *     .build();
 * }</pre>
 */
public interface RagAdvisorFactory {

    /**
     * Creates a QuestionAnswerAdvisor for simple RAG operations.
     *
     * @param vectorStore the vector store to search for relevant documents
     * @return configured QuestionAnswerAdvisor
     */
    Advisor createQuestionAnswerAdvisor(VectorStore vectorStore);

    /**
     * Creates a QuestionAnswerAdvisor with custom configuration.
     *
     * @param vectorStore the vector store to search for relevant documents
     * @param config      RAG advisor configuration
     * @return configured QuestionAnswerAdvisor
     */
    Advisor createQuestionAnswerAdvisor(VectorStore vectorStore, RagAdvisorConfig config);

    /**
     * Creates a RetrievalAugmentationAdvisor for advanced RAG operations.
     *
     * @param documentRetriever the document retriever strategy
     * @return configured RetrievalAugmentationAdvisor
     */
    Advisor createRetrievalAugmentationAdvisor(DocumentRetriever documentRetriever);

    /**
     * Creates a RetrievalAugmentationAdvisor with custom configuration.
     *
     * @param documentRetriever the document retriever strategy
     * @param config            RAG advisor configuration
     * @return configured RetrievalAugmentationAdvisor
     */
    Advisor createRetrievalAugmentationAdvisor(DocumentRetriever documentRetriever, RagAdvisorConfig config);

    /**
     * Creates a custom advisor with both retrieval and augmentation strategies.
     *
     * @param retrieverStrategy the strategy for retrieving documents
     * @param config            RAG advisor configuration
     * @return configured custom advisor
     */
    Advisor createCustomAdvisor(RetrieverStrategy retrieverStrategy, RagAdvisorConfig config);

    /**
     * Configuration for RAG advisors.
     *
     * @param topK number of documents to retrieve (top K)
     * @param similarityThreshold minimum similarity threshold for document retrieval (0.0 to 1.0)
     * @param systemTextTemplate system text template for RAG context injection
     * @param userTextTemplate user text template for RAG queries
     * @param includeMetadata whether to include document metadata in context
     * @param order order in which the advisor should be executed
     */
    record RagAdvisorConfig(
            Integer topK,
            Double similarityThreshold,
            String systemTextTemplate,
            String userTextTemplate,
            Boolean includeMetadata,
            Integer order
    ) {
        /**
         * Default configuration with sensible defaults.
         */
        public static RagAdvisorConfig defaults() {
            return new RagAdvisorConfig(
                    5,
                    0.7,
                    null,
                    null,
                    true,
                    0
            );
        }

        /**
         * Configuration for high-precision retrieval.
         */
        public static RagAdvisorConfig highPrecision() {
            return new RagAdvisorConfig(
                    3,
                    0.85,
                    null,
                    null,
                    true,
                    0
            );
        }

        /**
         * Configuration for broad retrieval.
         */
        public static RagAdvisorConfig broadRetrieval() {
            return new RagAdvisorConfig(
                    10,
                    0.5,
                    null,
                    null,
                    true,
                    0
            );
        }

        /**
         * Custom configuration builder.
         */
        public static RagAdvisorConfig custom(int topK, double threshold) {
            return new RagAdvisorConfig(topK, threshold, null, null, true, 0);
        }
    }
}
