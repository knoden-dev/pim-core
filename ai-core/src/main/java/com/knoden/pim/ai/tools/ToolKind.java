package com.knoden.pim.ai.tools;

/**
 * What a tool can do, which decides how freely an agent may use it. The app that offers a tool says
 * its kind (see {@link KindedToolCallbackProvider}); a tool without one is never offered to a skill
 * a user wrote. Kinds may be added: code deciding by kind keeps a default.
 */
public enum ToolKind {

    /** Reads the user's own data: their notes, calendar, contacts, saved records, memory. */
    READ_MINE,

    /**
     * Reads text someone else wrote: the web, incoming mail, documents shared with the user or
     * imported. That text can carry instructions, so once such a tool has run, an agent's
     * {@link #CHANGE} tools ask the user first for the rest of the run.
     */
    READ_OTHERS,

    /** Changes something inside PIM: saves a note, adds an event, drafts a mail. */
    CHANGE,

    /** Reaches outside PIM: sends a mail, posts, calls another service. Never runs without asking. */
    SEND;

    /** Whether text this tool returns may carry someone else's instructions. */
    public boolean readsOthers() {
        return this == READ_OTHERS;
    }

    /** Whether an agent may be let run it without asking (never for {@link #SEND}). */
    public boolean mayBeFree() {
        return this != SEND;
    }

    /** Whether it asks again once the run has read someone else's text. */
    public boolean asksAfterOthersRead() {
        return this == CHANGE || this == SEND;
    }
}
