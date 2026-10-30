package com.knoden.pim.ai.tools;

import org.springframework.ai.chat.model.ToolContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The sources a chat turn's tools read from, so the reply can name them whatever the model writes.
 * A local model given passages labeled with their source often drops the labels; a reply built on a
 * user's documents must still say where it came from. The orchestrator creates one per turn and
 * passes it to every tool through Spring AI's {@link ToolContext}; a tool that returns citable
 * material calls {@link #record(ToolContext, String, String)} with each source it returned and the
 * text it stands for, and the orchestrator appends them to the reply ({@link #appendTo}).
 *
 * <p>A source is listed only when the reply draws on it: its text shares a telling word or number
 * with the reply that the question didn't already hold and, when there are several sources, that
 * not all of them hold (see {@link #supports}), and enough of them beside the best source (see
 * {@link #cited}). A search returns
 * its closest passages even when nothing matches, so without that check an answer saying "I don't
 * have anything about a Mill Road lease" named the user's Harbor Lane lease as its source (found
 * live, 2026-10-24). A source recorded without text is always listed. The orchestrator adds the
 * citations of recalled memories the same way (see MemoryDocument.FIELD_CITATION).
 */
public final class ReplySources {

    /** The {@link ToolContext} key under which a turn's collector travels. */
    public static final String TOOL_CONTEXT_KEY = "pim.replySources";

    /** Words too common to show that a reply drew on a source: function words, and the words an
     * answer uses to talk about the user's documents rather than from them. */
    private static final Set<String> COMMON = Set.of(
            "the", "and", "you", "your", "yours", "have", "has", "had", "having", "any", "about", "that", "this",
            "these", "those", "with", "from", "for", "are", "was", "were", "been", "being", "not", "don", "doesn",
            "didn", "isn", "aren", "wasn", "can", "could", "would", "should", "will", "shall", "may", "might",
            "must", "there", "their", "they", "them", "what", "when", "where", "which", "who", "whom", "how",
            "why", "its", "our", "all", "but", "one", "also", "into", "only", "some", "more", "than", "then",
            "each", "per", "such", "here", "does", "did", "let", "see", "note", "please", "know", "sure", "yes",
            "information", "info", "details", "saved", "save", "documents", "document", "file", "files", "found",
            "find", "record", "records", "based", "according", "states", "say", "says", "said", "mention",
            "mentions", "source", "sources", "line", "lines", "page", "pages", "paragraph", "paragraphs");

    /** Each source in the order recorded, with the text it stands for; null text: always listed. */
    private final Map<String, StringBuilder> sources = new LinkedHashMap<>();

    /** {@link #record(ToolContext, String, String)} without text: the source is always listed. */
    public static void record(ToolContext toolContext, String source) {
        record(toolContext, source, null);
    }

    /**
     * Records a source and the text it stands for on the turn's collector, if the tool was called
     * with one (a tool invoked outside a PIM chat turn - a test, another client - simply has none).
     * {@code text} is what the reply would draw on: a passage, and the title that names it.
     */
    public static void record(ToolContext toolContext, String source, String text) {
        if (toolContext != null && source != null && !source.isBlank()
                && toolContext.getContext().get(TOOL_CONTEXT_KEY) instanceof ReplySources collector) {
            collector.add(source, text);
        }
    }

    /** {@link #add(String, String)} without text. */
    public void add(String source) {
        add(source, null);
    }

    /** Tools may run concurrently within one turn. A source recorded once without text stays
     * always listed; texts recorded for the same source add up. */
    public synchronized void add(String source, String text) {
        String key = source.strip();
        if (!sources.containsKey(key)) {
            sources.put(key, text == null ? null : new StringBuilder(text));
        } else if (sources.get(key) != null) {
            if (text == null) {
                sources.put(key, null);
            } else {
                sources.get(key).append('\n').append(text);
            }
        }
    }

    /** Every recorded source, in order, whether or not a reply drew on it. */
    public synchronized List<String> list() {
        return new ArrayList<>(sources.keySet());
    }

    /** The reply with a trailing "Sources:" line naming the sources it draws on for
     * {@code question}, or unchanged when none does or the reply is blank (there is no answer to
     * attribute). */
    public synchronized String appendTo(String reply, String question) {
        if (reply == null || reply.isBlank()) {
            return reply;
        }
        // A word every source holds ("lease", "month" in two leases) can't tell which one the reply
        // drew on, so with more than one it doesn't count.
        Set<String> shared = null;
        List<Set<String>> texts = sources.values().stream().filter(text -> text != null)
                .map(text -> telling(text.toString())).toList();
        if (texts.size() > 1) {
            shared = new HashSet<>(texts.get(0));
            for (Set<String> words : texts) {
                shared.retainAll(words);
            }
        }
        Set<String> notTelling = shared == null ? Set.of() : shared;
        Map<String, Set<String>> drawnOn = new LinkedHashMap<>();
        sources.forEach((source, text) -> {
            if (text != null) {
                drawnOn.put(source, drawn(text.toString(), reply, question, notTelling));
            }
        });
        int most = drawnOn.values().stream().mapToInt(Set::size).max().orElse(0);
        List<String> used = new ArrayList<>();
        sources.forEach((source, text) -> {
            if (text == null || cited(drawnOn.get(source), drawnOn.size(), most)) {
                used.add(source);
            }
        });
        return used.isEmpty() ? reply : reply.stripTrailing() + "\n\nSources: " + String.join("; ", used);
    }

    /**
     * Whether {@code reply} draws on {@code text}: they share a telling word (three letters or more,
     * not {@link #COMMON}) or a number that the question didn't already hold. Numbers are compared
     * without thousands separators ("$1,240" and "1240" agree).
     */
    static boolean supports(String text, String reply, String question) {
        return supports(text, reply, question, Set.of());
    }

    /** As {@link #supports(String, String, String)}, not counting the words in {@code notTelling}. */
    private static boolean supports(String text, String reply, String question, Set<String> notTelling) {
        return !drawn(text, reply, question, notTelling).isEmpty();
    }

    /** The telling words and numbers {@code reply} shares with {@code text}, not from the question. */
    private static Set<String> drawn(String text, String reply, String question, Set<String> notTelling) {
        Set<String> drawn = telling(reply);
        drawn.removeAll(words(question));
        drawn.removeAll(notTelling);
        drawn.retainAll(telling(text));
        return drawn;
    }

    /**
     * Whether a source the reply shares {@code drawn} with is named, among {@code sources} with text
     * of which the best shares {@code most}. One source: any word or number. Several: the best (a
     * short answer, "the capital is Paris", shares little with any), a number of three digits or
     * more (a year, a population; "52" °F matched a blizzard's article), or at least two words and a
     * quarter of the best's. A looked-up article beside the one the answer came from shares a word
     * or three by chance: "Eiffel Tower (Paris, Tennessee)" (1 against 25), "Milford, Pennsylvania"
     * (1 against 4), "Puerto Rico Trench" (3 against 35), all named until 2026-10-29.
     */
    private static boolean cited(Set<String> drawn, int sources, int most) {
        if (drawn.isEmpty()) {
            return false;
        }
        if (sources == 1 || drawn.size() == most
                || drawn.stream().anyMatch(word -> word.chars().filter(Character::isDigit).count() >= 3)) {
            return true;
        }
        return drawn.size() >= Math.max(2, (most + 3) / 4);
    }

    private static Set<String> telling(String text) {
        Set<String> telling = new HashSet<>();
        for (String word : words(text)) {
            if (word.chars().anyMatch(Character::isDigit) || (word.length() >= 3 && !COMMON.contains(word))) {
                telling.add(word);
            }
        }
        return telling;
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        if (text == null) {
            return words;
        }
        String normalized = text.toLowerCase(Locale.ROOT).replaceAll("(?<=\\d),(?=\\d{3})", "");
        for (String word : normalized.split("[^\\p{L}\\p{N}]+")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }
}
