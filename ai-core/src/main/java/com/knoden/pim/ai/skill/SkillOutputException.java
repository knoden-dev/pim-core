package com.knoden.pim.ai.skill;

/**
 * Thrown by {@link AislSkillAdapter} when a generated skill's output never parsed/validated
 * after all retry attempts. Carries the model's last raw text separately from the exception's
 * own (technical, log-only) message, so callers can decide whether it's safe to show the user
 * directly - e.g. a small local model asked to clarify sometimes just answers in plain prose
 * instead of the required JSON envelope, and that prose is often a perfectly good response, not
 * a failure worth hiding behind a generic error.
 */
public class SkillOutputException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String rawText;

    public SkillOutputException(String skill, String rawText, Throwable cause) {
        super("Generated skill " + skill + " returned invalid output: " + rawText, cause);
        this.rawText = rawText;
    }

    /**
     * True when the raw text reads as plain prose rather than an attempted-but-broken JSON
     * payload - i.e. safe to show the user directly instead of a generic fallback message. A
     * response that starts with '{' or '[' was very likely a genuine JSON attempt that broke
     * partway through (truncation, a stray bracket) and would look like garbage if displayed.
     */
    public boolean isDisplayableProse() {
        if (rawText == null || rawText.isBlank()) {
            return false;
        }
        String trimmed = rawText.strip();
        return !trimmed.startsWith("{") && !trimmed.startsWith("[");
    }

    public String rawText() {
        return rawText;
    }
}
