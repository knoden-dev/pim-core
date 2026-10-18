package com.knoden.pim.events.form;

/**
 * Shared base for every concrete {@link FormField} - holds the four common properties and
 * implements {@link #validate} once for all of them: required/blank handling, plus (for a
 * {@link #multiValue()} field) splitting the raw comma-joined string and validating each token, so
 * a leaf only ever has to implement its own single-value format rule via {@link #validateSingleValue}.
 * <p>
 * A plain final class rather than a record, deliberately: a record can't extend a stateful abstract
 * class, and this hierarchy needs the base tier above to hold real shared logic, not just a marker
 * interface. Immutability is preserved the ordinary way instead - private final fields, set only in
 * the constructor, no setters.
 * <p>
 * {@code sealed ... permits} closes the field-type vocabulary to these - see
 * {@link FormFieldVisitor}'s Javadoc for why that closure matters, and the "add a form field type"
 * rule in the PIM forms design notes: a new leaf is added here, in {@code events}, never inside a
 * {@code pimi-*} module (which physically cannot extend a sealed base it isn't permitted to).
 */
public abstract sealed class AbstractFormField implements FormField
        permits TextFormField, MultilineTextFormField, NumberFormField, DateFormField,
        TimeFormField, DateTimeFormField, EmailFormField, PhoneFormField, SelectFormField, PasswordFormField, FileFormField {

    private final String key;
    private final String label;
    private final boolean required;
    private final boolean multiValue;

    protected AbstractFormField(String key, String label, boolean required, boolean multiValue) {
        this.key = key;
        this.label = label;
        this.required = required;
        this.multiValue = multiValue;
    }

    @Override public String key() { return key; }
    @Override public String label() { return label; }
    @Override public boolean required() { return required; }
    @Override public boolean multiValue() { return multiValue; }

    @Override
    public final String validate(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return required ? label + " is required" : null;
        }
        if (!multiValue) {
            return validateSingleValue(rawValue.trim());
        }
        for (String part : rawValue.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            String error = validateSingleValue(trimmed);
            if (error != null) return error;
        }
        return null;
    }

    /** One already-trimmed, non-blank token - called once for a single-value field's whole raw
     * value, or once per comma-separated part for a multi-value field. Free-text types accept
     * anything and don't override this. */
    protected String validateSingleValue(String value) {
        return null;
    }
}
