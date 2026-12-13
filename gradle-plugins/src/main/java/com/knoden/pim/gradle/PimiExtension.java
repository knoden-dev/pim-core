package com.knoden.pim.gradle;

import org.gradle.api.provider.Property;

/** How {@link PimiPlugin} packages this pimi. */
public interface PimiExtension {

    /** The pimi's id: its package is {@code com.knoden.pim.pimi.<id>}; defaults to the project name without {@code pimi-}. */
    Property<String> getId();

    /**
     * The pim-core release the pimi is built on, stamped as {@code core-min}; defaults to the
     * {@code pimCoreVersion} project property, which every pimi build has.
     */
    Property<String> getCoreMin();

    /**
     * The PIM apps release the pimi is built on, stamped as {@code apps-min}; defaults to the
     * {@code pimAppsVersion} project property. Absent for a pimi that builds on no PIM apps (it then
     * loads in editions without them) and for a development (SNAPSHOT) build.
     */
    Property<String> getAppsMin();

    /** Whether to publish the package as {@code <group>:<project name>:<version>@pimi}; true by default. */
    Property<Boolean> getPublish();
}
