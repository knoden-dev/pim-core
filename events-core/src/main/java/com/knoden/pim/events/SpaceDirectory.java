package com.knoden.pim.events;

import com.knoden.pim.events.data.Space;
import com.knoden.pim.events.data.SpaceScreen;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Capability interface answering "which spaces is this profile on, and may they enter this one"
 * without the asking module depending on storage, which implements it. Read only: every change goes
 * over the bus as a {@code SpaceMessage.SpaceCommand}, which storage applies and re-checks in one
 * transaction.
 * <p>
 * Membership spans profiles, so its tables are not tenant-scoped; every method takes the profile
 * explicitly and returns only what that profile may see. Nothing here is cached: a removal or a
 * screen counts from the next question.
 */
public interface SpaceDirectory {

    /** The spaces {@code profileId} is on, by name; closed ones included, ones being deleted not. */
    List<Space> spacesOf(String profileId);

    /** The space, if {@code profileId} is on it; empty for a space they aren't on or that doesn't exist alike. */
    Optional<Space> space(UUID spaceId, String profileId);

    /** Whether {@code profileId} may act in the space now: on it, not screened from it, and it isn't being deleted. */
    boolean mayEnter(UUID spaceId, String profileId);

    /** The space's screens, only for someone the edition's {@link SpacePolicy} lets set them; otherwise empty. */
    List<SpaceScreen> screensOf(UUID spaceId, String profileId);

    /**
     * Whether no space {@code spaceId} exists (deleted, or never was): for cleaning up what a deleted
     * space left outside storage. Says nothing about who is on one that exists.
     */
    boolean isGone(UUID spaceId);
}
