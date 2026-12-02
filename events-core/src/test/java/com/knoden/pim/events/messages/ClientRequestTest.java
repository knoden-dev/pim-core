package com.knoden.pim.events.messages;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the headless edition's client allow-list. Widening it is a security decision: whatever
 * implements ClientRequest is reachable by anyone who can open a session.
 */
class ClientRequestTest {

    @Test
    void onlyUserRequestsAreClientSendable() {
        List<Class<?>> clientSendable = List.of(
                AiMessage.Submit.class, AiMessage.Clear.class, AiMessage.Close.class, AiMessage.Save.class);

        assertThat(clientSendable).allMatch(ClientRequest.class::isAssignableFrom);
    }

    @Test
    void serverSideFactsAndInternalCommandsAreNot() {
        List<Class<?>> internal = List.of(
                AiMessage.Summarize.class, AiMessage.ExtractResponse.class,
                AgentMessage.RunFinished.class,
                ClientSessionMessage.Started.class,
                ProfileMessage.Suspended.class, ProfileMessage.Resumed.class,
                ProfileMessage.Erase.class, ProfileMessage.Erased.class,
                ProfileMessage.Export.class, ProfileMessage.Exported.class,
                ProfileMessage.Import.class, ProfileMessage.Imported.class,
                StorageMessage.AiConversationSaveCommand.class,
                StorageMessage.AiConversationSaved.class, StorageMessage.AiConversationSaveFailed.class,
                UiMessage.Response.class, UiMessage.Notification.class, UiMessage.Activity.class);

        assertThat(internal).noneMatch(ClientRequest.class::isAssignableFrom);
    }
}
