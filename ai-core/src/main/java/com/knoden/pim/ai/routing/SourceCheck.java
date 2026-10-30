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
     * Whether {@code reply} gives the answer found: every number in it, and one of its words when
     * it has any, not counting the question's own words ("president" in "President Richard Nixon"). With the source in front of it, gemma4 still answered "Lyndon B. Johnson" for the
     * president at the Moon landing, the sentence found naming "President Richard Nixon"
     * (2026-10-29). True when there is no answer to compare.
     */
    public boolean givenIn(String reply, String question) {
        if (answer == null) {
            return true;
        }
        Set<String> said = words(reply);
        Set<String> asked = words(question);
        Set<String> numbers = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (String word : words(answer)) {
            if (word.chars().anyMatch(Character::isDigit)) {
                numbers.add(word);
            } else if (word.length() >= 3 && !asked.contains(word)) {
                names.add(word);
            }
        }
        return said.containsAll(numbers) && (names.isEmpty() || names.stream().anyMatch(said::contains));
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
