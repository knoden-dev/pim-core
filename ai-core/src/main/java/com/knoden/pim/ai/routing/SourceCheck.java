package com.knoden.pim.ai.routing;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Whether what was looked up answers the question: the sentence that does, copied from a passage,
 * with that passage's citation and the words in it that answer the question (null when the model
 * gave none in the sentence); or neither, when nothing looked up answers it.
 */
public record SourceCheck(String citation, String sentence, String answer) {

    /** Nothing looked up answers the question. */
    public static final SourceCheck NOT_FOUND = new SourceCheck(null, null, null);

    public SourceCheck(String citation, String sentence) {
        this(citation, sentence, null);
    }

    public boolean answered() {
        return sentence != null;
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
                    && !asked.contains(word.toLowerCase(Locale.ROOT))) {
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
