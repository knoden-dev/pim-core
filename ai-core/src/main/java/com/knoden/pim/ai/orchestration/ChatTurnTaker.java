package com.knoden.pim.ai.orchestration;

import java.util.Optional;
import java.util.UUID;

/**
 * Lets an app answer a turn of general chat in PIM's place: a skill the user wrote, picked by what
 * they ask, runs as an agent with the tools they granted it and gives the answer. pim-core declares
 * none.
 * <p>
 * Asked on every turn of general chat (never in an app's own context), before PIM's own answering,
 * in bean order; the first that answers takes the turn. Its answer is the turn's reply and goes into
 * the conversation's history and memory like any other. Whatever it shows besides (an approval a
 * paused run waits for, a later answer once approved) it sends itself, and a later answer it adds to
 * the conversation through {@link com.knoden.pim.ai.conversation.ConversationStore}.
 * <p>
 * The user's profile is bound on the turn's thread. A taker that won't answer must say so quickly,
 * without reaching the network. A failure while answering is the turn's failure: the person gets
 * PIM's usual "try again" reply, and the turn isn't handed on, since a tool may already have run.
 */
public interface ChatTurnTaker {

    /** The reply to {@code input} when this taker answers the turn; empty to leave it to PIM. */
    Optional<String> answer(UUID conversationId, String input);

    /**
     * The turn when this taker answers it; empty to leave it to PIM. By default {@link #answer}'s
     * reply, shown as plain text, after the person's words. A taker that shows its reply itself (an
     * app's HTML reply, with links the person can click) or answers a click rather than something
     * the person said overrides this.
     */
    default Optional<Turn> take(UUID conversationId, String input) {
        return answer(conversationId, input).map(Turn::said);
    }

    /**
     * A turn a taker answered.
     *
     * @param reply  the reply as plain text: shown, unless {@code shown}, and kept in the
     *               conversation's history
     * @param shown  the taker has shown the reply itself, so PIM shows nothing more for the turn
     * @param spoken the input is something the person said and is kept in the history before the
     *               reply; false for a command a link of the taker's own sent
     */
    record Turn(String reply, boolean shown, boolean spoken) {

        /** A plain-text reply to what the person said. */
        public static Turn said(String reply) {
            return new Turn(reply, false, true);
        }
    }
}
