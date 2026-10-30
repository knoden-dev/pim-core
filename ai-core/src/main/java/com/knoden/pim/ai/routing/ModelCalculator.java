package com.knoden.pim.ai.routing;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The chat model writes the question as one arithmetic expression, in a short side call (see
 * ShortModelCall), and {@link Arithmetic} works it out: writing down the calculation is reading,
 * which small models do well, and doing it is arithmetic, which they don't - gemma4 converted
 * 5 feet 10 inches to 179.1 and 179.2 cm in two runs, 177.8 in another (live, 2026-10-30).
 */
@Slf4j
@Service
public class ModelCalculator implements Calculator {

    static final String PROMPT = """
            You turn a question into one arithmetic expression that answers it, for a calculator. Use \
            only numbers, + - * / ^, parentheses and sqrt( ), with every unit factor written as a \
            number (1 inch = 2.54 cm, 1 mile = 1.609344 km, 1 pound = 0.45359237 kg, 1 cup = 16 \
            tablespoons). Examples:
            "6 feet 1 inch in cm" -> (6 * 12 + 1) * 2.54
            "20% of $60" -> 60 * 20 / 100
            "100 F in Celsius" -> (100 - 32) * 5 / 9
            "20 C in Fahrenheit" -> 20 * 9 / 5 + 32
            "saving $50 a week for a year" -> 50 * 52
            "$2,000 at 3% a year for 5 years" -> 2000 * (1 + 3/100)^5
            "monthly payment on a $10,000 loan at 5% for 3 years" -> 10000 * (5/1200) / (1 - (1 + 5/1200)^(-36))
            "from 80 to 100, what percent change" -> (100 - 80) / 80 * 100
            A follow-up takes its numbers from the previous question. When the answer needs today's \
            date, the time somewhere, a count of days, or a fact that isn't in the question, write NONE.
            Answer in exactly one line:
            expression: <the expression, or NONE>""";

    private static final Pattern EXPRESSION = Pattern.compile("expression:\\s*`*(.+?)`*\\s*$",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    private final ChatModel chatModel;

    public ModelCalculator(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public Optional<Calculation> calculate(String question, String previousQuestion) {
        String asked = (previousQuestion == null ? "" : "Previous question: " + previousQuestion + "\n")
                + "Question: " + question;
        try {
            Optional<Calculation> calculation = parse(ShortModelCall.ask(chatModel, PROMPT, asked, 100));
            log.info(calculation.isPresent() ? "Worked the question out" : "The question isn't a calculation");
            log.debug("Calculation: {}", calculation.map(c -> c.expression() + " = " + c.result()).orElse("none"));
            return calculation;
        } catch (RuntimeException e) {
            log.warn("Working the question out failed ({}); answering it uncalculated", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** The calculation from the model's "expression:" line, or empty for NONE or one that doesn't evaluate. */
    static Optional<Calculation> parse(String reply) {
        if (reply == null) {
            return Optional.empty();
        }
        // gemma4 mostly answers with the bare expression, without the label (probed 2026-10-30), and
        // writes money with its dollar signs ("$84.50 * 0.15$").
        Matcher found = EXPRESSION.matcher(reply);
        String line = found.find() ? found.group(1) : reply.strip().lines().findFirst().orElse("");
        String expression = line.replace("$", "").replace("`", "").strip().replaceAll("\\s*=\\s*$", "");
        if (expression.equalsIgnoreCase("none")) {
            return Optional.empty();
        }
        return Arithmetic.evaluate(expression).map(value -> new Calculation(expression, value));
    }
}
