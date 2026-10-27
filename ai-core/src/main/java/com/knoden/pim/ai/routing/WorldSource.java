package com.knoden.pim.ai.routing;

import java.util.List;

/**
 * Somewhere outside PIM a question about the world is looked up before the model answers it, so
 * the answer is built on what the source says rather than on the model's memory. Editions provide
 * them; pim-core declares none, since they reach the network. Asked only for questions sorted as
 * answered from the world, and never for one that mentions the user (see DefaultAiOrchestrationService).
 */
public interface WorldSource {

    /**
     * What the source says about the question (its {@link SortedQuestion#subject()} and
     * {@link SortedQuestion#lookup()}), best first. Empty when it found nothing or failed: a source
     * never fails the turn.
     */
    List<SourcePassage> lookUp(SortedQuestion question);
}
