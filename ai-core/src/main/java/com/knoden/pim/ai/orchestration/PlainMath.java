package com.knoden.pim.ai.orchestration;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LaTeX in a reply, written out as plain text. gemma4 writes maths and units as LaTeX
 * ("$60 \text{ mph} \times 2.5 \text{ hours}$", "$$F = C \times \frac{9}{5} + 32$$", up to eight
 * answers of a 56-question run, 2026-10-29), which no PIM output area renders: the user saw the
 * backslashes. Only a span between dollar signs holding a LaTeX command, a superscript or a lone
 * letter counts, so prices ("$84.50 and $12") stay as they are.
 */
final class PlainMath {

    private PlainMath() {
    }

    /** $$...$$ first (a display formula), then $...$ on one line. */
    // An escaped dollar (a price inside a formula, "\\$84.50") belongs to the span, not its end.
    private static final Pattern SPAN = Pattern.compile("\\$\\$(.+?)\\$\\$|(?<!\\\\)\\$((?:\\\\\\$|[^$\\n])+?)(?<!\\\\)\\$", Pattern.DOTALL);
    private static final Pattern LATEX = Pattern.compile("\\\\[a-zA-Z]+|\\^");
    private static final Pattern WRAPPER = Pattern.compile("\\\\(?:text|mathrm|textbf|mathbf|operatorname|mbox)\\s*\\{([^{}]*)}");
    private static final Pattern FRACTION = Pattern.compile("\\\\[dt]?frac\\s*\\{([^{}]*)}\\s*\\{([^{}]*)}");
    private static final Pattern ROOT = Pattern.compile("\\\\sqrt\\s*\\{([^{}]*)}");
    private static final Pattern SUPERSCRIPT = Pattern.compile("\\^\\{([-0-9]+)}|\\^([0-9])");
    private static final Pattern COMMAND = Pattern.compile("\\\\([a-zA-Z]+)");

    /** Commands with a plain-text symbol; any other command loses its backslash. ("circ" only after
     * "^", turned into a degree sign first.) */
    private static final Map<String, String> SYMBOLS = symbols(
            "times", "×", "cdot", "·", "div", "÷", "approx", "≈", "pm", "±", "le", "≤", "leq", "≤",
            "ge", "≥", "geq", "≥", "neq", "≠", "ne", "≠", "to", "→", "rightarrow", "→", "infty", "∞",
            "pi", "π", "mu", "µ", "Delta", "Δ", "degree", "°", "circ", "°", "left", "", "right", "",
            "quad", " ", "qquad", " ");

    /** A command with a symbol, ending where its name ends. */
    private static final Pattern SYMBOL = Pattern.compile("\\\\(" + String.join("|", SYMBOLS.keySet().stream()
            .sorted((a, b) -> b.length() - a.length()).toList()) + ")(?![a-zA-Z])");

    private static final String DIGITS = "0123456789-";
    private static final String RAISED = "⁰¹²³⁴⁵⁶⁷⁸⁹⁻";

    static String plain(String reply) {
        if (reply == null || reply.indexOf('$') < 0) {
            return reply;
        }
        Matcher span = SPAN.matcher(reply);
        StringBuilder out = new StringBuilder();
        while (span.find()) {
            String math = span.group(1) != null ? span.group(1) : span.group(2);
            // A lone letter is a variable ("denoted $c$"), never a price.
            String replacement = LATEX.matcher(math).find() || math.strip().matches("[A-Za-z]")
                    ? written(math) : span.group();
            span.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        return span.appendTail(out).toString();
    }

    /** One formula as plain text. */
    static String written(String math) {
        String text = math.strip()
                .replace("\\$", "$").replace("\\%", "%").replace("\\,", " ").replace("\\;", " ")
                .replace("\\!", "").replace("\\ ", " ");
        text = text.replaceAll("\\^\\s*\\{?\\s*\\\\circ\\s*}?", "°");
        // Symbols before unwrapping \text{...}: "\text{m}\cdot\text{s}" would read "m\cdots".
        text = SYMBOL.matcher(text).replaceAll(m -> Matcher.quoteReplacement(SYMBOLS.get(m.group(1))));
        String before;
        do {
            before = text;
            text = WRAPPER.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group(1)));
            text = FRACTION.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + "/" + m.group(2)));
            text = ROOT.matcher(text).replaceAll(m -> Matcher.quoteReplacement("√" + m.group(1)));
        } while (!text.equals(before));
        text = SUPERSCRIPT.matcher(text).replaceAll(m -> raised(m.group(1) != null ? m.group(1) : m.group(2)));
        text = COMMAND.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group(1)));
        return text.replace("{", "").replace("}", "").replaceAll("[ \\t]{2,}", " ").strip();
    }

    private static String raised(String digits) {
        StringBuilder raised = new StringBuilder();
        for (char c : digits.toCharArray()) {
            raised.append(RAISED.charAt(DIGITS.indexOf(c)));
        }
        return raised.toString();
    }

    private static Map<String, String> symbols(String... pairs) {
        Map<String, String> symbols = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            symbols.put(pairs[i], pairs[i + 1]);
        }
        return symbols;
    }
}
