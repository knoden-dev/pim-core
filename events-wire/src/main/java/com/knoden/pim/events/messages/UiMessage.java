package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * Clean intent-based messaging contract for UI-related operations.
 * All UI-originated events and responses to UI requests.
 */
public interface UiMessage extends EventMessage {

    /**
     * Any Module -> UI: "Display this response text to the user" as the next turn.
     * <p>
     * {@code text} is PLAIN TEXT - the UI escapes it before it reaches the output area, so a
     * {@code <placeholder>} in a usage line shows as typed and markup in untrusted content (a
     * third party's message, an AI answer shaped by one) is inert. The headless core has no HTML
     * reply types at all; those belong to the UI edition's layer.
     *
     * @param isPimSpeaking Whether {@code text} is PIM talking in its own first-person voice (see
     * CLAUDE.md's "PIM's Voice" section) - the client prefixes such turns "Me:" in the transcript.
     * False for a turn that presents someone/something else's content instead - Mail's/RSS's
     * presentCurrent and skip/advance results in particular, which render an email or article's own
     * envelope, not PIM speaking. Genuinely conversational replies (Mail's/RSS's own submitTurn)
     * stay true, since those really are PIM answering. True for every non-Mail/RSS module, which
     * never present someone else's content this way.
     */
    record Response(UUID conversationId, String text, boolean isPimSpeaking) implements UiMessage {}

    /**
     * Any Module -> UI: an out-of-band notification (plain text, escaped by the UI - see
     * {@link Response}), displayed regardless of which conversation
     * is currently open. Unlike {@link Response}, there's no conversationId to match against -
     * this isn't a reply to something the user asked in the active session (e.g. pimi-im's
     * hand-off text, which can arrive at any time from a third party, unrelated to whatever the
     * user happens to have open).
     */
    record Notification(String text) implements UiMessage {}

    /**
     * Any Module -> UI: a short, warm, first-person line (plain text, escaped by the UI - see
     * {@link Response}) narrating what PIM is doing right now -
     * see CLAUDE.md's "PIM's Voice" section. Published via {@code BaseEventService.narrate(...)},
     * never constructed directly at call sites. Ambient/transient by design, distinct from
     * {@link Notification} (which is a standing alert, not passing activity commentary).
     */
    record Activity(String moduleId, String text) implements UiMessage {}

}
