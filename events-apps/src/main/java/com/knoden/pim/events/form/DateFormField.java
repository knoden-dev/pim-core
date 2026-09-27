package com.knoden.pim.events.form;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** Calendar-date input - renders as a date picker. Raw values are ISO-8601 ({@link LocalDate}'s own
 * {@code toString()} format), which is exactly what a JavaFX {@code DatePicker}'s {@code LocalDate}
 * value round-trips to/from, so no other format needs to be accepted. */
public final class DateFormField extends AbstractFormField {

    public DateFormField(String key, String label, boolean required, boolean multiValue) {
        super(key, label, required, multiValue);
    }

    @Override
    protected String validateSingleValue(String value) {
        try {
            LocalDate.parse(value);
            return null;
        } catch (DateTimeParseException e) {
            return label() + " must be a valid date";
        }
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitDate(this);
    }
}
