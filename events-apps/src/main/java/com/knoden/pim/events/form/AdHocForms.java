package com.knoden.pim.events.form;

import com.knoden.pim.events.data.FormRequest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Turns a skill's ad hoc {@link FormRequest} into real form fields, and the user's answers back into
 * a conversation turn. Everything in the request comes from the model, so this is where it is made
 * safe: keys are cut to letters, digits and underscores (they go into the page unescaped, see
 * {@code FormViewRenderer}), a type outside the vocabulary becomes plain text, a select with fewer
 * than two choices becomes plain text, and no request can make a password or file field.
 */
public final class AdHocForms {

    /** The type names a model may use, with the spellings models were seen to use for them. */
    private static final Map<String, Function<FormRequest.Field, Builder>> TYPES = Map.ofEntries(
            Map.entry("text", f -> AdHocForms::text),
            Map.entry("multiline", f -> AdHocForms::multiline),
            Map.entry("textarea", f -> AdHocForms::multiline),
            Map.entry("number", f -> (key, label, required) -> new NumberFormField(key, label, required, false)),
            Map.entry("date", f -> (key, label, required) -> new DateFormField(key, label, required, false)),
            Map.entry("time", f -> (key, label, required) -> new TimeFormField(key, label, required, false)),
            Map.entry("datetime", f -> AdHocForms::dateTime),
            Map.entry("datetime-local", f -> AdHocForms::dateTime),
            Map.entry("email", f -> (key, label, required) -> new EmailFormField(key, label, required, false)),
            Map.entry("phone", f -> (key, label, required) -> new PhoneFormField(key, label, required, false)),
            Map.entry("select", f -> f.options().size() < 2 ? AdHocForms::text
                    : (key, label, required) -> new SelectFormField(key, label, required, false, f.options())));

    /** Builds one single-value field; an ad hoc form asks one thing per field. */
    @FunctionalInterface
    private interface Builder {
        FormField build(String key, String label, boolean required);
    }

    private static FormField text(String key, String label, boolean required) {
        return new TextFormField(key, label, required, false);
    }

    private static FormField multiline(String key, String label, boolean required) {
        return new MultilineTextFormField(key, label, required);
    }

    private static FormField dateTime(String key, String label, boolean required) {
        return new DateTimeFormField(key, label, required, false);
    }

    private AdHocForms() {
    }

    /** The request's fields, in order, each with a safe, unique key. */
    public static List<FormField> fields(FormRequest request) {
        List<FormField> fields = new ArrayList<>();
        List<String> keys = keys(request);
        for (int i = 0; i < request.fields().size(); i++) {
            FormRequest.Field field = request.fields().get(i);
            String type = field.type() == null ? "" : field.type().strip().toLowerCase(java.util.Locale.ROOT);
            Builder builder = TYPES.getOrDefault(type, f -> AdHocForms::text).apply(field);
            String label = field.label() == null || field.label().isBlank() ? field.name() : field.label().strip();
            fields.add(builder.build(keys.get(i), label, field.required()));
        }
        return fields;
    }

    /** What the user already said, keyed like {@link #fields}, for prefilling the form. */
    public static Map<String, String> values(FormRequest request) {
        Map<String, String> values = new LinkedHashMap<>();
        List<String> keys = keys(request);
        for (int i = 0; i < request.fields().size(); i++) {
            String value = request.fields().get(i).value();
            if (value != null && !value.isBlank()) {
                values.put(keys.get(i), value.strip());
            }
        }
        return values;
    }

    /** The answers as the user's next turn: one "label: value" line per field answered. */
    public static String answers(List<FormField> fields, Map<String, String> values) {
        StringBuilder turn = new StringBuilder();
        for (FormField field : fields) {
            String value = values.get(field.key());
            if (value == null || value.isBlank()) continue;
            if (!turn.isEmpty()) turn.append('\n');
            turn.append(field.label()).append(": ").append(value.strip());
        }
        return turn.toString();
    }

    private static List<String> keys(FormRequest request) {
        List<String> keys = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < request.fields().size(); i++) {
            String name = request.fields().get(i).name();
            String key = name == null ? "" : name.replaceAll("[^A-Za-z0-9_]", "");
            for (int n = i + 1; key.isEmpty() || !taken.add(key); n++) {
                key = "field" + n;
            }
            keys.add(key);
        }
        return keys;
    }
}
