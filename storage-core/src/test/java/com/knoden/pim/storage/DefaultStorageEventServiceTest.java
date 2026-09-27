package com.knoden.pim.storage;

import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.storage.database.entity.ConversationRecord;
import com.knoden.pim.storage.database.repository.ConversationRepository;
import com.knoden.pim.storage.file.ConversationMarkdownGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DefaultStorageEventServiceTest {

    @Mock private ApplicationEventPublisher publisher;
    @Mock private Environment environment;
    @Mock private ConversationRepository conversationRepository;
    @Mock private ConversationMarkdownGenerator markdownGenerator;

    private DefaultStorageEventService service;

    @BeforeEach
    void setUp() {
        service = new DefaultStorageEventService(
                publisher, environment, conversationRepository, markdownGenerator);
    }

    @Test
    void constructor_ShouldInitializeAllDependencies() {
        assertThat(service).isNotNull();
        assertThat(service.getApplicationEventPublisher()).isEqualTo(publisher);
        assertThat(service.getEnvironment()).isEqualTo(environment);
    }

    @Test
    void getId_ShouldReturnStorage() {
        assertThat(service.getId()).isEqualTo("storage");
    }

    @Test
    void isActive_WhenPropertyIsTrue_ShouldReturnTrue() {
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        assertThat(service.isActive()).isTrue();
    }

    @Test
    void isActive_WhenPropertyIsFalse_ShouldReturnFalse() {
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(false);
        assertThat(service.isActive()).isFalse();
    }

    @Test
    void isActive_WhenEnvironmentIsNull_ShouldReturnTrue() {
        DefaultStorageEventService serviceWithoutEnv = new DefaultStorageEventService(
                publisher, null, conversationRepository, markdownGenerator);
        assertThat(serviceWithoutEnv.isActive()).isTrue();
    }

    @Test
    void onAiConversationSave_persistsMessagesAndGeneratedMarkdown() {
        UUID conversationId = UUID.randomUUID();
        String messagesJson = "[{\"role\":\"user\",\"content\":\"hello\"}]";
        when(environment.getProperty("pim.storage.active", Boolean.class, true)).thenReturn(true);
        when(markdownGenerator.generateMarkdown(eq(messagesJson), anyMap())).thenReturn("# hello");

        service.onAiConversationSave(new StorageMessage.AiConversationSaveCommand(conversationId, "ai", messagesJson));

        ArgumentCaptor<ConversationRecord> saved = ArgumentCaptor.forClass(ConversationRecord.class);
        verify(conversationRepository).save(saved.capture());
        assertThat(saved.getValue().getConversationId()).isEqualTo(conversationId);
        assertThat(saved.getValue().getMessages()).isEqualTo(messagesJson);
        assertThat(saved.getValue().getJournalMarkdown()).isEqualTo("# hello");
        assertThat(saved.getValue().getContext()).isEqualTo("ai");
    }
}
