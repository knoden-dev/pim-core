package com.knoden.pim.events.module;

import com.knoden.pim.events.form.FormField;

import java.util.List;

/**
 * Static, per-module UI-shape metadata (panel title, options, capability flags, form fields,
 * default-view command) - what each business module's ContextHandler already exposes, packaged so
 * it can travel to a remote client that has no ContextHandler beans of its own (see
 * events.messages.ModuleDirectoryMessage).
 *
 * <p>{@code onOpenCommand} is {@link com.knoden.pim.events.ContextHandler#onOpenCommand()} carried
 * across the wire - the command the client auto-submits on switching into this app so it opens on
 * its default visualization. "" means none.
 *
 * <p>{@code keepsConversationOnSave} is
 * {@link com.knoden.pim.events.ContextHandler#keepsConversationOnSave()}; an older payload without
 * it reads as false, the behavior before the field existed. {@code saveLabel} and
 * {@code closeSkipsToNext} carry {@link com.knoden.pim.events.ContextHandler#saveLabel()} and
 * {@link com.knoden.pim.events.ContextHandler#closeSkipsToNext()} the same way: absent reads as
 * "SAVE" and false.
 */
public record ModuleDescriptor(
        String moduleId,
        String panelTitle,
        List<MenuOption> options,
        boolean hasConversationManager,
        boolean hasMarkdownRenderer,
        boolean hasStructuredForm,
        List<FormField> formFields,
        boolean autoSaveOnAppExit,
        Boolean keepsConversationOnSave,
        String onOpenCommand,
        String saveLabel,
        Boolean closeSkipsToNext) {

    /** Normalizes a null {@code onOpenCommand} (e.g. an older wire payload that predates the field)
     * to "" so callers can treat it as "no default view" without a null check, and a null
     * {@code keepsConversationOnSave} to false for the same reason (boxed only so that an absent
     * value can reach this constructor: the codec refuses a missing primitive), and likewise a
     * null or blank {@code saveLabel} to "SAVE" and a null {@code closeSkipsToNext} to false. */
    public ModuleDescriptor {
        onOpenCommand = onOpenCommand == null ? "" : onOpenCommand;
        keepsConversationOnSave = Boolean.TRUE.equals(keepsConversationOnSave);
        saveLabel = saveLabel == null || saveLabel.isBlank() ? "SAVE" : saveLabel;
        closeSkipsToNext = Boolean.TRUE.equals(closeSkipsToNext);
    }
}
