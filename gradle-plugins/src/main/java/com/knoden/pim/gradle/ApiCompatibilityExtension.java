package com.knoden.pim.gradle;

import org.gradle.api.provider.Property;

/** What {@link ApiCompatibilityPlugin} compares this module with. */
public interface ApiCompatibilityExtension {

    /**
     * The last release; defaults to the {@code apiBaselineVersion} project property. {@code none} for
     * a module that release doesn't have yet: a module new since then, until the next release names it.
     */
    Property<String> getBaselineVersion();

    /** The module's published name in this project's group; defaults to {@code pim-<project name>}. */
    Property<String> getBaselineModule();
}
