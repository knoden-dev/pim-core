package com.knoden.pim.events.form;

import java.util.List;
import java.util.Map;

/**
 * One input in a module's structured capture form (see {@code ContextHandler#getFormFields}).
 * Every leaf's raw value - unsplit even for a {@link #multiValue()} field - is handed back verbatim
 * to that module's own {@code buildFormSaveMessage}, which owns interpreting it (e.g. splitting a
 * comma-separated multi-value field into a Set); {@link #validate} only ever gates the dialog UI, it
 * never changes what reaches {@code buildFormSaveMessage}.
 * <p>
 * {@code permits AbstractFormField} closes this to exactly the concrete field types declared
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

    /** The first field's error for these submitted values (a missing key counts as blank), or
     * null if every field accepts its value - the one check every client and the engine run. */
    static String firstError(List<? extends FormField> fields, Map<String, String> values) {
        for (FormField field : fields) {
            String error = field.validate(values.getOrDefault(field.key(), ""));
            if (error != null && !error.isBlank()) return error;
        }
        return null;
    }
}
