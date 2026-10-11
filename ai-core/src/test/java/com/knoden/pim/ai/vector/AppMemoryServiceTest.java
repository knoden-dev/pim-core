package com.knoden.pim.ai.vector;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AppMemoryServiceTest {

    private final AtomicReference<String> profile = new AtomicReference<>("alice");
    private final VectorStoreService store = mock(VectorStoreService.class);

    private AppMemoryService service(VectorStoreService available) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (available != null) {
            beans.addBean("vectorStoreService", available);
        }
        return new DefaultAppMemoryService(beans.getBeanProvider(VectorStoreService.class), () -> {
            String id = profile.get();
            if (id == null) throw new IllegalStateException("no profile");
            return id;
        });
    }

    @Test
    void rememberingAgain_replacesTheRecord_andForgetNamesTheSameDocument() {
        AppMemoryService memory = service(store);

        memory.remember("diary", "entry-1", "A walk by the river.");
        memory.remember("diary", "entry-1", "A long walk by the river.");
        memory.forget("diary", List.of("entry-1"));

        ArgumentCaptor<MemoryDocument> stored = ArgumentCaptor.forClass(MemoryDocument.class);
        verify(store, times(2)).store(stored.capture());
        MemoryDocument first = stored.getAllValues().getFirst();
        MemoryDocument second = stored.getAllValues().getLast();
        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(second.getType()).isEqualTo(MemoryDocument.MemoryType.APP_RECORD);
        assertThat(second.getSource()).isEqualTo("diary");
        assertThat(second.getText()).isEqualTo("A long walk by the river.");
        verify(store).delete(first.getId());
    }

    // No shared buckets: the same app and key under another profile is another document.
    @Test
    void anotherProfile_namesAnotherDocument_andNoProfileKeepsNothing() {
        AppMemoryService memory = service(store);
        memory.remember("diary", "entry-1", "Alice's.");
        profile.set("bob");
        memory.remember("diary", "entry-1", "Bob's.");

        ArgumentCaptor<MemoryDocument> stored = ArgumentCaptor.forClass(MemoryDocument.class);
        verify(store, times(2)).store(stored.capture());
        assertThat(stored.getAllValues().getFirst().getId()).isNotEqualTo(stored.getAllValues().getLast().getId());

        profile.set(null);
        assertThatThrownBy(() -> memory.remember("diary", "entry-1", "Nobody's.")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutAVectorStore_orText_nothingIsKept() {
        service(null).remember("diary", "entry-1", "Text.");
        service(null).forget("diary", List.of("entry-1"));

        service(store).remember("diary", "entry-1", " ");
        verifyNoInteractions(store);
    }
}
