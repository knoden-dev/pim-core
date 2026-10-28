package com.knoden.pim.ai.routing;

import java.util.List;
import java.util.Optional;

/**
 * Finds, in what was looked up for a question about the world, the sentence that answers it -
 * before the answer is written, so an answer is built on that sentence, or says the sources don't
 * have it, instead of filling the gap from the model's memory.
 */
public interface AnswerFinder {

    /** The check, or empty when it couldn't be made (the answer is then written as before). */
    Optional<SourceCheck> find(String question, SortedQuestion sorted, List<SourcePassage> passages);
}
