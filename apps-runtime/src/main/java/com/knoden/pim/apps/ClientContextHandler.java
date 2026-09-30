package com.knoden.pim.apps;

import com.knoden.pim.events.form.FormField;
import com.knoden.pim.events.messages.EventMessage;
import com.knoden.pim.events.module.ModuleDescriptor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side replacement for the server-only com.knoden.pim.events.ContextHandler: builds the
 * exact same EventMessage records each business module's ContextHandler already builds today
 * (confirmed trivial one-line wraps, no business logic in any of them), just without needing that
 * module's beans on the classpath - PimGateway.send(EventMessage) only ever needed the shared
 * record types from :events, never the business-module class that happened to own the wrapping
 * logic. Defaults match ContextHandler's own defaults, so unsupported actions per context behave
 * identically to today.
 */
public interface ClientContextHandler {

    ModuleDescriptor descriptor();

    default EventMessage buildSaveMessage(String payload) {
        throw new UnsupportedOperationException();
    }

    /** Mirrors com.knoden.pim.events.ContextHandler#buildSaveMessage(UUID, String). */
    default EventMessage buildSaveMessage(UUID conversationId, String payload) {
        return buildSaveMessage(payload);
    }

    default boolean hasStructuredForm() {
        return false;
    }

    default List<FormField> getFormFields() {
        return List.of();
    }

    default EventMessage buildFormSaveMessage(Map<String, String> fieldValues) {
        throw new UnsupportedOperationException();
    }

    /** Mirrors com.knoden.pim.events.ContextHandler#buildFormSubmitMessage - see its Javadoc.
     * Defaults to the conversationId-less form-save message. */
    default EventMessage buildFormSubmitMessage(UUID conversationId, Map<String, String> fieldValues) {
        return buildFormSaveMessage(fieldValues);
    }

    default EventMessage buildSubmitMessage(UUID conversationId, String payload) {
        throw new UnsupportedOperationException();
    }

    default EventMessage buildClearMessage(UUID conversationId) {
        throw new UnsupportedOperationException();
    }

    default EventMessage buildCloseMessage(UUID conversationId) {
        throw new UnsupportedOperationException();
    }

    /** Mirrors com.knoden.pim.events.ContextHandler#autoSaveOnAppExit - see its own Javadoc. */
    default boolean autoSaveOnAppExit() { return true; }

    /** Mirrors com.knoden.pim.events.ContextHandler#keepsConversationOnSave - see its own Javadoc. */
    default boolean keepsConversationOnSave() { return false; }
}
