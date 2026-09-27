package com.knoden.pim.ai.rag;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Default implementation of RagService using Spring AI components.
 *
 * <p>Provides complete RAG functionality using:
 * <ul>
 *   <li>{@link EmbeddingModel} for generating embeddings</li>
 *   <li>{@link VectorStore} for storing and retrieving documents</li>
 *   <li>{@link ChatModel} for generating responses</li>
 *   <li>{@link RagAdvisorFactory} for creating RAG advisors</li>
 * </ul>
 *
 * <p><b>Features:</b>
 * <ul>
 *   <li>Document embedding generation</li>
 *   <li>Vector similarity search</li>
 *   <li>Context-aware response generation</li>
 *   <li>Document lifecycle management</li>
 * </ul>
 */
@Service
public class DefaultRagService extends BaseRagService {

    private final EmbeddingModel embeddingModel;
    private final VectorStore vectorStore;
    private final ChatModel chatModel;
    private final RagAdvisorFactory ragAdvisorFactory;

    public DefaultRagService(
            EmbeddingModel embeddingModel,
            @Qualifier("pimVectorStore") VectorStore vectorStore,
            ChatModel chatModel,
            RagAdvisorFactory ragAdvisorFactory,
            ProcessingStats stats
    ) {
        super(stats);

        Assert.notNull(embeddingModel, "EmbeddingModel must not be null");
        Assert.notNull(vectorStore, "VectorStore must not be null");
        Assert.notNull(chatModel, "ChatModel must not be null");
        Assert.notNull(ragAdvisorFactory, "RagAdvisorFactory must not be null");

        this.embeddingModel = embeddingModel;
        this.vectorStore = vectorStore;
        this.chatModel = chatModel;
        this.ragAdvisorFactory = ragAdvisorFactory;
    }

    @Override
    protected float[] doProcessDocument(Document document) {
        // Generate embedding - embed returns float[] in Spring AI 1.1.2
        assert document.getText() != null;
        float[] embedding = embeddingModel.embed(document.getText());

        // Store in vector store (vector store handles embedding generation internally)
        vectorStore.add(List.of(document));

        return embedding;
    }

    @Override
    protected List<float[]> doProcessDocuments(List<Document> documents) {
        // Generate embeddings once
        List<float[]> embeddings = documents.stream()
                .map(doc -> {
                    assert doc.getText() != null;
                    return embeddingModel.embed(doc.getText());
                })
                .collect(Collectors.toList());

        // Store all in vector store (it will use its own embedding model,
        // but we return our pre-generated embeddings to avoid duplicate work at caller level)
        vectorStore.add(documents);

        return embeddings;
    }

    @Override
    protected String doQuery(String question, Map<String, Object> context) {
        // Create RAG advisor
        var ragAdvisor = ragAdvisorFactory.createQuestionAnswerAdvisor(vectorStore);

        // Build chat client with RAG advisor
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(ragAdvisor)
                .build();

        // Execute query
        return chatClient.prompt()
                .user(question)
                .call()
                .content();

    }

    @Override
    protected List<Document> doFindSimilar(String queryText, int maxResults) {
        SearchRequest searchRequest = SearchRequest.builder()
                .query(queryText)
                .topK(maxResults)
                .build();

        return vectorStore.similaritySearch(searchRequest);
    }

    @Override
    protected boolean doRemoveDocument(String documentId) {
        try {
            // In Spring AI 1.1.2, delete() returns void
            vectorStore.delete(List.of(documentId));
            return true;
        } catch (Exception e) {
            log.error("Failed to delete document from vector store", e);
            return false;
        }
    }

    @Override
    protected List<Float> doUpdateDocument(String documentId, Document newContent) {
        // Remove old document
        doRemoveDocument(documentId);

        // Create new document with the same ID using builder pattern
        Document updatedDoc = Document.builder()
                .id(documentId)
                .text(newContent.getText())
                .metadata(newContent.getMetadata())
                .build();

        // Process as new document
        float[] embedding = doProcessDocument(updatedDoc);

        // Convert to List<Float>
        return toFloatList(embedding);
    }

    @Override
    protected Optional<List<Float>> doGetEmbedding(String documentId) {
        // Search for the document by ID
        SearchRequest searchRequest = SearchRequest.builder()
                .query(documentId)
                .topK(1)
                .build();

        List<Document> results = vectorStore.similaritySearch(searchRequest);

        if (results.isEmpty()) {
            return Optional.empty();
        }

        Document doc = results.getFirst();
        if (doc.getId().equals(documentId)) {
            // Generate fresh embedding for this document - returns float[] in 1.1.2
            assert doc.getText() != null;
            float[] embedding = embeddingModel.embed(doc.getText());
            return Optional.of(toFloatList(embedding));
        }

        return Optional.empty();
    }

    @Override
    public boolean isAvailable() {
        try {
            return embeddingModel != null &&
                    vectorStore != null &&
                    chatModel != null;
        } catch (Exception e) {
            log.error("Error checking service availability", e);
            return false;
        }
    }

    /**
     * Converts float array to List<Float>.
     */
    private List<Float> toFloatList(float[] embedding) {
        List<Float> result = new java.util.ArrayList<>(embedding.length);
        for (float v : embedding) {
            result.add(v);
        }
        return result;
    }
}
