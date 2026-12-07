package com.knoden.pim.storage.space;

import com.knoden.pim.events.SpaceEntry;

import java.util.UUID;

/**
 * Storage's refusal to enter a space ({@link SpaceEntry.Refused}, which modules without storage
 * catch): not on it, screened from it, or it is being deleted (or it doesn't exist - the same
 * answer, so the refusal says nothing about which). The message is for logs, never for the person.
 */
public class SpaceEntryRefused extends SpaceEntry.Refused {

    private static final long serialVersionUID = 1L;

    public SpaceEntryRefused(String profileId, UUID spaceId) {
        super(profileId, spaceId);
    }
}
