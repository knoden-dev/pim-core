package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * Shared spaces (docs/SHARED_SPACES.md): many per person, each with its own members, its data kept
 * apart from everyone else's by its own tenant. A law firm's matters are the first use.
 * <p>
 * An edition's app sends a {@link SpaceCommand} as whoever is signed in; storage applies it in one
 * transaction, checking every rule there against the tables as they are at that moment, and answers
 * exactly one {@link SpaceChanged}. The acting person is never part of a payload: storage takes it
 * from {@code CurrentProfile}, so nothing can act on someone else's behalf. None of these is
 * client-sendable.
 */
public sealed interface SpaceMessage extends EventMessage
        permits SpaceMessage.SpaceCommand, SpaceMessage.SpaceChanged, SpaceMessage.Deleted {

    /** A change for storage to apply, answered by exactly one {@link SpaceChanged}. */
    sealed interface SpaceCommand extends SpaceMessage
            permits OpenAction, AddMemberAction, RemoveMemberAction, LeaveAction, ScreenAction, LiftScreenAction,
            CloseAction, ReopenAction, DeleteAction {
        UUID correlationId();
    }

    /** Open a space named {@code name}, with the asker as its first manager. */
    record OpenAction(UUID correlationId, String name) implements SpaceCommand {}

    /** Put someone on the space, or change whether they manage it - a manager only, never someone screened. */
    record AddMemberAction(UUID correlationId, UUID spaceId, String profileId, boolean manager) implements SpaceCommand {}

    /** Take someone else off the space - a manager only, never its last manager. */
    record RemoveMemberAction(UUID correlationId, UUID spaceId, String profileId) implements SpaceCommand {}

    /** Take yourself off the space - refused to its last manager. */
    record LeaveAction(UUID correlationId, UUID spaceId) implements SpaceCommand {}

    /**
     * Keep {@code profileId} off the space, taking them off it at once if they're on it - only
     * someone the edition's {@code SpacePolicy} lets screen, never its last manager.
     */
    record ScreenAction(UUID correlationId, UUID spaceId, String profileId, String reason) implements SpaceCommand {}

    /** Lift a screen. It doesn't put them back on the space; a manager adds them if they should be. */
    record LiftScreenAction(UUID correlationId, UUID spaceId, String profileId) implements SpaceCommand {}

    /** Close the space: everything stays - a manager only. */
    record CloseAction(UUID correlationId, UUID spaceId) implements SpaceCommand {}

    record ReopenAction(UUID correlationId, UUID spaceId) implements SpaceCommand {}

    /**
     * Delete the space and everything kept in it, for good - a manager only. {@code confirmed}: the
     * manager was told that and said yes; without it nothing is deleted.
     */
    record DeleteAction(UUID correlationId, UUID spaceId, boolean confirmed) implements SpaceCommand {}

    /**
     * A {@link SpaceCommand}'s follow-up.
     *
     * @param spaceId   the space it was about (for an opened one, its new id); null if it was refused before one existed
     * @param rejection null when applied, otherwise a short reason to show the person
     */
    record SpaceChanged(UUID correlationId, UUID spaceId, String rejection) implements SpaceMessage {
        public boolean applied() {
            return rejection == null;
        }
    }

    /**
     * Broadcast once a space is deleted, for modules that keep something of it outside storage's
     * tables (the AI module its memory) to drop it. They check with
     * {@code SpaceDirectory#isGone} first, so this never empties a space that still exists.
     */
    record Deleted(UUID spaceId) implements SpaceMessage {}
}
