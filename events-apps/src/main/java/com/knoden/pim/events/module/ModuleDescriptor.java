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
 * "SAVE" and false. {@code navLabel} is {@link com.knoden.pim.events.ContextHandler#navLabel()};
 * absent or blank reads as "", meaning the client derives the label from the module id.
 * {@code administration} is {@link com.knoden.pim.events.ContextHandler#administration()}: a settings
 * or administration page, which a client lists apart from the everyday apps (pimis); absent reads
 * as false.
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
        Boolean closeSkipsToNext,
        String navLabel,
        Boolean administration) {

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
        navLabel = navLabel == null ? "" : navLabel.strip();
        administration = Boolean.TRUE.equals(administration);
    }

    /** A descriptor of an everyday app (not {@code administration}): the shape before that field
     * existed, kept so existing callers compile unchanged. */
    public ModuleDescriptor(String moduleId, String panelTitle, List<MenuOption> options,
                            boolean hasConversationManager, boolean hasMarkdownRenderer,
                            boolean hasStructuredForm, List<FormField> formFields,
                            boolean autoSaveOnAppExit, Boolean keepsConversationOnSave,
                            String onOpenCommand, String saveLabel, Boolean closeSkipsToNext,
                            String navLabel) {
        this(moduleId, panelTitle, options, hasConversationManager, hasMarkdownRenderer,
                hasStructuredForm, formFields, autoSaveOnAppExit, keepsConversationOnSave,
                onOpenCommand, saveLabel, closeSkipsToNext, navLabel, false);
    }

    /** A descriptor without a nav label (the client derives it from the module id): the shape
     * before {@code navLabel} existed, kept so existing callers compile unchanged. */
    public ModuleDescriptor(String moduleId, String panelTitle, List<MenuOption> options,
                            boolean hasConversationManager, boolean hasMarkdownRenderer,
                            boolean hasStructuredForm, List<FormField> formFields,
                            boolean autoSaveOnAppExit, Boolean keepsConversationOnSave,
                            String onOpenCommand, String saveLabel, Boolean closeSkipsToNext) {
        this(moduleId, panelTitle, options, hasConversationManager, hasMarkdownRenderer,
                hasStructuredForm, formFields, autoSaveOnAppExit, keepsConversationOnSave,
                onOpenCommand, saveLabel, closeSkipsToNext, "");
    }
}
