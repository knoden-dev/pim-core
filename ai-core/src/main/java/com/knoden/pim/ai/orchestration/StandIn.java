package com.knoden.pim.ai.orchestration;

import java.util.regex.Pattern;

/**
 * A blank left where an answer belongs: asked who the mayor of Dover is with the internet down,
 * gemma4 answered "the mayor of Dover is [Mayor's Name]" (live, 2026-12-24). Rare, so it is caught
 * here rather than trusted to the prompt.
 */
final class StandIn {

    /** What such a blank is named after; a citation ("[Wikipedia: Dover]") or a footnote ("[1]") isn't one. */
    private static final Pattern BLANK = Pattern.compile("\\[(?:(?:insert|the|current|full|exact)\\s+)*"
            + "(?:[\\p{L}'\u2019]+\\s+){0,4}(?:name|date|year|number|amount|price|figure|score|title|address|population|"
            + "answer|person|team|winner)(?:\\s+here)?](?!\\()", Pattern.CASE_INSENSITIVE);

    /** A question that wants something written, where blanks for the person to fill in are right. */
    private static final Pattern WANTS_WRITING = Pattern.compile("\\b(?:write|draft|compose|letters?|e-?mails?|"
            + "messages?|templates?|samples?|examples?|scripts?|forms?|format|invitations?|resum\u00e9|resume|cv|"
            + "syntax|code|sql|command)\\b", Pattern.CASE_INSENSITIVE);

    private StandIn() {
    }

    /** Whether {@code response} leaves a blank where the answer to {@code question} belongs. */
    static boolean leftIn(String response, String question) {
        return BLANK.matcher(response).find() && !WANTS_WRITING.matcher(question).find();
    }
}
