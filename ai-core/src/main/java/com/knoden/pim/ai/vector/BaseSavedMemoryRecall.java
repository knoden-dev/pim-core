package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Searches the acting profile's memories in the vector store, filtered by profile explicitly (the
 * store is shared by every profile; see {@link MemoryDocument#FIELD_USER_ID}), leaving catch-up
 * markers out, and a document passage without its citation, as general chat's recall does. Never
 * logs the words or what was found: they are the user's content.
 */
public abstract class BaseSavedMemoryRecall implements SavedMemoryRecall {

    /** How many memories a skill is given at most: a few, so they don't crowd its own instructions. */
    static final int LIMIT = 3;
    /** How much of one memory a skill is given. */
    static final int MEMORY_CHARS = 300;
    /** As close as general chat's recall asks (see DefaultAiOrchestrationService.MEMORY_SIMILARITY_THRESHOLD). */
    static final double SIMILARITY_THRESHOLD = 0.55;

    private final ObjectProvider<VectorStoreService> vectorStoreService;
    private final CurrentProfile currentProfile;

    protected BaseSavedMemoryRecall(ObjectProvider<VectorStoreService> vectorStoreService, CurrentProfile currentProfile) {
        this.vectorStoreService = vectorStoreService;
        this.currentProfile = currentProfile;
    }

    @Override
    public String closestTo(String words) {
        VectorStoreService service = vectorStoreService.getIfAvailable();
        if (service == null || service.getVectorStore() == null || words == null || words.isBlank()) {
            return "";
        }
        FilterExpressionBuilder filter = new FilterExpressionBuilder();
        List<Document> found = service.getVectorStore().similaritySearch(SearchRequest.builder()
                .query(words)
                .topK(LIMIT)
                .similarityThreshold(SIMILARITY_THRESHOLD)
                .filterExpression(filter.and(
                        filter.eq(MemoryDocument.FIELD_USER_ID, MemoryOwner.of(currentProfile)),
                        filter.ne(MemoryDocument.FIELD_TYPE, MemoryDocument.MemoryType.MEMORY_MARKER.name())).build())
                .build());
        if (found == null) {
            return "";
        }
        return found.stream()
                .filter(memory -> memory.getText() != null && !memory.getText().isBlank())
                .filter(memory -> citation(memory) != null
                        || !MemoryDocument.MemoryType.DOCUMENT_FILE.name().equals(memory.getMetadata().get(MemoryDocument.FIELD_TYPE)))
                .limit(LIMIT)
                .map(BaseSavedMemoryRecall::line)
                .collect(Collectors.joining("\n"));
    }

    private static String line(Document memory) {
        String text = memory.getText().strip().replaceAll("\\s+", " ");
        if (text.length() > MEMORY_CHARS) {
            text = text.substring(0, MEMORY_CHARS).strip() + "...";
        }
        String citation = citation(memory);
        return "- " + (citation == null ? text : "[" + citation + "] " + text);
    }

    private static String citation(Document memory) {
        Object citation = memory.getMetadata().get(MemoryDocument.FIELD_CITATION);
        return citation instanceof String text && !text.isBlank() ? text : null;
    }
}
