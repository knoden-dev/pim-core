package com.knoden.pim.ai.routing;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether what was looked up answers the question: the sentence that does, copied from a passage,
 * with that passage's citation and the words in it that answer the question (null when the model
 * gave none in the sentence); or neither, when nothing looked up answers it.
 */
public record SourceCheck(String citation, String sentence, String answer) {

    /**
     * Days and months are capitalized but name no one: the sentence found for "will it rain there
     * tomorrow?" was another day's forecast ("Thursday, November 5"), and a right reply about Friday
     * was replaced by it (2026-10-29).
     */
    private static final Set<String> CALENDAR = Set.of("monday", "tuesday", "wednesday", "thursday", "friday",
            "saturday", "sunday", "today", "tonight", "tomorrow", "january", "february", "march", "april", "may",
            "june", "july", "august", "september", "october", "november", "december");

    /** Nothing looked up answers the question. */
    public static final SourceCheck NOT_FOUND = new SourceCheck(null, null, null);

    public SourceCheck(String citation, String sentence) {
        this(citation, sentence, null);
    }

    public boolean answered() {
        return sentence != null;
    }

    /** A question asking for the newest of something rather than one named by its year. */
    private static final Pattern ASKS_THE_LATEST = Pattern.compile(
            "\\b(latest|most recent|newest|current|currently|right now|nowadays|these days|this year)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern YEAR = Pattern.compile("\\b(1[5-9]|20)\\d{2}\\b");

    /**
     * Whether this answer is too old for {@code question}: it asks for the latest or most recent of
     * something, names no year itself, and the answer and its source name only years before last
     * year. A reference work's newest article can lag: "the most recent Nobel Prize in Literature"
     * was answered from Wikipedia's 2024 article in November 2026 (dry run, 2026-11-11). Last year's
     * counts as recent, since yearly events land at different times of year; an answer naming no
     * year ("Java 25") can't be judged and isn't outdated.
     */
    public boolean outdatedFor(String question, int thisYear) {
        if (!answered() || !asksTheLatest(question)) {
            return false;
        }
        return namesOnlyOlderYears((citation == null ? "" : citation) + " " + sentence, thisYear);
    }

    /** Whether {@code question} asks for the latest or most recent of something, naming no year. */
    public static boolean asksTheLatest(String question) {
        return question != null && ASKS_THE_LATEST.matcher(question).find() && !YEAR.matcher(question).find();
    }

    /**
     * Whether {@code text} names a year and every year it names is before last year: for a question
     * asking the latest, a passage dated that way can't hold the answer (a web result announcing
     * "the 2022 Nobel Prize in Literature" was taken as the latest winner, live 2026-11-12).
     */
    public static boolean namesOnlyOlderYears(String text, int thisYear) {
        Matcher years = YEAR.matcher(text == null ? "" : text);
        int newest = 0;
        while (years.find()) {
            newest = Math.max(newest, Integer.parseInt(years.group()));
        }
        return newest > 0 && newest < thisYear - 1;
    }

    /**
     * Whether {@code reply} gives the answer found, when that answer is a name: one of its
     * capitalized words that the question doesn't already hold ("Richard", "Nixon" of "President
     * Richard Nixon" for "who was president...?"). With the source in front of it, gemma4 still
     * answered "Lyndon B. Johnson" (2026-10-29). Figures aren't compared: a reply may rightly give a
     * newer one from another source (Rehoboth Beach's 2024 population over the 2020 census), round
     * it or change its unit ("meters" for Wikidata's "metre"), and the sentence found was sometimes
     * another day's forecast; checking them made three good answers worse the same day. True when
     * there is no name to compare.
     */
    public boolean givenIn(String reply, String question) {
        if (answer == null) {
            return true;
        }
        Set<String> asked = words(question);
        Set<String> names = new HashSet<>();
        for (String word : answer.split("[^\\p{L}\\p{N}]+")) {
            if (word.length() >= 3 && Character.isUpperCase(word.charAt(0))
                    && !asked.contains(word.toLowerCase(Locale.ROOT)) && !CALENDAR.contains(word.toLowerCase(Locale.ROOT))) {
                names.add(word.toLowerCase(Locale.ROOT));
            }
        }
        if (names.isEmpty()) {
            return true;
        }
        Set<String> said = words(reply);
        return names.stream().anyMatch(said::contains);
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        if (text == null) {
            return words;
        }
        for (String word : text.toLowerCase(Locale.ROOT).replaceAll("(?<=\\d),(?=\\d{3})", "").split("[^\\p{L}\\p{N}.]+")) {
            String clean = word.replaceAll("^\\.+|\\.+$", "");
            if (!clean.isEmpty()) {
                words.add(clean);
            }
        }
        return words;
    }
}
