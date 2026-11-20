package com.knoden.pim.ai.vector;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SavedMemoryRecallTest {

    private final VectorStore vectorStore = mock(VectorStore.class);
    private final VectorStoreService store = mock(VectorStoreService.class);

    private SavedMemoryRecall recall(VectorStoreService available) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (available != null) {
            beans.addBean("vectorStoreService", available);
        }
        return new DefaultSavedMemoryRecall(beans.getBeanProvider(VectorStoreService.class), () -> "alice");
    }

    @Test
    void theProfilesClosestMemories_areLines_citedWhereTheyHaveOne_andCutShort() {
        when(store.getVectorStore()).thenReturn(vectorStore);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("a", "Contact: Dr. Okafor\n(dentist)", Map.of()),
                new Document("b", "x".repeat(BaseSavedMemoryRecall.MEMORY_CHARS * 2), Map.of()),
                new Document("c", "Rent is due on the 1st.", Map.of(MemoryDocument.FIELD_CITATION, "Lease, page 4",
                        MemoryDocument.FIELD_TYPE, "DOCUMENT_FILE")),
                new Document("d", "An uncited passage.", Map.of(MemoryDocument.FIELD_TYPE, "DOCUMENT_FILE"))));

        String lines = recall(store).closestTo("my dentist");

        assertThat(lines.split("\n")).hasSize(3);
        assertThat(lines).startsWith("- Contact: Dr. Okafor (dentist)\n- xxx")
                .contains("...\n- [Lease, page 4] Rent is due on the 1st.")
                .doesNotContain("uncited");
        ArgumentCaptor<SearchRequest> search = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(search.capture());
        assertThat(search.getValue().getFilterExpression().toString()).contains("alice").contains("MEMORY_MARKER");
    }

    @Test
    void noWords_orNoStore_orNothingFound_isEmpty() {
        assertThat(recall(null).closestTo("my dentist")).isEmpty();
        assertThat(recall(store).closestTo(" ")).isEmpty();
        verifyNoInteractions(vectorStore);

        when(store.getVectorStore()).thenReturn(vectorStore);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        assertThat(recall(store).closestTo("my dentist")).isEmpty();
    }
}
