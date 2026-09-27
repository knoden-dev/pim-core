package com.knoden.pim.events.messages;

import java.util.Map;

/**
 * workspaces -&gt; UI, pushed once at startup: each active pimi's author-declared identity colour
 * (see {@code PimiDescriptor#color()}), keyed by moduleId. Entries only exist for pimis that
 * actually set the optional {@code color=#rrggbb} in their {@code pimi.properties} - a pimi that
 * doesn't isn't an error, it just falls back to {@code ContextColors}' built-in default or the
 * active scheme's accent, same as before this message existed.
 * <p>
 * Needs its own message rather than riding on {@link com.knoden.pim.events.module.ModuleDescriptor}
 * because only {@code workspaces} module ever holds an unambiguous id-&gt;colour mapping (it reads
 * each {@code .pimi} jar's own {@code pimi.properties} individually, before they're all merged onto
 * one combined classpath) - the {@code ContextHandler} beans {@code ModuleDescriptor} is normally
 * built from have no reliable way to know which jar their own class came from.
 */
public record ModuleColorMessage(Map<String, String> colorsByModuleId) implements EventMessage {
}
