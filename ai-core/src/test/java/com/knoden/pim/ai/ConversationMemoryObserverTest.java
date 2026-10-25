package com.knoden.pim.ai;

import com.knoden.pim.events.ConversationSaveObserver;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.net.ConnectException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ConversationMemoryObserverTest {

    private final AiService aiService = mock(AiService.class);
    private final ConversationMemoryObserver observer = new ConversationMemoryObserver(aiService,
            new MockEnvironment().withProperty("pim.ai.unreachable-reply", "Ollama isn't running."));
    private final UUID conversationId = UUID.randomUUID();

    @Test
    void aSavedAssistantConversationIsCommittedToRecallMemory() {
        observer.saved(UUID.randomUUID(), conversationId, "ai_chat");

        verify(aiService).persistMemoryProfile(conversationId);
    }

    @Test
    void anotherKindOfConversationIsLeftAlone() {
        observer.saved(UUID.randomUUID(), conversationId, "journal");

        verify(aiService, never()).persistMemoryProfile(any());
    }

    // The storage module's transaction then rolls back: no record without its memory, nor the reverse.
    @Test
    void aFailedMemoryWriteFailsTheSave() {
        doThrow(new IllegalStateException("embedding failed")).when(aiService).persistMemoryProfile(conversationId);

        assertThatThrownBy(() -> observer.saved(UUID.randomUUID(), conversationId, "ai_chat"))
                .hasMessage("embedding failed");
    }

    // The follow-up then carries the edition's unreachable reply instead of "something went wrong".
    @Test
    void anUnreachableEngineFailsTheSaveWithTheUnreachableReply() {
        doThrow(new IllegalStateException(new ConnectException("Connection refused")))
                .when(aiService).persistMemoryProfile(conversationId);

        assertThatThrownBy(() -> observer.saved(UUID.randomUUID(), conversationId, "ai_chat"))
                .isInstanceOfSatisfying(ConversationSaveObserver.SaveFailure.class,
                        failure -> assertThat(failure.reason()).isEqualTo("Ollama isn't running."));
    }
}
