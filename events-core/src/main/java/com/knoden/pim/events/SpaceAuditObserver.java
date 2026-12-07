package com.knoden.pim.events;

import java.util.UUID;

/**
 * Told about every change to a shared space and every refusal (docs/SHARED_SPACES.md, rule 9), for
 * an edition's audit log. A change is reported inside the transaction that applies it, so if an
 * observer throws, the change doesn't happen: no change without its entry. A refused entry is
 * reported where it is refused, outside any transaction.
 * <p>
 * An entry carries ids, who and what only: never a space's name or a screen's reason (either can
 * say who a client is), never anything kept in the space.
 */
public interface SpaceAuditObserver {

    void recorded(Entry entry);

    /** What was done or tried with a space. */
    enum Action {
        OPEN, ADD_MEMBER, REMOVE_MEMBER, LEAVE, SCREEN, LIFT_SCREEN, CLOSE, REOPEN, DELETE,
        /** An account being erased was taken off every space ({@code spaceId} null). */
        ACCOUNT_ERASED,
        /** Someone tried to act in a space's data and may not: not on it, screened, or it is being deleted. */
        ENTRY,
        /** Someone tried to use a space's memory and may not. */
        MEMORY_ENTRY,
        /** A write into a closed space, refused by storage. */
        WRITE_CLOSED
    }

    /**
     * @param actor   who did or tried it (the acting profile)
     * @param spaceId the space, or null when none is involved
     * @param subject whom it was done to (the member added, the person screened), or null
     * @param applied whether it happened
     * @param detail  short and non-sensitive: e.g. "manager" or the reason it was refused; may be null
     */
    record Entry(Action action, String actor, UUID spaceId, String subject, boolean applied, String detail) {
    }
}
