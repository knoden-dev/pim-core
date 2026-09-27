package com.knoden.pim.ai.rag;

import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

/**
 * Default implementation of RagAdvisorFactory using Spring AI advisors.
 *
 * <p>Creates {@link QuestionAnswerAdvisor} and {@link RetrievalAugmentationAdvisor}
 * instances configured with the provided vector stores and document retrievers.
 *
 * <p><b>Features:</b>
 * <ul>
 *   <li>QuestionAnswerAdvisor for simple RAG flows</li>
 *   <li>RetrievalAugmentationAdvisor for advanced modular RAG</li>
 *   <li>Configurable similarity thresholds and top-K retrieval</li>
 *   <li>Support for custom document retriever strategies</li>
 * </ul>
 */
@Component
public class DefaultRagAdvisorFactory extends BaseRagAdvisorFactory {

    @Override
    protected Advisor doCreateQuestionAnswerAdvisor(VectorStore vectorStore, RagAdvisorConfig config) {
        validateConfig(config);

        // In Spring AI 1.1.2, builder requires vectorStore as parameter
        var builder = QuestionAnswerAdvisor.builder(vectorStore);

        // Configure search request with topK and similarity threshold
        if (config.topK() != null || config.similarityThreshold() != null) {
            var searchRequestBuilder = SearchRequest.builder();

            if (config.topK() != null) {
                searchRequestBuilder.topK(config.topK());
            }

            if (config.similarityThreshold() != null) {
                searchRequestBuilder.similarityThreshold(config.similarityThreshold());
            }

            builder.searchRequest(searchRequestBuilder.build());
        }

        // Configure order if provided
        if (config.order() != null) {
            builder.order(config.order());
        }

        var advisor = builder.build();

        log.info("Created QuestionAnswerAdvisor with topK={}, threshold={}",
                config.topK(), config.similarityThreshold());

        return advisor;
    }

    @Override
    protected Advisor doCreateRetrievalAugmentationAdvisor(DocumentRetriever documentRetriever, RagAdvisorConfig config) {
        validateConfig(config);

        var builder = RetrievalAugmentationAdvisor.builder()
                .documentRetriever(documentRetriever);

        // Configure order if provided
        if (config.order() != null) {
            builder.order(config.order());
        }

        var advisor = builder.build();

        log.info("Created RetrievalAugmentationAdvisor with retriever: {}",
                documentRetriever.getClass().getSimpleName());

        return advisor;
    }

    @Override
    protected Advisor doCreateCustomAdvisor(RetrieverStrategy retrieverStrategy, RagAdvisorConfig config) {
        validateConfig(config);

        // Convert RetrieverStrategy to DocumentRetriever
        // In Spring AI 1.1.2, DocumentRetriever.retrieve accepts Query object
        DocumentRetriever documentRetriever = query -> retrieverStrategy.retrieve(query.text());

        return doCreateRetrievalAugmentationAdvisor(documentRetriever, config);
    }
}
