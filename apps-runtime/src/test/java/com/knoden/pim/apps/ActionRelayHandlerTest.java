package com.knoden.pim.apps;

import com.knoden.pim.events.form.TextFormField;
import com.knoden.pim.events.messages.ActionRelayMessage;
import com.knoden.pim.events.messages.AppUiMessage;
import com.knoden.pim.events.messages.AiMessage;
import com.knoden.pim.events.messages.EventMessage;
import com.knoden.pim.events.messages.RequestRefused;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActionRelayHandlerTest {

    @Mock private ApplicationEventPublisher publisher;
    @Mock private Environment environment;
    @Mock private LiveModuleDirectory liveModuleDirectory;

    private ActionRelayHandler handler;

    @BeforeEach
    void setUp() {
        handler = new ActionRelayHandler(publisher, environment, liveModuleDirectory);
    }

    @Test
    void onFormSave_looksUpTheRealHandlerAndDispatchesWhatItBuilds() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(true);
        ClientContextHandler realHandler = mock(ClientContextHandler.class);
        Map<String, String> fieldValues = Map.of("name", "Jane Relay");
        // Any message the handler builds; upstream used the Contacts app's own, which isn't here.
        EventMessage built = new AiMessage.Save(UUID.randomUUID());
        when(liveModuleDirectory.findShown("contacts")).thenReturn(Optional.of(realHandler));
        when(realHandler.buildFormSaveMessage(fieldValues)).thenReturn(built);

        handler.onFormSave(new ActionRelayMessage.FormSave("contacts", fieldValues));

        verify(publisher).publishEvent(built);
    }

    @Test
    void onSubmit_looksUpTheRealHandlerAndDispatchesWhatItBuilds() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(true);
        ClientContextHandler realHandler = mock(ClientContextHandler.class);
        UUID conversationId = UUID.randomUUID();
        EventMessage built = mock(EventMessage.class);
        when(liveModuleDirectory.findShown("task")).thenReturn(Optional.of(realHandler));
        when(realHandler.buildSubmitMessage(conversationId, "buy milk")).thenReturn(built);

        handler.onSubmit(new ActionRelayMessage.Submit("task", conversationId, "buy milk"));

        verify(publisher).publishEvent(built);
    }

    // A linear app's save over a remote connection: built with the conversation it was typed in,
    // exactly as the local UI builds it - not the conversation-less overload.
    @Test
    void onSaveInConversation_buildsTheSaveWithItsConversation() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(true);
        ClientContextHandler realHandler = mock(ClientContextHandler.class);
        UUID conversationId = UUID.randomUUID();
        EventMessage built = mock(EventMessage.class);
        when(liveModuleDirectory.findShown("compliance")).thenReturn(Optional.of(realHandler));
        when(realHandler.buildSaveMessage(conversationId, "AC-7")).thenReturn(built);

        handler.onSaveInConversation(new ActionRelayMessage.SaveInConversation("compliance", conversationId, "AC-7"));

        verify(publisher).publishEvent(built);
        verify(realHandler, never()).buildSaveMessage("AC-7");
    }

    // An Edit form submitted over a remote connection: built with its conversation, as locally, so the
    // app knows which record the form edits - not the conversation-less save (a new record).
    @Test
    void onFormSubmit_buildsTheSubmitWithItsConversation() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(true);
        ClientContextHandler realHandler = mock(ClientContextHandler.class);
        UUID conversationId = UUID.randomUUID();
        Map<String, String> fieldValues = Map.of("title", "Lease");
        EventMessage built = mock(EventMessage.class);
        when(liveModuleDirectory.findShown("documents")).thenReturn(Optional.of(realHandler));
        when(realHandler.buildFormSubmitMessage(conversationId, fieldValues)).thenReturn(built);

        handler.onFormSubmit(new ActionRelayMessage.FormSubmit("documents", conversationId, fieldValues));

        verify(publisher).publishEvent(built);
        verify(realHandler, never()).buildFormSaveMessage(fieldValues);
    }

    // The browser has no copy of the field rules: the engine checks a remote submit and says why.
    @Test
    void onFormSubmit_withAFieldThatRefusesItsValue_rejectsItAndBuildsNothing() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(true);
        ClientContextHandler realHandler = mock(ClientContextHandler.class);
        UUID conversationId = UUID.randomUUID();
        Map<String, String> fieldValues = Map.of("text", "Their was a dog.");
        when(liveModuleDirectory.findShown("author")).thenReturn(Optional.of(realHandler));
        when(realHandler.getFormFields()).thenReturn(List.of(new TextFormField("heading", "Chapter title", true, false)));

        handler.onFormSubmit(new ActionRelayMessage.FormSubmit("author", conversationId, fieldValues));

        verify(publisher).publishEvent(new AppUiMessage.FormRejected(conversationId, "Chapter title is required"));
        verify(realHandler, never()).buildFormSubmitMessage(conversationId, fieldValues);
    }

    @Test
    void onFormSave_whenInactive_doesNothing() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(false);

        handler.onFormSave(new ActionRelayMessage.FormSave("contacts", Map.of()));

        verify(liveModuleDirectory, never()).get(anyString());
        verify(publisher, never()).publishEvent(org.mockito.ArgumentMatchers.any());
    }

    // A client can name any module id: one it was never shown (an administration page) gets
    // nothing relayed, and the refusal is broadcast for the server to audit.
    @Test
    void aModuleNotShownToTheProfile_getsNothingAndTheRefusalIsBroadcast() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(true);
        when(liveModuleDirectory.findShown("accounts")).thenReturn(Optional.empty());

        handler.onSubmit(new ActionRelayMessage.Submit("accounts", UUID.randomUUID(), "make me admin"));

        verify(publisher).publishEvent(new RequestRefused("apps", "an action for a page this profile isn't shown"));
        verify(liveModuleDirectory, never()).get(anyString());
    }
}
