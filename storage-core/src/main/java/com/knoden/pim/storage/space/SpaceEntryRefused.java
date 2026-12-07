package com.knoden.pim.storage.space;

import java.util.UUID;

/**
 * Someone tried to act in a space they may not enter: not on it, screened from it, or it is being
 * deleted (or it doesn't exist - the same answer, so the refusal says nothing about which). The
 * message is for logs, never for the person.
 */
public class SpaceEntryRefused extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final UUID spaceId;
    private final String profileId;

    public SpaceEntryRefused(String profileId, UUID spaceId) {
        super("Profile '" + profileId + "' may not enter space " + spaceId);
        this.profileId = profileId;
        this.spaceId = spaceId;
    }

    public UUID spaceId() {
        return spaceId;
    }

    public String profileId() {
        return profileId;
    }
}
