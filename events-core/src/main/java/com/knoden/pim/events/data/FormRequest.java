package com.knoden.pim.events.data;

import java.util.List;

/**
 * A skill asking the user for several details at once: an ad hoc form, generated for this turn and
 * thrown away once answered. Plain data, never HTML: the field {@code type}s are names from the
 * app layer's form vocabulary ("text", "date", "select", ...), which that layer turns into real,
 * checked form fields and renders. Values are what the user already said, for prefilling.
 * <p>
 * Everything here comes from the model, so nothing in it is trusted: a consumer drops what it can't
 * use (an unknown type becomes plain text, a field with no name is left out).
 */
public record FormRequest(String title, List<Field> fields) {

    public FormRequest {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }

    /** One detail asked for; {@code options} only matter for a "select", {@code value} may be null. */
    public record Field(String name, String label, String type, boolean required, List<String> options, String value) {

        public Field {
            options = options == null ? List.of() : options.stream().filter(o -> o != null && !o.isBlank()).toList();
        }
    }
}
