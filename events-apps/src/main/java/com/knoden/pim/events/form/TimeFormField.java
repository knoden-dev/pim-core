package com.knoden.pim.events.form;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;

/** Time-of-day input - renders as an {@code HH:mm} text box. Raw values are ISO-8601
 * ({@link LocalTime}'s own {@code toString()} format: {@code HH:mm} or {@code HH:mm:ss}), which is
 * what {@code LocalTime.parse} round-trips to/from, so no other format needs to be accepted. The
 * sibling of {@link DateFormField} - a calendar appointment needs both a date and a start/end
 * time, and the date picker alone can't capture the latter. */
public final class TimeFormField extends AbstractFormField {

    public TimeFormField(String key, String label, boolean required, boolean multiValue) {
        super(key, label, required, multiValue);
    }

    @Override
    protected String validateSingleValue(String value) {
        try {
            LocalTime.parse(value);
            return null;
        } catch (DateTimeParseException e) {
            return label() + " must be a valid time (HH:mm)";
        }
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitTime(this);
    }
}
