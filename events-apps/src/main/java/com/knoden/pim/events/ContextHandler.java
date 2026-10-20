package com.knoden.pim.events;

import com.knoden.pim.events.form.FormField;
import com.knoden.pim.events.messages.EventMessage;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface ContextHandler {
    String getPanelTitle();
    List<String> getOptions();

    EventMessage buildSaveMessage(String payload);

    /** Linear-mode save with the conversationId in hand (the omni-box SAVE path always has it).
     * Defaults to the conversationId-less {@link #buildSaveMessage}; a linear app overrides this
     * when its save needs to correlate a follow-up - Notes uses it so storage can push a fresh
     * board right after the note lands. */
    default EventMessage buildSaveMessage(UUID conversationId, String payload) {
        return buildSaveMessage(payload);
    }

    // Plugin capability probes — Journal overrides these; all other contexts return defaults
    default boolean hasConversationManager() { return true; }
    default boolean hasMarkdownRenderer() { return false; }

    /** A command auto-submitted the instant this app becomes the active context, so the output
     * area opens on the app's <b>default visualization</b> - a view, a grid, a form - instead of a
     * bare "type something" prompt. Blank (the default) means no default view.
     * <p>
     * Routed through {@link #buildSubmitMessage} exactly like a command the user typed, so an app
     * renders its default view by handling this command the same way the menu / nav re-triggers it
     * (Calendar: {@code /show month}; Worklog: {@code /worklog}). An app can offer several
     * visualizations - this only names which one opens first. Surfaced through
     * {@link com.knoden.pim.events.module.ModuleDescriptor} so a remote client fires it too. */
    default String onOpenCommand() { return ""; }

    // Structured multi-field capture (e.g. Contacts' name/phones/emails/address/org/tags/notes)
    // — a capability probe like the two above. Most contexts capture fine through the single
    // free-text payload buildSaveMessage already takes; a context whose fields don't fit one line
    // declares a form instead, keyed by FormField#key.
    default boolean hasStructuredForm() { return false; }
    default List<FormField> getFormFields() { return List.of(); }
    default EventMessage buildFormSaveMessage(Map<String, String> fieldValues) {
        throw new UnsupportedOperationException();
    }

    /** The message to send when a form shown in the output area ({@code UiMessage.FormView}) is
     * submitted. Defaults to the same domain message {@link #buildFormSaveMessage} builds - right
     * for a form-as-command context (Calendar's "New Appointment", Contacts' "Add Contact"). A
     * context can override to route the submit <b>conversationally</b> instead - Worklog hands the
     * filled fields to its skill as one turn, so the skill saves the entry AND replies with a
     * comment/question, after which the omni box takes over again - which is why this variant,
     * unlike {@link #buildFormSaveMessage}, is given the conversationId. */
    default EventMessage buildFormSubmitMessage(UUID conversationId, Map<String, String> fieldValues) {
        return buildFormSaveMessage(fieldValues);
    }

    /** Maps an {@link #getOptions()} label to a literal command string to send on click (the UI
     * layer's MenuOption#command reads this), instead of submitting the label itself as free text
     * — e.g. Calendar's "View Day" -&gt; "/show day". Labels with no entry here fall back to being
     * submitted as free text, same as before this existed. */
    default Map<String, String> getOptionCommands() { return Map.of(); }

    /** Maps a parent {@link #getOptions()} label to an ordered list of child option labels,
     * rendered as a one-level submenu instead of the parent itself being directly actionable
     * (e.g. Mail's "Accounts" -&gt; Scan, configured account names). Each child label still resolves
     * through the same {@link #getOptionCommands()} map as any
     * top-level option; the parent gets no entry in either since clicking it only opens the
     * submenu. */
    default Map<String, List<String>> getOptionSubmenus() { return Map.of(); }

    // Default implementations mean linear modules don't have to write them
    default EventMessage buildSubmitMessage(UUID conversationId, String payload) {
        throw new UnsupportedOperationException();
    }
    default EventMessage buildClearMessage(UUID conversationId) {
        throw new UnsupportedOperationException();
    }
    default EventMessage buildCloseMessage(UUID conversationId) {
        throw new UnsupportedOperationException();
    }

    /** Whether {@link #buildCloseMessage} should also fire automatically when the whole app exits
     * mid-session (JavaFxUiService#handleExit), not just when the user explicitly clicks Save/Send.
     * True by default - for most conversational contexts (Diary, Notes), "close" doubling as "save
     * my in-progress draft rather than lose it" is exactly the right protection. Mail overrides this
     * to false: buildCloseMessage there models its deliberate Save/Send button, and the currently
     * displayed email is very often simply mid-review, not something the user has decided to keep -
     * auto-firing it on exit would silently archive whatever happened to be on screen (see
     * BaseMailEventService's own override for the live bug this fixes). */
    default boolean autoSaveOnAppExit() { return true; }

    /** Whether the conversation outlives {@link #buildCloseMessage}: false by default, so Save ends
     * it and the UI starts a new conversation id. Diary overrides this to true: its Save stores the
     * entry and then replies on the same conversation (the reflection that follows), a reply the UI
     * would otherwise drop as belonging to a conversation it has already left. A handler that says
     * true owns the conversation's lifetime and must not assume a fresh id after Save. */
    default boolean keepsConversationOnSave() { return false; }

    /** The text on the button that saves: shown on Save while a conversation waits for it, and in
     * linear mode (no conversation manager) on the button that sends what was typed, unless the
     * app has a structured form. "SAVE" by default; e.g. Notes says "SAVE ENTRY". */
    default String saveLabel() { return "SAVE"; }

    /** Whether Close moves on to the next item of a queue the app curates (emails, articles)
     * instead of ending the conversation: the button reads NEXT, and the UI clears only the
     * display, keeping the conversation id. False by default. */
    default boolean closeSkipsToNext() { return false; }

    /** The app's name in the navigation (its button, the More menu). Blank, the default, means the
     * UI derives it from the module id ("notes" reads "Notes"); an app whose name isn't a
     * capitalized word sets it, e.g. RSS says "RSS". */
    default String navLabel() { return ""; }

    /** Whether the module directory lists this app for the profile asking (it runs with that
     * profile bound): true by default. An app for some accounts only - the server's account
     * administration - says false for the others, so their navigation never shows it. Hiding is
     * presentation, not access control: the app's Messenger must still refuse the others' requests,
     * since a client can send any module's actions. */
    default boolean shownToCurrentProfile() { return true; }

    /** Whether this is an administration app (the server's account administration): the module
     * directory lists those after the everyday apps, so nobody lands on one by default. False by
     * default. */
    default boolean administration() { return false; }

    /** Whether the profile asking must see this app before any other (first-run setup, while it's
     * pending): the module directory lists it first, ahead of "ai", so a client opens on it.
     * Asked with that profile bound, like {@link #shownToCurrentProfile()}. False by default. */
    default boolean opensFirst() { return false; }
}