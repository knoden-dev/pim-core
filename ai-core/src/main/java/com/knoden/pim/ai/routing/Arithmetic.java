package com.knoden.pim.ai.routing;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * Evaluates one arithmetic expression exactly as written: numbers, + - * / ^, parentheses and sqrt.
 * Nothing else is read, so a model's expression can never do more than arithmetic (see
 * {@link ModelCalculator}).
 */
public final class Arithmetic {

    private final String text;
    private int at;

    private Arithmetic(String text) {
        this.text = text;
    }

    /** The expression's value, or empty when it isn't one this reads or has no finite value. */
    public static Optional<Double> evaluate(String expression) {
        if (expression == null || expression.isBlank()) {
            return Optional.empty();
        }
        String plain = expression.replace('×', '*').replace('÷', '/').replace('−', '-').replace("**", "^")
                .replaceAll("(?<=\\d),(?=\\d{3})", "").replace(" ", "");
        try {
            Arithmetic parser = new Arithmetic(plain);
            double value = parser.sum();
            return parser.at == plain.length() && Double.isFinite(value) ? Optional.of(value) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** A value as a reply would give it: ten significant digits, at most six decimals, no trailing zeros. */
    public static String format(double value) {
        BigDecimal exact = new BigDecimal(value).round(new MathContext(10, RoundingMode.HALF_UP));
        if (exact.scale() > 6) {
            exact = exact.setScale(6, RoundingMode.HALF_UP);
        }
        String plain = exact.stripTrailingZeros().toPlainString();
        return plain.equals("-0") ? "0" : plain;
    }

    private double sum() {
        double value = product();
        while (at < text.length() && (peek() == '+' || peek() == '-')) {
            value = text.charAt(at++) == '+' ? value + product() : value - product();
        }
        return value;
    }

    private double product() {
        double value = unary();
        while (at < text.length() && (peek() == '*' || peek() == '/')) {
            value = text.charAt(at++) == '*' ? value * unary() : value / unary();
        }
        return value;
    }

    /** A sign applies after the power: -2^2 is -4. */
    private double unary() {
        if (at < text.length() && (peek() == '-' || peek() == '+')) {
            return text.charAt(at++) == '-' ? -unary() : unary();
        }
        return power();
    }

    private double power() {
        double base = atom();
        if (at < text.length() && peek() == '^') {
            at++;
            return Math.pow(base, unary());
        }
        return base;
    }

    private double atom() {
        if (text.startsWith("sqrt(", at)) {
            at += 4;
            return Math.sqrt(atom());
        }
        if (at < text.length() && peek() == '(') {
            at++;
            double value = sum();
            expect(')');
            return value;
        }
        int start = at;
        while (at < text.length() && (Character.isDigit(peek()) || peek() == '.')) {
            at++;
        }
        if (start == at) {
            throw new IllegalArgumentException("a number expected at " + at);
        }
        return Double.parseDouble(text.substring(start, at));
    }

    private void expect(char wanted) {
        if (at >= text.length() || peek() != wanted) {
            throw new IllegalArgumentException("'" + wanted + "' expected at " + at);
        }
        at++;
    }

    private char peek() {
        return text.charAt(at);
    }
}
