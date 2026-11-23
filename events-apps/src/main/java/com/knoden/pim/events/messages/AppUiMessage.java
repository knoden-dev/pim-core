package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * The UI edition's rich replies: HTML, cards, views, forms and files for the output area. Ported from
 * upstream PIM's {@code UiMessage}, where these sat beside the plain-text replies; they are a separate
 * family here so the headless kernel's {@link UiMessage} can only ever carry plain text. Only editions
 * that render HTML (and therefore depend on pim-events-apps) can emit or receive them.
 * <p>
 * Every {@code html} here is rendered as HTML by the UI, so whoever builds one is responsible for
 * escaping anything untrusted in it (see {@code view.OutputAreaHtml}).
 */
public interface AppUiMessage extends UiMessage {

    /**
     * Any Module -> UI: a reply whose content is deliberately HTML, rendered as-is - Mail's email
     * cards and RSS's article views. The producer owns its safety: every untrusted value spliced
     * into {@code html} must already be escaped ({@code events.view.OutputAreaHtml#escape}), since
     * the output area's WebView exposes the {@code window.pim} command bridge. Everything else is
     * a plain-text {@link UiMessage.Response}. Same {@code isPimSpeaking} meaning as {@link UiMessage.Response}.
     */
    record HtmlResponse(UUID conversationId, String html, boolean isPimSpeaking) implements AppUiMessage {}

    /** {@link UiMessage.Notification}'s HTML counterpart, rendered as-is - e.g. an Obra/Facilitator session
     * card. Same producer-owns-escaping rule as {@link HtmlResponse}; a plain {@link UiMessage.Notification}
     * (whose text is escaped by the UI, like {@link UiMessage.Response}) is the default. */
    record HtmlNotification(String html) implements AppUiMessage {}

    /**
     * Any Module -> UI: update one already-rendered element in the output area in place, keyed by
     * an {@code id} that element's own markup was rendered with, rather than appending a new turn
     * the way {@link UiMessage.Activity}/{@link UiMessage.Notification} always do. Exists for content whose final
     * piece can legitimately arrive after the element it belongs to was first shown (e.g. mail's
     * AI summary racing the model's one-time cold load - see comm's
     * BaseMailConversationService#openSessionAndPresent's own Javadoc) - CLAUDE.md's "Output Area
     * vs Dialogs" section calls for extending the output area's content model for exactly this
     * kind of non-blocking, updatable display need rather than defaulting every new requirement to
     * narration.
     */
    record CardUpdate(String elementId, String html) implements AppUiMessage {}

    /**
     * Any Module -> UI: replace the whole output area with this HTML, rather than appending a
     * turn ({@link UiMessage.Response}/{@link UiMessage.Notification}) or patching one element ({@link CardUpdate}).
     * For a module rendering a full-surface, self-contained view of its own data - Calendar's
     * month/week/year grids in particular - which is content to look at, not a line in a
     * conversation, and which each navigation action re-renders in place rather than stacking.
     * conversationId is matched against the active session the same way {@link UiMessage.Response} is, so a
     * stale background render can't clobber a view the user has since switched away from.
     */
    record ViewContent(UUID conversationId, String html) implements AppUiMessage {}

    /**
     * Any Module -&gt; UI: a {@link ViewContent} showing one item of a queue the app steps through
     * (an article, an email), which the user can act on at once: the input row offers the app's
     * save and next buttons straight away, as it does after a conversation reply, instead of
     * SUBMIT and CLEAR. Same conversationId matching as {@link ViewContent}. Use {@link ViewContent}
     * for anything else (a list, a "caught up" page).
     */
    record ItemView(UUID conversationId, String html) implements AppUiMessage {}

    /**
     * A form an app shows: its HTML (from {@code events.view.FormViewRenderer}, every control a
     * {@code .pf-in} keyed by {@code data-k}) and the label of the button that submits it. An app's
     * own forms differ only in how the client frames the same HTML - in the output area
     * ({@link FormView}) or in a popup ({@link FormDialog}) - and both are submitted the same way:
     * the client collects the {@code .pf-in} values and sends the context's
     * {@code buildFormSubmitMessage}, after checking them against its {@code getFormFields()}
     * ({@link com.knoden.pim.events.form.FormField#firstError}); a refused submit comes back as
     * {@link FormRejected}. A skill's {@link AdHocForm} is collected the same way but goes back as
     * {@link ActionRelayMessage.AdHocFormSubmit}, checked by the engine.
     */
    sealed interface Form extends AppUiMessage permits FormView, FormDialog, AdHocForm {
        UUID conversationId();
        String html();
        String submitLabel();
    }

