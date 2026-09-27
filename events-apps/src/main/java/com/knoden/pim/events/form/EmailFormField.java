package com.knoden.pim.events.form;

import java.util.regex.Pattern;

/** Email-address input - renders as a text box. */
public final class EmailFormField extends AbstractFormField {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    public EmailFormField(String key, String label, boolean required, boolean multiValue) {
        super(key, label, required, multiValue);
    }

    @Override
    protected String validateSingleValue(String value) {
        return EMAIL_PATTERN.matcher(value).matches() ? null : label() + " must be a valid email";
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitEmail(this);
    }
}
