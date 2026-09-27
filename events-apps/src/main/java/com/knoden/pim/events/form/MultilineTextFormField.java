package com.knoden.pim.events.form;

/** Free-text input spanning multiple lines (e.g. notes) - renders as a text area. Never
 * multi-value: a repeatable set of whole paragraphs isn't a real rendering need, so this leaf
 * doesn't expose that option at all rather than defending against a case that can't arise. */
public final class MultilineTextFormField extends AbstractFormField {

    public MultilineTextFormField(String key, String label, boolean required) {
        super(key, label, required, false);
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitMultilineText(this);
    }
}
