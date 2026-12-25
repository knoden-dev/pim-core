package com.knoden.pim.ai.routing;

import java.util.regex.Pattern;

/**
 * Whether a question asks for a verdict: "should I go on Sam's hike?", "am I taking on too much next
 * week?", "is it worth renewing?". Asked those with the answer in the records ("no hiking until
 * January 15"), gemma4 listed the week without a word on whether it was too much, and offered options
 * for the hike (20-question test, 2026-12-24). English only, like {@link AskedDays}.
 */
public final class AskedVerdict {

    private static final Pattern VERDICT = Pattern.compile(
            "(?:^|[.!?,;:]\\s+|\\b(?:so|and|but|or|then|think|wondering\\s+(?:if|whether)|tell\\s+me\\s+(?:if|whether))\\s+)"
            + "(?:should(?:n't)?\\s+(?:I|we)\\b|(?:I|we)\\s+should\\b|(?:can|could)\\s+(?:I|we)\\s+(?:really\\s+)?(?:afford|manage|fit)\\b"
            + "|(?:am\\s+I|are\\s+we|I'm|I\\s+am)\\s+(?:\\w+\\s+){0,4}too\\s+(?:much|many|\\w+)\\b"
            + "|(?:is|was|would)\\s+(?:it|this|that)\\s+(?:be\\s+)?(?:really\\s+)?(?:worth|wise|smart|sensible|ok|okay|a\\s+(?:good|bad)\\s+idea|too\\s+\\w+)\\b"
            + "|do\\s+I\\s+(?:really\\s+)?(?:need|have)\\s+to\\b)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern CHOICE = Pattern.compile(
            "\\bshould(?:n't)?\\b|\\b(?:worth|wise|smart|sensible)\\b|\\b(?:good|bad)\\s+idea\\b", Pattern.CASE_INSENSITIVE);

    private AskedVerdict() {}

    /**
     * Whether the verdict asked for is on doing something or not, which records can speak for and against:
     * "am I taking on too much?" and "can I afford it?" ask how things are.
     */
    public static boolean onAChoice(String question) {
        return in(question) && CHOICE.matcher(question.replace('\u2019', '\'')).find();
    }

    public static boolean in(String question) {
        return question != null && VERDICT.matcher(question.strip().replace('\u2019', '\'')).find();
    }
}
