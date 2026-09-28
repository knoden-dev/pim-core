package com.knoden.pim.workspaces;

import java.nio.file.Path;

/**
 * Identity and resolved contents of one installed {@code .pimi} package, read by
 * {@link PimiPackageReader}. Held only in-memory as the hand-off from
 * {@link WorkspaceClasspathEnvironmentPostProcessor} (which runs before any
 * {@code ApplicationContext} exists) to {@link WorkspaceStartupNarrator} (which runs after) -
 * never actually serialized, so no {@code Serializable} claim is needed.
 *
 * @param id                pimi identity, from {@code pimi.properties}
 * @param name              display name, from {@code pimi.properties}, used in narration
 * @param version           from {@code pimi.properties}
 * @param type              genre/category, from {@code pimi.properties} - reuses the per-genre
 *                          foundation-module taxonomy upstream PIM's {@code CLAUDE.md} documents
 *                          (journal/comm/records/business-style groupings) rather than a second,
 *                          parallel category system. Blank ("") if the package predates this field
 *                          or the author didn't set one - callers should treat that as
 *                          "uncategorized", not an error (see upstream PIM's CONFIGURATION_TOOL_VISION.md,
 *                          2026-08-24 revision, which this backs).
 * @param subtype           a narrower category within {@code type}, from {@code pimi.properties}
 *                          (e.g. "Productivity" or "Personal Reflection" within the "Journal"
 *                          type) - purely a grouping aid on the workspace builder's pimi-within-type
 *                          screen (subheadings, not a separate wizard screen - see
 *                          {@code JavaFxWorkspaceBuilderPresenter}), not a hierarchy enforced
 *                          anywhere else. Blank if absent; a type with only one distinct subtype
 *                          among its pimis renders flat, no redundant single subheading.
 * @param description       one-line author-written summary shown on the workspace builder's
 *                          pimi-within-type and confirmation screens. Blank if absent.
 * @param color             optional author-declared identity colour ({@code #rrggbb}), from
 *                          {@code pimi.properties}' optional {@code color} field - the long-term
 *                          replacement for {@code ContextColors}' hand-maintained default map (see
 *                          that class's own Javadoc). Blank if absent; callers fall back to a
 *                          built-in default or the active theme's accent, same as before this
 *                          field existed.
 * @param pimiPath          the verified private copy of the {@code .pimi} that was put on the class
 *                          path (see {@link TrustedPimiStager}) - a plain jar: compiled schemas,
 *                          command routes, skills and any hand-written support code
 * @param renderRulesJson   contents of {@code render-rules.json}, if the package included one - not
 *                          consumed by anything yet, carried through for a future UI renderer
 * @param renderRulesCss    contents of {@code render-rules.css}, if the package included one
 */
public record PimiDescriptor(
        String id,
        String name,
        String version,
        String type,
        String subtype,
        String description,
        String color,
        Path pimiPath,
        String renderRulesJson,
        String renderRulesCss) {
}
