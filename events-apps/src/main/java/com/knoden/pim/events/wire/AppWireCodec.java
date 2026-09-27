package com.knoden.pim.events.wire;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.knoden.pim.events.form.FormField;
import tools.jackson.databind.cfg.ConstructorDetector;
import tools.jackson.databind.json.JsonMapper;

/**
 * The wire codec for editions with apps: {@link EventMessageWireCodec} plus the form fields that
 * travel inside module descriptors and form views. Ported from upstream PIM's client-api codec,
 * layered on the kernel's codec instead of copying it, so the type allow-list has one definition.
 */
public final class AppWireCodec {

    private AppWireCodec() {
    }

    public static JsonMapper build() {
        return build(JsonMapper.builder().build());
    }

    public static JsonMapper build(JsonMapper base) {
        return EventMessageWireCodec.builder(base, "com.knoden.pim.events.form.")
                .addMixIn(FormField.class, FormFieldTypeInfoMixin.class)
                // Form fields are classes with final fields and property-named constructors, not
                // records.
                .constructorDetector(ConstructorDetector.USE_PROPERTIES_BASED)
                .changeDefaultVisibility(visibility -> visibility.withFieldVisibility(JsonAutoDetect.Visibility.ANY))
                .build();
    }
}
