package com.knoden.pim.events.wire;

import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Applied to {@code EventMessage} via a mix-in (see {@link EventMessageWireCodec}), so the events
 * module stays free of Jackson annotations: the concrete record type travels with the payload as
 * an "@type" property.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, include = JsonTypeInfo.As.PROPERTY, property = "@type")
interface EventMessageTypeInfoMixin {
}
