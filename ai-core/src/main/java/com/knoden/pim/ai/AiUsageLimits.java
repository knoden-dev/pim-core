package com.knoden.pim.ai;

import java.time.LocalDate;
import java.util.Map;

/**
 * How many AI requests a day this server answers, for each person and in all. One request is one
 * call to the model, and a question takes one to three of them. The limits are read for every
 * request, so a change applies at once. An edition supplies this as a bean to set the limits
 * while it runs (PIM Multiuser's administrators do) and to audit refusals. Without one,
 * {@code pim.ai.limit.per-person-per-day} and {@code pim.ai.limit.total-per-day} set them, both
 * 0 (no limit) by default.
 */
public interface AiUsageLimits {

    /** @return the most AI requests one person makes in a day; 0 or less means no limit */
    int perPersonPerDay();

    /** @return the most AI requests the whole server answers in a day; 0 or less means no limit */
    int totalPerDay();

    /**
     * A request was refused: {@code profileId}'s own limit, or the server's when {@code total}.
     * Only the person's first refusal of the day is reported for each limit. Nothing of the
     * request is passed.
     *
     * @param profileId the signed-in person, or null for work no one signed in for
     */
    default void refused(String profileId, boolean total) {
    }

    /**
     * The day's counts as the edition kept them, so a restart doesn't start the day again: the
     * total under {@link #TOTAL}, each person's under their profile id. Empty when none are kept
     * (the default: a restart starts the day again).
     */
    default Map<String, Integer> keptCounts(LocalDate day) {
        return Map.of();
    }

    /** The day's counts changed (see {@link #keptCounts}); called after every request counted. */
    default void countsChanged(LocalDate day, Map<String, Integer> counts) {
    }

    /** The key of the server's total in {@link #keptCounts} (no profile id is empty). */
    String TOTAL = "";
}
