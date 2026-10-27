package com.knoden.pim.ai.routing;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sorts a question with the chat model itself: a short, separate call before the answer. Plain
 * "type:/lookup:" lines rather than a JSON schema, so it works on every backend PIM can use, not
 * just Ollama. Thinking is turned off where the backend has it: with it, gemma4:latest took several
 * seconds per question instead of one, for the same labels.
 */
@Slf4j
@Service
public class ModelQuestionSorter implements QuestionSorter {

    /**
     * Measured 2026-10-27 against 154 hand-labeled questions (50 of them written after the prompt
     * was settled): gemma4:latest 97%. The two follow-up examples matter: without them, "which
     * county is it in?" after "seaford delaware" was sorted as personal and would have been answered
     * "I don't have that saved".
     */
    static final String PROMPT = """
            You sort a user's question to a personal assistant into one type, so the assistant knows \
            where to find the answer. The types:
            - personal: asks about the user themselves - "my", "I", "me": their family, pets, \
            appointments, notes, documents, money, work, or what they saved. A question about a place, \
            person or thing in the world is never personal, even as a follow-up.
            - action: tells the assistant to do something - remember or note a fact, schedule, remind, \
            add, save, log, cancel, move, mark done.
            - world: a fact about the world, lasting or current - history, geography, science, \
            definitions, a place, person or thing named on its own, weather, news, prices, who holds an \
            office now, the latest version of something, sports results, upcoming events.
            - math: a calculation, a unit conversion (ounces, cups, miles), a time zone, or today's \
            date, time or day of the week, or counting days.
            - route: distance, travel time, directions between places, or the nearest place of a kind.
            - reasoning: how to do something, advice, explanations of how things work, writing or \
            rewriting text, plans, comparisons, ideas.
            - chat: greetings, thanks, short replies, or questions about the assistant itself.
            A follow-up question takes its subject from the previous question: "which county is it \
            in?" after "seaford delaware" asks a fact about Seaford, so it is world; "what breed is \
            he?" after "what is my dog's name?" asks about the user's dog, so it is personal.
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
            ChatResponse response = chatModel.call(new Prompt(
                    List.of(new SystemMessage(PROMPT), new UserMessage(asked)), options()));
            String text = response == null || response.getResult() == null ? null
                    : response.getResult().getOutput().getText();
            Optional<SortedQuestion> sorted = parse(text);
            if (sorted.isEmpty()) {
                log.warn("Couldn't sort the question; answering it unsorted");
            }
            return sorted;
        } catch (RuntimeException e) {
            log.warn("Sorting the question failed ({}); answering it unsorted", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** The chat model's own options, short and without thinking where the backend is Ollama. */
    private ChatOptions options() {
        ChatOptions defaults = chatModel.getOptions();
        if (defaults instanceof OllamaChatOptions ollama) {
            return ollama.mutate().disableThinking().temperature(0.0).numPredict(80).build();
        }
        return defaults == null ? null : defaults.mutate().temperature(0.0).maxTokens(80).build();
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
