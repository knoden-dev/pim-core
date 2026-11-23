package com.knoden.pim.household;

import com.knoden.pim.events.data.HouseholdInvite;
import com.knoden.pim.profile.Profile;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Shared helpers for {@link HouseholdService}: finding people by what the user typed, and naming
 * them the way the user knows them. */
public abstract class BaseHouseholdService implements HouseholdService {

    @Override
    public Optional<Profile> findProfile(String typed, List<Profile> roster) {
        String wanted = typed == null ? "" : typed.trim();
        return roster.stream()
                .filter(p -> p.id().equalsIgnoreCase(wanted) || p.displayName().equalsIgnoreCase(wanted))
                .findFirst();
    }

    @Override
    public Optional<HouseholdInvite> inviteTo(List<HouseholdInvite> pending, UUID householdId) {
        return pending.stream().filter(invite -> invite.householdId().equals(householdId)).findFirst();
    }

    @Override
    public String displayName(String profileId, List<Profile> roster) {
        return roster.stream()
                .filter(p -> p.id().equals(profileId))
                .map(Profile::displayName)
                .findFirst()
                .orElse(profileId);
    }
}
