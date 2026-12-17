package com.knoden.pim.ai.orchestration;

import java.util.Optional;
import java.util.UUID;

/**
 * Lets an app add instructions to PIM's answer of a turn of general chat: a skill the user wrote,
 * picked by what they ask. PIM still answers the turn as always, with its recall, its searches and
 * its rules; the instructions shape how. pim-core declares none.
 * <p>
 * Asked on every turn of general chat (never in an app's own context), in bean order; the first that
 * gives instructions adds them, after PIM's guidance: they come before its rules of style, never
 * before its rule against inventing what it doesn't know about the user. They count against the
 * turn's {@link com.knoden.pim.ai.tools.ToolPromptBudget}, so they must be short. The user's profile
 * is bound on the turn's thread. Such a turn is offered no tool that reaches outside PIM or changes
 * anything ({@link com.knoden.pim.ai.tools.GeneralChatTools#offeredWithTurnInstructions}): the user may have copied the
 * instructions from someone else. A taker must answer quickly and never reach outside the user's
 * machine or server; one that fails is passed over, and the turn is answered without it.
 */
public interface TurnInstructions {

    /** The instructions for this turn, when this app has some; empty otherwise. */
    Optional<Added> forTurn(UUID conversationId, String input);

    /**
     * Instructions added to a turn.
     *
     * @param instructions what the answer should follow, in the user's own words
     * @param preface      shown before the answer, such as which skill shaped it; "" for none. Not
     *                     kept in the conversation's history
     */
    record Added(String instructions, String preface) {}
}
