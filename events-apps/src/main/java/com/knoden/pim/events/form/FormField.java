package com.knoden.pim.events.form;

/**
 * One input in a module's structured capture form (see {@code ContextHandler#getFormFields}).
 * Every leaf's raw value - unsplit even for a {@link #multiValue()} field - is handed back verbatim
 * to that module's own {@code buildFormSaveMessage}, which owns interpreting it (e.g. splitting a
 * comma-separated multi-value field into a Set); {@link #validate} only ever gates the dialog UI, it
 * never changes what reaches {@code buildFormSaveMessage}.
 * <p>
 * {@code permits AbstractFormField} closes this to exactly the seven concrete field types declared
 * there - see {@link AbstractFormField}'s own Javadoc for why that closure is deliberate.
 */
public sealed interface FormField permits AbstractFormField {
    String key();
    String label();
    boolean required();
    boolean multiValue();

    /** Null if {@code rawValue} is acceptable, else a user-facing error message naming the field. */
    String validate(String rawValue);

    /** Double-dispatch hook for a renderer (see {@link FormFieldVisitor}) to build the right control
     * for this field's concrete type without any instanceof/switch on the {@code events} side. */
    <R> R accept(FormFieldVisitor<R> visitor);
}
