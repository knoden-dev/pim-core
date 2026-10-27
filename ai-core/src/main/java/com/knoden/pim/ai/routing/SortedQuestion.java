package com.knoden.pim.ai.routing;

/**
 * A question's kind and, for one answered from the world, what it is about and what to look up,
 * both standing on their own so a follow-up ("which county is it in?") names its subject:
 * {@code subject} "Seaford, Delaware" (world questions only), {@code lookup} "Seaford, Delaware
 * county". Null when the kind has none or the sorter gave none.
 */
public record SortedQuestion(QuestionKind kind, String subject, String lookup) {
}
