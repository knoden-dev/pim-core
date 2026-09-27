package com.knoden.pim.events.wire;

import com.knoden.pim.events.messages.EventMessage;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.jsontype.PolymorphicTypeValidator;

/**
 * Builds the JsonMapper used for EventMessage records on the STOMP wire - on the server, from the
 * application's own JsonMapper so date/time formatting matches everywhere else; in the desktop
 * client, from a plain one. Adds the "@type" mix-in and a
 * PolymorphicTypeValidator that only admits types from the events module's own message and data
 * packages, rejecting arbitrary attacker-supplied class names. Which of those a client may actually
 * send is narrower still: see StompCommandBridge (ClientRequest only).
 * <p>
 * Ported from upstream PIM's client-api module, minus the form-field support the headless edition
 * doesn't have. The desktop client reads replies as {@code UiMessage}, which narrows it the same way
 * in the other direction: a server can only make it construct a UI message.
 */
public final class EventMessageWireCodec {

    private EventMessageWireCodec() {
    }

    /** For a client with no application JsonMapper of its own. */
    public static JsonMapper build() {
        return build(JsonMapper.builder().build());
    }

    public static JsonMapper build(JsonMapper base) {
        PolymorphicTypeValidator typeValidator = BasicPolymorphicTypeValidator.builder()
                .allowIfBaseType(EventMessage.class)
                .allowIfSubType("com.knoden.pim.events.messages.")
                .allowIfSubType("com.knoden.pim.events.data.")
                .build();
        return base.rebuild()
                .addMixIn(EventMessage.class, EventMessageTypeInfoMixin.class)
                .polymorphicTypeValidator(typeValidator)
                .build();
    }
}
