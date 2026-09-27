package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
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
}
