package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class DefaultVectorStoreServiceTest {

    private VectorStore vectorStore;
    private DefaultVectorStoreService service;

    @BeforeEach
    void setUp() {
        vectorStore = mock(VectorStore.class);
        service = new DefaultVectorStoreService(vectorStore, () -> "testprofile");
    }

    @Test
    void getVectorStore_ReturnsTheInjectedBean() {
        assertSame(vectorStore, service.getVectorStore());
    }

    @Test
    void save_IsANoOp_PersistenceIsHandledByPostgresOnWrite() {
        assertDoesNotThrow(service::save);
        verifyNoInteractions(vectorStore);
    }

    @Test
    void load_IsANoOp_PersistenceIsHandledByPostgresOnWrite() {
        assertDoesNotThrow(service::load);
        verifyNoInteractions(vectorStore);
    }

    // All profiles share one store: a search without the profile filter, or one keyed by a
    // client-chosen conversation id alone, would return other people's memories.
    @Test
    void everySearchDeleteAndCount_isLimitedToTheCurrentProfile() {
        UUID conversation = UUID.randomUUID();

        service.search("q", 3, 0.5);
        service.searchByConversation(conversation, "q", 3);
        service.deleteByConversation(conversation);
        service.hasMemory();
        service.size();

        ArgumentCaptor<SearchRequest> requests = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore, atLeastOnce()).similaritySearch(requests.capture());
        assertThat(requests.getAllValues()).hasSize(5).allSatisfy(r -> {
            assertThat(r.getFilterExpression()).isNotNull();
            assertThat(r.getFilterExpression().toString())
                    .contains(MemoryDocument.FIELD_USER_ID).contains("testprofile");
        });
        verify(vectorStore, never()).delete(anyList());
    }

    // Saving a chat again replaces its memory instead of adding a second, overlapping transcript.
    @Test
    void storingTheSameConversationAgain_usesTheSameDocumentIdPerProfile() {
        UUID conversation = UUID.randomUUID();
        DefaultVectorStoreService other = new DefaultVectorStoreService(vectorStore, () -> "otherprofile");

        service.storeConversation(conversation, "User: one");
        service.storeConversation(conversation, "User: one\nUser: two");
        other.storeConversation(conversation, "User: theirs");

        @SuppressWarnings("unchecked") // Mockito's captor of a generic List
        ArgumentCaptor<List<org.springframework.ai.document.Document>> added = ArgumentCaptor.forClass(List.class);
        verify(vectorStore, times(3)).add(added.capture());
        List<String> ids = added.getAllValues().stream().map(docs -> docs.get(0).getId()).toList();
        assertThat(ids.get(0)).isEqualTo(ids.get(1));
        assertThat(ids.get(2)).isNotEqualTo(ids.get(0));
    }

    // One filter delete, limited to the current profile: never anyone else's memories.
    @Test
    void deleteAll_deletesByTheCurrentProfilesFilter() {
        service.deleteAll();

        ArgumentCaptor<org.springframework.ai.vectorstore.filter.Filter.Expression> filter =
                ArgumentCaptor.forClass(org.springframework.ai.vectorstore.filter.Filter.Expression.class);
        verify(vectorStore).delete(filter.capture());
        assertThat(filter.getValue()).isEqualTo(new org.springframework.ai.vectorstore.filter.FilterExpressionBuilder()
                .eq(MemoryDocument.FIELD_USER_ID, "testprofile").build());
    }
}
