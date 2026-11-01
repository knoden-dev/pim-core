package com.knoden.pim.ai.routing;

import java.util.List;

/**
 * Somewhere outside PIM a question about the world is looked up before the model answers it, so
 * the answer is built on what the source says rather than on the model's memory. Editions provide
 * them; pim-core declares none, since they reach the network. Asked only for questions sorted as
 * answered from the world, and never for one that mentions the user (see DefaultAiOrchestrationService),
 * unless it {@linkplain #reachesOutside() stays inside PIM}.
 */
public interface WorldSource {

    /**
     * What the source says about the question (its {@link SortedQuestion#subject()} and
     * {@link SortedQuestion#lookup()}), best first. Empty when it found nothing or failed: a source
     * never fails the turn.
     */
    List<SourcePassage> lookUp(SortedQuestion question);

    /**
     * Whether it is asked only when the other sources found nothing that answers the question (a
     * web search, whose results are snippets of pages rather than a reference work's facts).
     */
    default boolean lastResort() {
        return false;
    }

    /**
     * Whether a lookup leaves PIM (a web site, a search). One that doesn't, such as an edition's own
     * reference texts read from the operator's files, is also asked for the questions kept inside PIM
     * ("does our policy meet AC-2?", "how should we implement AC-2?"), with the question's own words
     * as the {@link SortedQuestion#lookup() lookup} when the sorter gave none, and what it finds is
     * given as reference text beside the user's own data rather than as the answer.
     */
    default boolean reachesOutside() {
        return true;
    }
}
