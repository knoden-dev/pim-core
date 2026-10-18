package com.knoden.pim.events.messages;

import java.util.Map;
import java.util.UUID;

/**
 * A Remote-mode client with no ContextHandler beans of its own (see events.module.ModuleDescriptor)
 * can't build the real domain EventMessage for an arbitrary loaded pimi - that requires business-
 * module code it deliberately doesn't have on its classpath. This carries the raw action instead
 * (moduleId + whatever ContextHandler#buildXxxMessage would have taken as input); the receiving
 * engine looks up the real ContextHandler for that moduleId and builds/dispatches the actual
 * message itself, exactly as if the action had been submitted locally. Mirrors the parameter shape
 * of each ContextHandler build method 1:1, just prefixed with moduleId - no correlationId needed,
 * since the eventual narration/response already flows back through the existing conversationId-
 * keyed UiMessage.Response plumbing, not through anything this message itself carries.
 */
public sealed interface ActionRelayMessage extends ClientRequest
        permits ActionRelayMessage.Save, ActionRelayMessage.SaveInConversation, ActionRelayMessage.FormSave,
        ActionRelayMessage.FormSubmit, ActionRelayMessage.AdHocFormSubmit, ActionRelayMessage.Submit,
        ActionRelayMessage.Clear, ActionRelayMessage.Close {

    record Save(String moduleId, String payload) implements ActionRelayMessage {}

    /** The linear-mode save with the conversation it was typed in, as a local UI makes it
     * ({@code ContextHandler#buildSaveMessage(UUID, String)}): an app that answers in that
     * conversation (Compliance) or correlates a follow-up (Notes) needs the id. A client that only
     * sends {@link Save} still gets the conversation-less save. */
    record SaveInConversation(String moduleId, UUID conversationId, String payload) implements ActionRelayMessage {}

    record FormSave(String moduleId, Map<String, String> fieldValues) implements ActionRelayMessage {}

    /** A structured form submitted in its conversation, as a local UI submits it
     * ({@code ContextHandler#buildFormSubmitMessage(UUID, Map)}): an app whose form edits an existing
     * record (Documents' Edit form) knows which one by the conversation. A client that only sends
     * {@link FormSave} still gets the conversation-less save. */
    record FormSubmit(String moduleId, UUID conversationId, Map<String, String> fieldValues) implements ActionRelayMessage {}

    /** The values of an {@link AppUiMessage.AdHocForm}, local and remote alike: the engine checks
     * them against the fields that form was made from (kept for this profile and conversation
     * only) and hands them to the app as the user's next turn ({@code buildSubmitMessage}). */
    record AdHocFormSubmit(String moduleId, UUID conversationId, UUID formId, Map<String, String> fieldValues)
            implements ActionRelayMessage {}

    record Submit(String moduleId, UUID conversationId, String payload) implements ActionRelayMessage {}

    record Clear(String moduleId, UUID conversationId) implements ActionRelayMessage {}

    record Close(String moduleId, UUID conversationId) implements ActionRelayMessage {}
}
