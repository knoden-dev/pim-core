package com.knoden.pim.events.form;

/** Free-text input, no format restriction - renders as a single-line text box. */
public final class TextFormField extends AbstractFormField {

    public TextFormField(String key, String label, boolean required, boolean multiValue) {
        super(key, label, required, multiValue);
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitText(this);
    }
}
