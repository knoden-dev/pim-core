package com.knoden.pim.events.form;

import java.util.List;

/** Single-choice-from-a-fixed-list input - renders as a dropdown. */
public final class SelectFormField extends AbstractFormField {

    private final List<String> options;

    public SelectFormField(String key, String label, boolean required, boolean multiValue, List<String> options) {
        super(key, label, required, multiValue);
        this.options = List.copyOf(options);
    }

    public List<String> options() {
        return options;
    }

    @Override
    protected String validateSingleValue(String value) {
        return options.contains(value) ? null : label() + " must be one of the available options";
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitSelect(this);
    }
}
