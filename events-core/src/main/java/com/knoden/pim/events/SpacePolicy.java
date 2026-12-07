package com.knoden.pim.events;

/**
 * What an edition allows with spaces beyond membership itself. Storage asks it before applying a
 * change; an edition that supplies no bean gets {@link #DEFAULT}: anyone signed in may open a space,
 * and nobody may screen, so an edition without the idea never gets a screen by accident.
 * <p>
 * A law-firm edition, for example, lets only its firm administrators set screens.
 */
public interface SpacePolicy {

    SpacePolicy DEFAULT = new SpacePolicy() {
    };

    /** Whether {@code profileId} may open a new space. */
    default boolean mayOpen(String profileId) {
        return true;
    }

    /** Whether {@code profileId} may set, lift and see screens, on any space, whether or not they are on it. */
    default boolean mayScreen(String profileId) {
        return false;
    }
}
