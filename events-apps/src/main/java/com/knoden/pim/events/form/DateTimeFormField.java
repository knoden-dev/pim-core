package com.knoden.pim.events.form;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

/** A date and a time of day in one input - renders as a {@code YYYY-MM-DD HH:mm} text box. Raw
 * values are ISO-8601 ({@link LocalDateTime}'s own format, {@code 2026-10-27T14:30}), with a space
 * accepted in place of the {@code T}, since that is how a person types it. The one-box sibling of
 * {@link DateFormField} plus {@link TimeFormField}, for an ad hoc form asking when something starts:
 * every model tested asked for this type on its own. */
public final class DateTimeFormField extends AbstractFormField {

    public DateTimeFormField(String key, String label, boolean required, boolean multiValue) {
        super(key, label, required, multiValue);
    }

    /** The value as an ISO-8601 date-time, or null if it isn't one. */
    public static LocalDateTime parse(String value) {
        try {
            return LocalDateTime.parse(value.strip().replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    @Override
    protected String validateSingleValue(String value) {
        return parse(value) != null ? null : label() + " must be a valid date and time (YYYY-MM-DD HH:mm)";
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitDateTime(this);
    }
}
