package com.knoden.pim.ai.routing;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The chat model copies the wish, the worry and what rules the choice out from the records in a short side call (see
 * ShortModelCall), and only words that really are in them count. Asked for the verdict in one go,
 * gemma4 was against "take the job" and for "accept Elena's offer", the same job (2026-12-24); told to
 * say when a choice is close, it called settled ones close and, asked "should I turn it down?", gave
 * each option the other's reason. So both options are named here, each with its own reason. And "Ravi says no
 * hiking until 15 January" was passed over for "I don't have enough saved" until the answer was handed it.
 * The date has a line of its own because "answer by 15 January" was otherwise given as ruling the job out.
 */
@Slf4j
@Service
public class ModelChoiceWeigher implements ChoiceWeigher {

    static final String PROMPT = """
            You read a question someone asked about a choice, and things they saved. The question may be \
            put either way round ("should I go?", "should I stay?"): that changes nothing here. Answer in \
            exactly these six lines, copying words exactly where asked, or none:
            WISH: the words in which they write that they want, love or miss something the change would \
            give them, copied exactly, or none
            WORRY: the words in which they write that the same change scares, worries or troubles them, \
            copied exactly, or none
            STOP: the words in which someone forbids the change ("no running until May"), or a promise or \
            clash of times that makes it impossible, copied exactly, or none. A date to answer by, a price \
            or lower pay forbids nothing
            DATE: the words that say by when to answer an offer, copied exactly, or none
            CHANGE: the option that would give them the WISH, as something to do, in a few words ("adopt the cat")
            STAY: the opposite of CHANGE, which would spare them the WORRY, as something to do, in a few \
            words ("don't adopt the cat", "stay in the old flat")""";

    /** Words about when to answer, given as ruling the choice out now and then even so. */
    private static final Pattern DEADLINE = Pattern.compile("\\b(?:answer|decide|reply|respond|know)\\b.*\\bby\\b",
            Pattern.CASE_INSENSITIVE);

    /** Records past this are left out: a week's worth of them would make the side call a long one. */
    static final int MAX_SAVED_CHARS = 8000;
    private static final int MAX_OPTION_CHARS = 100;

    private final ChatModel chatModel;

    public ModelChoiceWeigher(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public Optional<WeighedChoice> weigh(String question, List<String> saved) {
        String records = String.join("\n", saved);
        if (records.isBlank()) {
            return Optional.empty();
        }
        if (records.length() > MAX_SAVED_CHARS) {
            records = records.substring(0, MAX_SAVED_CHARS);
        }
        try {
            Optional<WeighedChoice> weighed = parse(ShortModelCall.ask(chatModel, PROMPT,
                    "Question: " + question + "\n\nSaved:\n" + records, 250), records);
            log.info(weighed.isEmpty() ? "Nothing saved settles the choice or makes it a close one"
                    : weighed.get().close() ? "What is saved pulls both ways on the choice" : "What is saved rules the choice out");
            return weighed;
        } catch (RuntimeException e) {
            log.warn("Weighing the choice failed ({}); asking for a firm verdict", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    static Optional<WeighedChoice> parse(String reply, String records) {
        if (reply == null) {
            return Optional.empty();
        }
        String wish = line(reply, "WISH");
        String worry = line(reply, "WORRY");
        String stop = line(reply, "STOP");
        String change = line(reply, "CHANGE");
        String stay = line(reply, "STAY");
        // A question the user wrote ("but who walks them?") rules nothing out, though gemma4 gives it as such.
        boolean deadline = words(stop).equals(words(line(reply, "DATE"))) || DEADLINE.matcher(stop).find();
        if (in(records, stop) && !deadline && !stop.endsWith("?")) {
            return Optional.of(new WeighedChoice(stop, null, null, null, null));
        }
        if (!in(records, wish) || !in(records, worry) || words(wish).equals(words(worry))
                || !option(change) || !option(stay) || words(change).equals(words(stay))) {
            return Optional.empty();
        }
        return Optional.of(new WeighedChoice(null, wish, worry, change, stay));
    }

    private static String line(String reply, String label) {
        Matcher found = Pattern.compile("^\\W*" + label + "\\W*:[ \\t*]*(.*)$", Pattern.MULTILINE).matcher(reply);
        return found.find() ? found.group(1).strip().replaceAll("^[\"\u201c]+|[\"\u201d]+$", "").strip() : "";
    }

    private static boolean option(String text) {
        return !none(text) && text.length() <= MAX_OPTION_CHARS;
    }

    private static boolean none(String text) {
        return words(text).isEmpty() || words(text).equals("none");
    }

    /** Whether the words are in the records, whatever the case and punctuation. */
    private static boolean in(String records, String quoted) {
        return !none(quoted) && (" " + words(records) + " ").contains(" " + words(quoted) + " ");
    }

    private static String words(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
