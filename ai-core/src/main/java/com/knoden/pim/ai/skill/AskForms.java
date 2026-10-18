package com.knoden.pim.ai.skill;

import com.knoden.pim.events.data.ConversationResponse;
import com.knoden.pim.events.data.FormRequest;

import java.util.List;
import java.util.Objects;

/**
 * Turns the form a skill asked for (its reply's {@code form}) into the bus's {@link FormRequest},
 * keeping only fields that have a name. Types are passed on as given: the app layer decides which it
 * can draw. A form left with no fields is no form.
 */
public final class AskForms {

    /** More than this is not a quick set of details; the rest is dropped. */
    static final int MAX_FIELDS = 12;

    private AskForms() {
    }

    /** The request, or null when the skill asked for no usable form. */
    public static FormRequest from(ConversationResponse.AskForm form) {
        if (form == null || form.fields() == null) {
            return null;
        }
        List<FormRequest.Field> fields = form.fields().stream()
                .filter(Objects::nonNull)
                .filter(f -> f.name() != null && !f.name().isBlank())
                .limit(MAX_FIELDS)
                .map(f -> new FormRequest.Field(f.name().strip(), f.label(), f.type(), f.required(), f.options(), f.value()))
                .toList();
        return fields.isEmpty() ? null : new FormRequest(form.title(), fields);
    }
}
