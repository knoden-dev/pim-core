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
        String onOpenCommand) {

    /** Normalizes a null {@code onOpenCommand} (e.g. an older wire payload that predates the field)
     * to "" so callers can treat it as "no default view" without a null check. */
    public ModuleDescriptor {
        onOpenCommand = onOpenCommand == null ? "" : onOpenCommand;
    }
}
