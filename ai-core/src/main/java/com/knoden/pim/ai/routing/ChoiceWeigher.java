package com.knoden.pim.ai.routing;

import java.util.List;
import java.util.Optional;

/**
 * Finds, before a verdict is asked for (see AskedVerdict), what the user saved that settles the choice
 * or pulls both ways on it, so the answer is the same whichever way the question is put.
 */
public interface ChoiceWeigher {

    /** What rules the choice out, or the wish and the worry about it; empty when there is neither, or it couldn't be told. */
    Optional<WeighedChoice> weigh(String question, List<String> saved);
}
