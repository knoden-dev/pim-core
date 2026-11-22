package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
}
