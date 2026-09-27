package com.knoden.pim.events.form;

import java.util.regex.Pattern;

/** Phone-number input - renders as a text box. Deliberately loose (digits/+/-/()/spaces, 6+ chars)
 * rather than full E.164 validation, matching the codebase's existing shallow-validation style for
 * contact fields (see BaseContactService). */
public final class PhoneFormField extends AbstractFormField {

    private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+()\\-\\s]{6,}$");

    public PhoneFormField(String key, String label, boolean required, boolean multiValue) {
        super(key, label, required, multiValue);
    }

    @Override
    protected String validateSingleValue(String value) {
        return PHONE_PATTERN.matcher(value).matches() ? null : label() + " must be a valid phone number";
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitPhone(this);
    }
}
