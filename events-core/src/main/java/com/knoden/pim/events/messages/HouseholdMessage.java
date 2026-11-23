package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * Households: a few people on one installation who share some things (a joint ledger, later a
 * shared calendar or list), each keeping everything else to themselves.
 * <p>
 * Two steps, as in PIM. A page (or any client-facing module) sends a {@link HouseholdRequest} as
 * whoever is signed in; the household module checks it against
 * {@link com.knoden.pim.events.HouseholdDirectory} for a friendly answer and, if it may go ahead,
 * sends storage the matching {@link HouseholdCommand}. Storage applies that in one transaction,
 * re-checking the same rules (the directory snapshot can be stale by then), and answers
 * {@link MembershipChanged}; only then does the household module answer the request with
 * {@link RequestAnswered}, so a change storage refused is never announced as done.
 * <p>
 * The acting person is never part of a payload - both steps take it from {@code CurrentProfile},
 * so nothing can act on someone else's behalf. None of these is client-sendable.
 */
public sealed interface HouseholdMessage extends EventMessage
        permits HouseholdMessage.HouseholdRequest, HouseholdMessage.RequestAnswered,
        HouseholdMessage.HouseholdCommand, HouseholdMessage.MembershipChanged {

    // ── Requests: to the household module ───────────────────────────────────────

    /** What someone asked for, answered by exactly one {@link RequestAnswered}. */
    sealed interface HouseholdRequest extends HouseholdMessage
            permits CreateRequested, InviteRequested, AcceptRequested, DeclineRequested, LeaveRequested,
            RemoveRequested {
        UUID requestId();
    }

    /** Start a household named {@code name}, with the asker as its first member. */
    record CreateRequested(UUID requestId, String name) implements HouseholdRequest {}

    /** Invite the person {@code person} names - an id or the name shown for them on this installation. */
    record InviteRequested(UUID requestId, String person) implements HouseholdRequest {}

    record AcceptRequested(UUID requestId, UUID householdId) implements HouseholdRequest {}

    record DeclineRequested(UUID requestId, UUID householdId) implements HouseholdRequest {}

    /**
     * Leave the household. {@code confirmDelete}: the asker is its last member and confirmed that
     * leaving deletes it and everything shared in it; without it a last member's leave is answered
     * with the question instead.
     */
    record LeaveRequested(UUID requestId, boolean confirmDelete) implements HouseholdRequest {}

    /** Take {@code profileId} out of the asker's household - its organizer only. */
    record RemoveRequested(UUID requestId, String profileId) implements HouseholdRequest {}

    /**
     * A {@link HouseholdRequest}'s follow-up.
     *
     * @param applied        whether the change happened
     * @param line           what to tell the person, in PIM's voice
     * @param confirmNeeded  the request would delete the household: ask, and send it again confirmed
     */
    record RequestAnswered(UUID requestId, boolean applied, String line, boolean confirmNeeded)
            implements HouseholdMessage {}

    // ── Commands: to storage ───────────────────────────────────────────────────

    /** A membership change for storage to apply, answered by exactly one {@link MembershipChanged}. */
    sealed interface HouseholdCommand extends HouseholdMessage
            permits CreateAction, InviteAction, AcceptAction, DeclineAction, LeaveAction, RemoveAction,
            RemovalNoticesSeen {
        UUID correlationId();
    }

    record CreateAction(UUID correlationId, String name) implements HouseholdCommand {}

    record InviteAction(UUID correlationId, UUID householdId, String invitedProfileId) implements HouseholdCommand {}

    record AcceptAction(UUID correlationId, UUID householdId) implements HouseholdCommand {}

    record DeclineAction(UUID correlationId, UUID householdId) implements HouseholdCommand {}

    /** {@code deleteIfLast}: the person is the last member and confirmed that leaving deletes the
     * household and everything shared in it. Without it, a last member's leave is refused; with it,
     * the leave is refused if someone else has joined since - so a household is never deleted by a
     * confirmation given about a different situation, and never survives one either. */
    record LeaveAction(UUID correlationId, UUID householdId, boolean deleteIfLast) implements HouseholdCommand {}

    /** Takes someone else out of the household - only its organizer may. */
    record RemoveAction(UUID correlationId, UUID householdId, String removedProfileId) implements HouseholdCommand {}

    /** The current person has been told about their pending removals - they needn't be again. */
    record RemovalNoticesSeen(UUID correlationId) implements HouseholdCommand {}

    /** {@code rejection} is null when the change was applied, otherwise a short reason in PIM's
     * voice (e.g. "you're already in a household"). */
    record MembershipChanged(UUID correlationId, String rejection) implements HouseholdMessage {
        public boolean applied() {
            return rejection == null;
        }
    }
}
