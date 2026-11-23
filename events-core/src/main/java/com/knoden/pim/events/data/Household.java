package com.knoden.pim.events.data;

import java.util.List;
import java.util.UUID;

/**
 * A household as its own members see it: its name, who's in it (longest standing first) and who has
 * been invited but hasn't answered yet. Only ever handed to a member - an invitee sees a
 * {@link HouseholdInvite} instead, which carries nothing beyond the name and who invited them.
 * <p>
 * {@code organizerProfileId} is who may remove members: the person who started the household while
 * they're in it, otherwise whoever has been in it longest - so the role is never left empty.
 */
public record Household(UUID id, String name, List<String> memberProfileIds, List<String> invitedProfileIds,
                        String organizerProfileId) {

    public Household {
        memberProfileIds = List.copyOf(memberProfileIds);
        invitedProfileIds = List.copyOf(invitedProfileIds);
    }

    public boolean isOrganizer(String profileId) {
        return profileId != null && profileId.equals(organizerProfileId);
    }

    public boolean isOnlyMember(String profileId) {
        return memberProfileIds.equals(List.of(profileId));
    }
}
