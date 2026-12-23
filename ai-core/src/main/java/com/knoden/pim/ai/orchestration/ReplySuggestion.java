package com.knoden.pim.ai.orchestration;

import java.util.Optional;

/**
 * One line an edition may add under a general-chat answer, pointing to something in PIM that helps
 * with what the person asked: "I want to keep track of my spending" gets its answer, then "The
 * Finance app can help with this. Add it from the Apps page." pim-core declares none.
 * <p>
 * Asked only in general chat (an app's own context is already where the person works), only for
 * questions about the person, things to do, or how to do something (never small talk, sums, routes
 * or facts about the world), for a question about the person's own things only when the answer says
 * nothing is saved (one PIM just answered needs no app), and only until one has been given: one per
 * conversation at most. The line goes to the person but not into the conversation's history, so the
 * model never reads it back as its own words.
 */
public interface ReplySuggestion {

    /**
     * The line to add for {@code question}, the person's own words, or empty for none. Asked on the
     * turn's thread after the answer is ready, so it must be quick and must not reach the network;
     * plain text, since replies render no links.
     */
    Optional<String> suggest(String question);
}
