package com.knoden.pim.workspaces.catalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Finds the catalog's pimis for a need the person put in their own words ("I want to keep track of
 * my spending"), by the words they share: a pimi's keywords and name count most, its type and
 * subtype less, its description least. Plain word matching on the catalog kept on this computer, so
 * it needs no network and no model call, and gives the same answer every time.
 * <p>
 * {@link #search} is for a search the person asked for, and takes any shared word.
 * {@link #suggestion} is for offering a pimi unasked, under an answer about something else, so it
 * takes only a keyword or the pimi's name: description words like "track" or "help" fit half the
 * catalog and would suggest the wrong pimi.
 */
public final class PimiFinder {

    private static final int KEYWORD = 6;
    private static final int NAME = 6;
    private static final int TYPE = 2;
    private static final int DESCRIPTION = 1;

    private static final Pattern NOT_A_LETTER = Pattern.compile("[^\\p{L}\\p{N}]+");

    /** Words too common to say anything about a need. */
    private static final Set<String> COMMON = Set.of(
            "a", "about", "after", "ai", "all", "also", "an", "and", "any", "anything", "app", "are", "as",
            "assist", "assisted", "at", "be", "by", "can", "do", "each", "for", "from", "get", "give", "go",
            "have", "help", "how", "i", "if", "in", "into", "is", "it", "its", "just", "keep", "let", "like",
            "make", "me", "more", "my", "need", "of", "on", "one", "or", "our", "out", "own", "pim",
            "please", "so", "some", "take", "than", "that", "the", "their", "them", "there", "these", "thing",
            "this", "to", "track", "up", "us", "use", "want", "way", "we", "what", "when", "where", "which",
            "while", "who", "why", "will", "with", "would", "you", "your");

    /**
     * Words about the answer's shape ("give me five numbered steps", "as a list"), not the need:
     * left out when offering a pimi unasked, or Plan's "steps" and Notes' "list" would answer the
     * way a question is phrased. Searching still takes them. Stemmed like every other word.
     */
    private static final Set<String> ANSWER_SHAPE = Set.of(
            "list", "step", "numbered", "bullet", "point", "table", "outline", "paragraph", "sentence");

    private PimiFinder() {}

    /** A pimi and how well it fits; higher is better. */
    public record Match(PimiCatalog.Entry pimi, int score) {}

    /** Every pimi sharing a word with {@code text}, best first; empty for none. */
    public static List<PimiCatalog.Entry> search(PimiCatalog catalog, String text) {
        List<String> words = words(text);
        return catalog.pimis().values().stream()
                .map(pimi -> new Match(pimi, score(pimi, words, true)))
                .filter(match -> match.score() > 0)
                .sorted(Comparator.comparingInt(Match::score).reversed())
                .map(Match::pimi)
                .toList();
    }

    /**
     * The one pimi to offer for {@code text}, if a keyword or its name says it fits, leaving out
     * {@code exclude} (what the person already has). When two fit equally well neither is offered:
     * a guess between them is no suggestion.
     */
    public static Optional<PimiCatalog.Entry> suggestion(PimiCatalog catalog, String text, Set<String> exclude) {
        Set<String> shape = ANSWER_SHAPE.stream().map(PimiFinder::stem).collect(java.util.stream.Collectors.toSet());
        List<String> words = words(text).stream().filter(word -> !shape.contains(word)).toList();
        List<Match> matches = catalog.pimis().values().stream()
                .filter(pimi -> !exclude.contains(pimi.id()))
                .map(pimi -> new Match(pimi, score(pimi, words, false)))
                .filter(match -> match.score() > 0)
                .sorted(Comparator.comparingInt(Match::score).reversed())
                .toList();
        if (matches.isEmpty() || matches.size() > 1 && matches.get(1).score() == matches.getFirst().score()) {
            return Optional.empty();
        }
        return Optional.of(matches.getFirst().pimi());
    }

    private static int score(PimiCatalog.Entry pimi, List<String> words, boolean anyWord) {
        int score = 0;
        for (String keyword : pimi.keywords()) {
            if (contains(words, words(keyword))) {
                score += KEYWORD;
            }
        }
        if (contains(words, words(pimi.name()))) {
            score += NAME;
        }
        if (anyWord) {
            score += TYPE * shared(words, words(pimi.type() + " " + pimi.subtype()));
            score += DESCRIPTION * shared(words, words(pimi.description()));
        }
        return score;
    }

    /** Whether {@code phrase} (one or more words) appears in {@code words}, in order. */
    private static boolean contains(List<String> words, List<String> phrase) {
        return !phrase.isEmpty() && Collections.indexOfSubList(words, phrase) >= 0;
    }

    private static int shared(List<String> words, List<String> others) {
        return (int) others.stream().distinct().filter(words::contains).count();
    }

    /**
     * The meaningful words of {@code text}: lower case, split at anything but letters and digits
     * (so "I'm" is "i" and "m", never the IM app), without one-letter and common words, each
     * reduced to a rough stem so "budgets" meets "budget" and "planning" meets "plan".
     */
    static List<String> words(String text) {
        if (text == null) return List.of();
        List<String> words = new ArrayList<>();
        for (String word : NOT_A_LETTER.split(text.toLowerCase(Locale.ROOT))) {
            if (word.length() > 1 && !COMMON.contains(word)) {
                String stem = stem(word);
                if (!COMMON.contains(stem)) {
                    words.add(stem);
                }
            }
        }
        return words;
    }

    /**
     * The word without a plural or verb ending, as a rough stem: "budgets" is "budget", "diaries"
     * "diary", "notes" "note", "addresses" "address", "planning" and "planned" "plan". Rough by
     * design: both sides of a match go through the same steps, so a stem only has to be consistent.
     */
    static String stem(String word) {
        // Until nothing more comes off, so "savings" and "saving" both end as "sav".
        String stem = word;
        for (String shorter = once(stem); !shorter.equals(stem); shorter = once(stem)) {
            stem = shorter;
        }
        return stem;
    }

    private static String once(String word) {
        return ENDINGS.stream()
                .filter(ending -> ending.fits(word))
                .findFirst()
                .map(ending -> ending.strip(word))
                .orElse(word);
    }

    /**
     * One ending a stem can drop, if at least three letters stay and {@code applies} to what stays
     * (a guard such as "only after ss, x, z, ch or sh"); {@code rebuild} then mends what stays.
     */
    private record Ending(String suffix, Predicate<String> applies, UnaryOperator<String> rebuild) {

        boolean fits(String word) {
            return word.endsWith(suffix) && word.length() - suffix.length() >= 3
                    && applies.test(word.substring(0, word.length() - suffix.length()));
        }

        String strip(String word) {
            return rebuild.apply(word.substring(0, word.length() - suffix.length()));
        }
    }

    private static final Pattern SIBILANT = Pattern.compile(".*(ss|x|z|ch|sh)");
    private static final Pattern DOUBLED = Pattern.compile(".*([b-df-hj-np-tv-z])\\1");

    /** Undoes a doubled last consonant ("plann" is "plan"), but keeps "ll", "ss" and "ff" ("call"). */
    private static String undoubled(String stem) {
        return DOUBLED.matcher(stem).matches() && !stem.matches(".*(ll|ss|ff|zz)")
                ? stem.substring(0, stem.length() - 1) : stem;
    }

    /** Tried in order; the first that fits is taken. */
    private static final List<Ending> ENDINGS = List.of(
            new Ending("ies", stem -> true, stem -> stem + "y"),
            new Ending("es", stem -> SIBILANT.matcher(stem).matches(), stem -> stem),
            new Ending("es", stem -> true, stem -> stem + "e"),
            new Ending("ing", stem -> true, PimiFinder::undoubled),
            new Ending("ed", stem -> true, PimiFinder::undoubled),
            new Ending("s", stem -> !stem.endsWith("s") && !stem.endsWith("u") && !stem.endsWith("i"), stem -> stem));
}
