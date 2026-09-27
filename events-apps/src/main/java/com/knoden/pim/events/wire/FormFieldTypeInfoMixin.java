package com.knoden.pim.events.wire;

import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Applied to {@code FormField} via {@code ObjectMapper.addMixIn} (see AppWireCodec), same
 * transport-layer-only seam as EventMessageTypeInfoMixin - FormField needs its own mixin because
 * Jackson's @JsonTypeInfo is scoped per polymorphic base type, and FormField is a separate sealed
 * hierarchy from EventMessage, not a subtype of it (it only ever appears nested inside one, e.g.
 * ModuleDescriptor.formFields()).
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, include = JsonTypeInfo.As.PROPERTY, property = "@type")
interface FormFieldTypeInfoMixin {
}
