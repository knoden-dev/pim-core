package com.knoden.pim.ai.routing;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sorts a question with the chat model itself: a short, separate call before the answer. Plain
 * "type:/subject:/lookup:" lines rather than a JSON schema, so it works on every backend PIM can use,
 * not just Ollama (see ShortModelCall).
 */
@Slf4j
@Service
public class ModelQuestionSorter implements QuestionSorter {

    /**
     * Measured against 154 hand-labeled questions (sorting-questions.tsv; SortingQuestionsRun):
     * gemma4:latest 150 on 2026-10-27, 147 once the subject line and route example were added, 152
     * on 2026-10-29 with spoons, the time somewhere, the nearest place's examples, "why" in nature
     * and the writer follow-up. At temperature 0 it is deterministic (five runs, every reply the same
     * to the letter), so one run measures a change. Other wordings also reached 152 but moved the
     * misses onto questions where they hurt (the time in Tokyo, a follow-up about a CEO); the two left
     * ("why is the sky blue?", "how many tablespoons in a cup?" as world) are still looked up and
     * answered. The follow-up examples matter: without them, "which county is it in?" after "seaford
     * delaware" was sorted as personal and would have been answered "I don't have that saved".
     * <p>
     * 2026-12-23: the people the user knows. "I'm going to Maria's for dinner this week. When is it, and
     * what should I bring for dessert?" was looked up in the world ("Maria's dinner date") and answered
     * "nothing saved" with the dinner and a note about Maria saved, as was "where does Kevin live now?".
     * 48 questions added, 20 of them never tuned against: 43 right before, 48 after; the first 154 as before.
     */
    static final String PROMPT = """
            You sort a user's question to a personal assistant into one type, so the assistant knows \
            where to find the answer. The types:
            - personal: asks about the user themselves - "my", "I", "me": their family, pets, \
            appointments, plans, notes, documents, money, work, or what they saved. It is also personal \
            when it asks about someone the user knows, called only by a first or family name \
            ("where does Kevin live?", "when is dinner at Maria's?"). A question about a place, \
            business, well-known person or thing in the world is never personal, even as a follow-up.
            - action: tells the assistant to do something - remember or note a fact, schedule, remind, \
            add, save, log, cancel, move, mark done.
            - world: a fact about the world, lasting or current - history, geography, science, \
            definitions, a place, person or thing named on its own, weather, news, prices, who holds an \
            office now, the latest version of something, sports results, upcoming events.
            - math: a calculation, a unit conversion (ounces, cups, spoons, miles), what time it is \
            somewhere or the time difference between places, today's date, time or day of the week, \
            or counting days.
            - route: distance, travel time, directions between places, or the nearest place of a kind \
            to somewhere (the closest pharmacy, gas station or train station).
            - reasoning: how to do something, advice, explanations of how or why things work or happen \
            (in nature too), writing or rewriting text, plans, comparisons, ideas.
            - chat: greetings, thanks, short replies, or questions about the assistant itself.
            A follow-up question takes its subject from the previous question: "which county is it \
            in?" after "seaford delaware" asks a fact about Seaford, so it is world; "what breed is \
            he?" after "what is my dog's name?" asks about the user's dog, so it is personal; "when was \
            she born?" after "who wrote Frankenstein?" asks about that writer, so it is world; "how far \
            is it from Dover?" after "seaford delaware" is route, with lookup "distance from Seaford, \
            Delaware to Dover, Delaware".
            Answer in exactly three lines:
            type: <one of personal, action, world, math, route, reasoning, chat>
            subject: <for world only: the one place, person, organization, office or thing the \
            question names, by the full name an encyclopedia would give it, e.g. "Lewes, Delaware", \
            "Java (programming language)", "President of the United States" - never the answer \
            itself; for the other types: none>
            lookup: <for world and route only: what to look up, standing on its own - the subject's \
            full name (a place with its state, a product with what it is) and what is asked, e.g. \
            "Seaford, Delaware county" or "Java programming language latest version"; never the answer \
            itself, even when you know it; for the other types: none>""";

    private static final Pattern TYPE = Pattern.compile("type:\\s*\\**\\s*([a-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOKUP = Pattern.compile("lookup:\\s*(.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SUBJECT = Pattern.compile("subject:\\s*(.+)", Pattern.CASE_INSENSITIVE);

    private final ChatModel chatModel;

    public ModelQuestionSorter(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public Optional<SortedQuestion> sort(String question, String previousQuestion) {
        String asked = (previousQuestion == null ? "" : "Previous question: " + previousQuestion + "\n")
                + "Question: " + question;
        try {
            Optional<SortedQuestion> sorted = parse(ShortModelCall.ask(chatModel, PROMPT, asked, 120));
            if (sorted.isEmpty()) {
                log.warn("Couldn't sort the question; answering it unsorted");
            }
            return sorted;
        } catch (RuntimeException e) {
            log.warn("Sorting the question failed ({}); answering it unsorted", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** The kind and lookup from the model's "type:/lookup:" lines, or empty for an unknown type. */
    static Optional<SortedQuestion> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher type = TYPE.matcher(text);
        if (!type.find()) {
            return Optional.empty();
        }
        QuestionKind kind;
        try {
            kind = QuestionKind.valueOf(type.group(1).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        String subject = kind == QuestionKind.WORLD ? line(SUBJECT, text) : null;
        String lookup = kind.answeredFromTheWorld() ? line(LOOKUP, text) : null;
        return Optional.of(new SortedQuestion(kind, subject, lookup));
    }

    /** The line's value without quotes, bold or a closing period, or null when missing or "none". */
    private static String line(Pattern pattern, String text) {
        Matcher found = pattern.matcher(text);
        if (!found.find()) {
            return null;
        }
        String value = found.group(1).replaceAll("^[\"*\\s]+|[\"*.\\s]+$", "");
        return value.isEmpty() || value.equalsIgnoreCase("none") ? null : value;
    }
}
