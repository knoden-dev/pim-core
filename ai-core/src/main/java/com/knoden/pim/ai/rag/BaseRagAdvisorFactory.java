package com.knoden.pim.ai.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.util.Assert;

/**
 * Base implementation of RagAdvisorFactory providing common functionality.
 *
 * <p>Provides validation and common patterns for creating RAG advisors.
 * Subclasses implement specific advisor creation logic for different Spring AI advisor types.
 */
public abstract class BaseRagAdvisorFactory implements RagAdvisorFactory {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    @Override
    public Advisor createQuestionAnswerAdvisor(VectorStore vectorStore) {
        return createQuestionAnswerAdvisor(vectorStore, RagAdvisorConfig.defaults());
    }

    @Override
    public Advisor createQuestionAnswerAdvisor(VectorStore vectorStore, RagAdvisorConfig config) {
        Assert.notNull(vectorStore, "VectorStore must not be null");
        Assert.notNull(config, "RagAdvisorConfig must not be null");

        log.debug("Creating QuestionAnswerAdvisor with topK={}, threshold={}",
                config.topK(), config.similarityThreshold());

        return doCreateQuestionAnswerAdvisor(vectorStore, config);
    }

    @Override
    public Advisor createRetrievalAugmentationAdvisor(DocumentRetriever documentRetriever) {
        return createRetrievalAugmentationAdvisor(documentRetriever, RagAdvisorConfig.defaults());
    }

    @Override
    public Advisor createRetrievalAugmentationAdvisor(DocumentRetriever documentRetriever, RagAdvisorConfig config) {
        Assert.notNull(documentRetriever, "DocumentRetriever must not be null");
        Assert.notNull(config, "RagAdvisorConfig must not be null");

        log.debug("Creating RetrievalAugmentationAdvisor with topK={}, threshold={}",
                config.topK(), config.similarityThreshold());

        return doCreateRetrievalAugmentationAdvisor(documentRetriever, config);
    }

    @Override
    public Advisor createCustomAdvisor(RetrieverStrategy retrieverStrategy, RagAdvisorConfig config) {
        Assert.notNull(retrieverStrategy, "RetrieverStrategy must not be null");
        Assert.notNull(config, "RagAdvisorConfig must not be null");

        log.debug("Creating custom advisor with retriever strategy: {}",
                retrieverStrategy.getClass().getSimpleName());

        return doCreateCustomAdvisor(retrieverStrategy, config);
    }

    /**
     * Template method for creating QuestionAnswerAdvisor.
     * Subclasses implement the actual creation logic.
     *
     * @param vectorStore the vector store
     * @param config      the configuration
     * @return configured advisor
     */
    protected abstract Advisor doCreateQuestionAnswerAdvisor(VectorStore vectorStore, RagAdvisorConfig config);

    /**
     * Template method for creating RetrievalAugmentationAdvisor.
     * Subclasses implement the actual creation logic.
     *
     * @param documentRetriever the document retriever
     * @param config            the configuration
     * @return configured advisor
     */
    protected abstract Advisor doCreateRetrievalAugmentationAdvisor(DocumentRetriever documentRetriever, RagAdvisorConfig config);

    /**
     * Template method for creating custom advisor.
     * Subclasses implement the actual creation logic.
     *
     * @param retrieverStrategy the retriever strategy
     * @param config            the configuration
     * @return configured advisor
     */
    protected abstract Advisor doCreateCustomAdvisor(RetrieverStrategy retrieverStrategy, RagAdvisorConfig config);

    /**
     * Validates configuration parameters.
     *
     * @param config the configuration to validate
     * @throws IllegalArgumentException if configuration is invalid
     */
    protected void validateConfig(RagAdvisorConfig config) {
        Assert.notNull(config, "Config must not be null");

        if (config.topK() != null && config.topK() <= 0) {
            throw new IllegalArgumentException("topK must be positive");
        }

        if (config.similarityThreshold() != null &&
                (config.similarityThreshold() < 0.0 || config.similarityThreshold() > 1.0)) {
            throw new IllegalArgumentException("similarityThreshold must be between 0.0 and 1.0");
        }
    }
}
