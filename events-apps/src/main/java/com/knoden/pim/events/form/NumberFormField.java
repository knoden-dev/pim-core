package com.knoden.pim.events.form;

/** Numeric input - renders as a text box restricted to numeric entry. */
public final class NumberFormField extends AbstractFormField {

    public NumberFormField(String key, String label, boolean required, boolean multiValue) {
        super(key, label, required, multiValue);
    }

    @Override
    protected String validateSingleValue(String value) {
        try {
            Double.parseDouble(value);
            return null;
        } catch (NumberFormatException e) {
            return label() + " must be a number";
        }
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitNumber(this);
    }
}