    /**
     * Any Module -&gt; UI: show this form's HTML in the output area <b>and</b> make it the active
     * input surface. While it's shown the persistent omni text box is disabled; the SUBMIT button
     * (labelled {@code submitLabel}, e.g. "Log Work") collects the form's fields and CLEAR blanks
     * them - "the form is the input, the buttons correspond to it". Distinct from
     * {@link ViewContent}, which is a display-only view that leaves the omni box in charge.
     * <p>
     * Each field's control carries a {@code data-k="<fieldKey>"} attribute (see
     * {@code events.view.FormViewRenderer}); the client reads those back on SUBMIT, validates them
     * against the context's own {@code getFormFields()}, and re-issues a FormView with an error
     * banner (values preserved) on failure, or hands a valid map to {@code buildFormSaveMessage}.
     * conversationId is matched against the active session the same way {@link UiMessage.Response} is.
     */
    record FormView(UUID conversationId, String html, String submitLabel) implements Form {}

    /**
     * Any Module -&gt; UI: show this form in a popup titled {@code title}, with {@code submitLabel}
     * and Cancel buttons; the output area and the omni box stay as they are. The popup closes on a
     * submit and reopens with the error on a {@link FormRejected}. An app's menu entry and its
     * page button both send the command its Messenger answers with this, so there is one form.
     */
    record FormDialog(UUID conversationId, String title, String html, String submitLabel) implements Form {}

    /**
     * Any Module -&gt; UI: a form a skill generated to ask for several details at once, shown in the
     * conversation, under the AI's reply (pages, not popups). It is used once: the client sends its
     * values back as {@link ActionRelayMessage.AdHocFormSubmit} with this {@code formId}, which the
     * engine checks against the fields it made the form from, and the answers become the user's
     * next turn in the conversation. A refusal comes back as this same form (same {@code formId})
     * filled with what was typed and the error shown, to show in place of the one sent; a form no
     * longer open is a {@link FormRejected}. An app's own stored forms never come this way.
     */
    record AdHocForm(UUID conversationId, UUID formId, String title, String html, String submitLabel) implements Form {}

    /**
     * UI-side check refused a form submit (a required field empty, a date that isn't one): show
     * {@code error} on the form that was submitted, with its values kept. Sent by the engine for a
     * remote client's submit, so the browser needs no copy of the field rules.
     */
    record FormRejected(UUID conversationId, String error) implements AppUiMessage {}

    /**
     * Any Module -&gt; UI: open this file with the operating system's default handler for its
     * type (a PDF viewer, an image viewer, ...); {@code name} is what the user calls it (a
     * document's title with its extension), null for the file's own name; {@code conversationId}
     * the conversation it was asked from, null for none. The path names a file on
     * the machine running the engine: a local UI opens it; a server never sends it to a client, and
     * one that serves downloads offers the signed-in user their own file as a {@link FileDownload}
     * instead. Mirrors {@code MailMessage.HandoffResponse}, which hands a {@code mailto:} URI to the
     * native mail client the same way.
     */
    record OpenFile(String path, String name, UUID conversationId) implements AppUiMessage {

        /** The file under its own name, asked from no conversation. */
        public OpenFile(String path) {
            this(path, null, null);
        }
    }

    /**
     * A file to show the user where it is, without opening it - an export they will take elsewhere
     * (an address book, say, which opening would import into the system's own). A local UI shows
     * its folder; over a remote connection the server offers it as a download the client saves and
     * doesn't open ({@link FileDownload#showOnly}). Same fields as {@link OpenFile}.
     */
    record ShowFile(String path, String name, UUID conversationId) implements AppUiMessage {}

    /**
     * Server -&gt; remote client: a file the user asked to open (an {@link OpenFile} on the server) or
     * to see ({@link ShowFile}), ready to fetch once from the server that sent this, with
     * {@code ticket} as the only credential (single use, short-lived, the user's own file only),
     * and to save as {@code fileName}. It goes to every session of the user, like every message for
     * them; only the client showing {@code conversationId} (null: any) fetches it, since the ticket
     * works once.
     *
     * @param showOnly save it and say where, but don't open it (from a {@link ShowFile}); absent
     *                 from an older server's offer, which then opens as before
     */
    record FileDownload(UUID conversationId, String ticket, String fileName, Boolean showOnly) implements AppUiMessage {

        /** Missing (an older server) means false: open it, as before. A Boolean, not a boolean,
         * because the wire codec refuses an absent primitive. */
        public FileDownload {
            showOnly = Boolean.TRUE.equals(showOnly);
        }

        /** A file to open once saved. */
        public FileDownload(UUID conversationId, String ticket, String fileName) {
            this(conversationId, ticket, fileName, false);
        }
    }
}
