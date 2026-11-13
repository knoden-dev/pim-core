package com.knoden.pim.ai.routing;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds the answering sentence with the chat model, in a short side call (see ShortModelCall):
 * finding a sentence in front of it is reading, which small models do far better than recalling.
 * The sentence it gives is then checked in code against the passages, so a sentence the model made
 * up counts as nothing found, and so does one that names neither the question's subject nor comes
 * from an article that does (see {@link #namesTheSubject}). Without this, the model answered "what river runs through Milford,
 * Delaware?" with the Delaware River - the lookup had returned that river's article - and "who is
 * the lieutenant governor of Delaware?" with the one it remembered (live, 2026-10-27).
 */
@Slf4j
@Service
public class ModelAnswerFinder implements AnswerFinder {

    static final String PROMPT = """
            You check whether some passages answer a question. Each passage starts with its source \
            in square brackets. Find the one sentence that answers the question itself - not one \
            that is only about the same subject, a similar name, or a related place. Copy it exactly \
            as written. A question asking for an overview of something, or what it is known for, is \
            answered by the first sentence about it. If no sentence answers it, say NONE: that is the \
            right answer when the passages are about something else.
            Answer in exactly three lines:
            source: <the source in square brackets before that sentence, or NONE>
            sentence: <the sentence, copied exactly, or NONE>
            answer: <the few words of that sentence that answer the question - a name, a number, a \
            date - copied, or NONE>""";

    /** Share of a sentence's telling words that must be in its passage when not copied exactly. */
    static final double NEAR_COPY = 0.9;

    private static final Pattern SOURCE = Pattern.compile("source:\\s*(.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SENTENCE = Pattern.compile("sentence:\\s*(.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANSWER = Pattern.compile("answer:\\s*(.+)", Pattern.CASE_INSENSITIVE);

    private final ChatModel chatModel;

    public ModelAnswerFinder(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public Optional<SourceCheck> find(String question, SortedQuestion sorted, List<SourcePassage> passages) {
        if (passages.isEmpty()) {
            return Optional.of(SourceCheck.NOT_FOUND);
        }
        String asked = "Question: " + question
                + (sorted.lookup() == null ? "" : "\n(It asks: " + sorted.lookup() + ")")
                + "\n\nPassages:\n" + passages.stream()
                .map(passage -> "[" + passage.citation() + "] " + passage.text())
                .collect(Collectors.joining("\n\n"));
        try {
            String reply = ShortModelCall.ask(chatModel, PROMPT, asked, 260);
            if (reply == null) {
                return Optional.empty();
            }
            log.debug("Answer finder for subject '{}', lookup '{}' replied: {}", sorted.subject(), sorted.lookup(), reply);
            SourceCheck check = check(reply, passages, asAsked(sorted, question));
            log.info("The sources {} the question", check.answered() ? "answer" : "don't answer");
            return Optional.of(check);
        } catch (RuntimeException e) {
            log.warn("Finding the answer in the sources failed ({}); answering unchecked", e.getClass().getSimpleName());
            // Where it failed, for whoever turns this class's logging up; the message may quote the
            // passages or the question, so it stays out of the warning (a single IllegalArgumentException
            // in the 1.0 dry run, 2026-11-11, could not be traced from the class name alone).
            log.debug("Answer finder failure", e);
            return Optional.empty();
        }
    }

    /**
     * The model's reply checked against the passages: its sentence counts only if a passage holds
     * it, copied or nearly (all its numbers, and {@link #NEAR_COPY} of its other words).
     */
    static SourceCheck check(String reply, List<SourcePassage> passages, SortedQuestion sorted) {
        String sentence = line(SENTENCE, reply);
        if (sentence == null) {
            return SourceCheck.NOT_FOUND;
        }
        String named = line(SOURCE, reply);
        String citation = named == null ? null : named.replaceAll("^\\[|]$", "").strip();
        // The named passage first, then any other: the model sometimes names the wrong one.
        List<SourcePassage> ordered = passages.stream()
                .sorted((a, b) -> Boolean.compare(!a.citation().equals(citation), !b.citation().equals(citation)))
                .toList();
        for (SourcePassage passage : ordered) {
            if (holds(passage.text(), sentence)) {
                if (!namesTheSubject(passage.citation() + " " + sentence, sorted) && !titledByTheName(passage, sorted)) {
                    log.info("The answering sentence the model gave doesn't name the question's subject; treating it as not found");
                    return SourceCheck.NOT_FOUND;
                }
                // Kept only when the sentence holds it: it's what a reply is checked against.
                String answer = line(ANSWER, reply);
                boolean inSentence = answer != null
                        && normalized(sentence).contains(normalized(answer)) && !normalized(answer).isEmpty();
                return new SourceCheck(passage.citation(), sentence, inSentence ? answer : null);
            }
        }
        log.info("The answering sentence the model gave isn't in the sources; treating it as not found");
        return SourceCheck.NOT_FOUND;
    }

    /** Words for the kind of place a subject is, which its article's title may leave out. */
    private static final Set<String> PLACE_KINDS = Set.of("island", "islands", "river", "lake", "bay", "beach",
            "mountain", "mount", "city", "town", "village");

    /**
     * The question's subject without the place-kind words the sorter added and the user didn't
     * write: asked "Chincoteague", the sorter gave "Chincoteague Island", which the town's article
     * ("Chincoteague, Virginia") doesn't hold as a phrase, and the right source was thrown away
     * (live, 2026-10-30). Names it added stay: "Delaware" in "Milford, Delaware" is what keeps
     * Milford, Pennsylvania out.
     */
    static SortedQuestion asAsked(SortedQuestion sorted, String question) {
        if (sorted.subject() == null) {
            return sorted;
        }
        // A set the question's repeated words fit in: Set.of threw on the second "the" of "the
        // latest news about the James Webb Space Telescope", and the reply went out unchecked (dry run, 2026-11-11).
        Set<String> written = Arrays.stream(singular(normalized(question)).split(" ")).collect(Collectors.toSet());
        String kept = Arrays.stream(sorted.subject().split("\\s+"))
                .filter(word -> {
                    String plain = normalized(word);
                    return !PLACE_KINDS.contains(plain) || written.contains(singular(plain));
                })
                .collect(Collectors.joining(" "));
        return kept.isBlank() || kept.equals(sorted.subject()) ? sorted
                : new SortedQuestion(sorted.kind(), kept.replaceAll(",$", ""), sorted.lookup());
    }

    /** Small words a described subject is made of, which don't show a sentence is about it. */
    private static final Set<String> DESCRIBING = Set.of("and", "for", "from", "with", "the", "into", "about");

    /** Words in a name that a sentence about it needn't repeat ("Apple Inc." is answered about Apple). */
    private static final Set<String> NOT_NAMING = Set.of("the", "inc", "corporation", "corp", "ltd", "llc", "company", "co");

    /**
     * Whether {@code text} (an answering sentence with its article's title) names what the question
     * is about: its subject as a phrase, without parentheses or a company suffix ("Milford,
     * Delaware", "Java", "Apple"); or, for a question without one, every capitalized word of its
     * lookup ("Seaford", "Dover"). The model accepted "The Delaware River is a major river" for the
     * river through Milford, Delaware, then Milford, Pennsylvania's "situated near the upper
     * Delaware River" - which holds both words, but not the phrase - and the English Channel's
     * "Strait of Dover" for the distance from Seaford to Dover (live, 2026-10-27). Plurals count as
     * the word: the governor's sentence came from "List of governors of Delaware".
     */
    static boolean namesTheSubject(String text, SortedQuestion sorted) {
        String said = " " + Arrays.stream(singular(normalized(text)).split(" "))
                .filter(word -> !NOT_NAMING.contains(word)).collect(Collectors.joining(" ")) + " ";
        if (sorted.subject() != null) {
            String phrase = Arrays.stream(singular(normalized(sorted.subject().replaceAll("\\([^)]*\\)", " "))).split(" "))
                    .filter(word -> !NOT_NAMING.contains(word)).collect(Collectors.joining(" "));
            if (phrase.isEmpty() || said.contains(" " + phrase + " ")) {
                return true;
            }
            // A subject that describes rather than names ("total solar eclipse visibility in the
            // United States") is in no title as a phrase: most of its words will do. Not for names,
            // which are short: "Milford, Delaware" must stay a phrase (Milford, Pennsylvania holds both words).
            List<String> words = Arrays.stream(phrase.split(" "))
                    .filter(word -> word.length() >= 3 && !DESCRIBING.contains(word)).toList();
            return words.size() >= 4
                    && words.stream().filter(word -> said.contains(" " + word + " ")).count() * 3 >= words.size() * 2L;
        }
        if (sorted.lookup() == null) {
            return true;
        }
        List<String> names = Arrays.stream(sorted.lookup().split("[^\\p{L}\\p{N}]+"))
                .filter(word -> word.length() >= 3 && Character.isUpperCase(word.charAt(0)))
                .map(word -> singular(word.toLowerCase(Locale.ROOT)))
                .filter(word -> !NOT_NAMING.contains(word))
                .toList();
        // A route is between two places; a lookup naming one ("distance from [previous subject] to
        // Dover", live) let the English Channel's "Strait of Dover" through.
        if (sorted.kind() == QuestionKind.ROUTE && names.stream().distinct().count() < 2) {
            return false;
        }
        return names.stream().allMatch(word -> said.contains(" " + word + " "));
    }

    /**
     * Whether the passage's article is titled with the subject's name alone, the part before its
     * first comma, and its text names the rest: asked the population of "Lyon, France", Wikipedia's
     * "Lyon" was thrown away for not holding "Lyon, France" (live, 2026-10-30). The text must say
     * "France": Wikipedia's "Dover" is the English town, not Dover, Delaware. A title naming another
     * place ("Milford, Pennsylvania" for "Milford, Delaware") is not the name alone.
     */
    static boolean titledByTheName(SourcePassage passage, SortedQuestion sorted) {
        String subject = sorted.subject();
        if (subject == null || !subject.contains(",")) {
            return false;
        }
        String title = passage.citation().substring(passage.citation().indexOf(':') + 1);
        String name = normalized(subject.substring(0, subject.indexOf(',')));
        String rest = normalized(subject.substring(subject.indexOf(',') + 1));
        return !name.isEmpty() && !rest.isEmpty() && normalized(title).equals(name)
                && (" " + normalized(passage.text()) + " ").contains(" " + rest + " ");
    }

    /** Each word without a plural "s", so "List of governors of Delaware" names "Governor of Delaware". */
    static String singular(String words) {
        return words.replaceAll("(?<=\\p{L}{3})s\\b", "");
    }

    static boolean holds(String passage, String sentence) {
        String text = normalized(passage);
        String wanted = normalized(sentence);
        if (wanted.isEmpty()) {
            return false;
        }
        if (text.contains(wanted)) {
            return true;
        }
        List<String> textWords = List.of(text.split(" "));
        List<String> words = Arrays.stream(wanted.split(" "))
                .filter(word -> word.length() >= 3 || word.chars().anyMatch(Character::isDigit)).toList();
        if (words.isEmpty() || words.stream().filter(word -> word.chars().anyMatch(Character::isDigit))
                .anyMatch(number -> !textWords.contains(number))) {
            return false;
        }
        long present = words.stream().filter(textWords::contains).count();
        return present >= Math.ceil(words.size() * NEAR_COPY);
    }

    private static String normalized(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("(?<=\\d),(?=\\d)", "")
                .replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    private static String line(Pattern pattern, String text) {
        Matcher found = pattern.matcher(text);
        if (!found.find()) {
            return null;
        }
        String value = found.group(1).replaceAll("^[\"*\\s]+|[\"*\\s]+$", "");
        return value.isEmpty() || value.replaceAll("\\.$", "").equalsIgnoreCase("none") ? null : value;
    }
}
