package com.knoden.pim.ai.routing;

import java.util.Optional;

/** Sorts a general-chat question before it is answered (see {@link QuestionKind}). */
public interface QuestionSorter {

    /**
     * The question's kind, given the user's previous question in the conversation (null for its
     * first) to resolve a follow-up. Empty when it can't be sorted: the turn is then answered as it
     * was before routing, with every general tool offered.
     */
    Optional<SortedQuestion> sort(String question, String previousQuestion);
}
