package com.knoden.pim.ai.routing;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a {@link Calculator} worked out: the expression the question comes to and its exact value,
 * formatted as a reply would give it (see {@link Arithmetic#format}).
 */
public record Calculation(String expression, double value) {

    private static final Pattern NUMBER = Pattern.compile("-?\\d[\\d,]*(?:\\.\\d+)?");

    /** The value as written for the model and the user: "177.8". */
    public String result() {
        return Arithmetic.format(value);
    }

    /**
     * Whether the reply gives the value, rounded as a person would: within half a percent, or a
     * cent. "178" gives 177.8; "179.2", the model's own arithmetic on the same question (live,
     * 2026-10-30), does not.
     */
    public boolean givenIn(String reply) {
        Matcher number = NUMBER.matcher(reply);
        double allowed = Math.max(Math.abs(value) * 0.005, 0.01);
        while (number.find()) {
            try {
                if (Math.abs(Double.parseDouble(number.group().replace(",", "")) - value) <= allowed) {
                    return true;
                }
            } catch (NumberFormatException e) {
                // Not a number after all ("1,2,3"); the next one may be.
            }
        }
        return false;
    }
}
