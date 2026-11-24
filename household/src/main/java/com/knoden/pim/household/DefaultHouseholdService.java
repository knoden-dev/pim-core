package com.knoden.pim.household;

import com.knoden.pim.events.data.Household;
import com.knoden.pim.events.data.HouseholdInvite;
import com.knoden.pim.events.data.HouseholdRemovalNotice;
import com.knoden.pim.profile.Profile;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Household membership rules, as in PIM: anyone can start one and is its first member; members
 * invite people on this installation; only accepting makes someone a member; one household per
 * person.
 */
@Service
public class DefaultHouseholdService extends BaseHouseholdService {

    @Override
    public String validateCreate(String name, Optional<Household> current) {
        if (current.isPresent()) {
            return "you're already in " + current.get().name() + " - leave it first";
        }
        if (name == null || name.isBlank()) {
            return "give it a name, like The Smiths";
        }
        if (name.strip().length() > MAX_NAME_LENGTH) {
            return "that name's too long - keep it under " + MAX_NAME_LENGTH + " characters";
        }
        return null;
    }

    @Override
    public String validateInvite(String inviter, Optional<Profile> invitee, String typed, Optional<Household> current) {
        if (current.isEmpty()) {
            return "you're not in a household or team yet - start one first";
        }
        if (typed == null || typed.isBlank()) {
            return "tell me who to invite";
        }
        if (invitee.isEmpty()) {
            return "I don't know anyone called " + typed.trim() + " here";
        }
        Household household = current.get();
        String id = invitee.get().id();
        if (id.equals(inviter)) {
            return "you're already in " + household.name();
        }
        if (household.memberProfileIds().contains(id)) {
            return invitee.get().displayName() + " is already in " + household.name();
        }
        if (household.invitedProfileIds().contains(id)) {
            return invitee.get().displayName() + " is already invited";
        }
        return null;
    }

    @Override
    public String validateAccept(Optional<Household> current) {
        return current.map(h -> "you're already in " + h.name() + " - leave it first").orElse(null);
    }

    @Override
    public String validateLeave(Optional<Household> current) {
        return current.isEmpty() ? "you're not in a household or team" : null;
    }

    @Override
    public String validateRemove(String actor, String removedProfileId, Optional<Household> current, List<Profile> roster) {
        if (current.isEmpty()) {
            return "you're not in a household or team";
        }
        Household household = current.get();
        if (!household.isOrganizer(actor)) {
            return "only " + displayName(household.organizerProfileId(), roster) + " can take people out of "
                    + household.name();
        }
        if (removedProfileId == null || !household.memberProfileIds().contains(removedProfileId)) {
            return "they aren't in " + household.name();
        }
        if (removedProfileId.equals(actor)) {
            return "that's you - leave it instead";
        }
        return null;
    }

    @Override
    public boolean leavingDeletes(String actor, Household household) {
        return household.isOnlyMember(actor);
    }

    @Override
    public String removalNotice(List<HouseholdRemovalNotice> notices, List<Profile> roster) {
        if (notices.isEmpty()) {
            return null;
        }
        if (notices.size() > 1) {
            return "Just so you know - you were taken out of " + notices.stream()
                    .map(HouseholdRemovalNotice::householdName).distinct().collect(Collectors.joining(" and ")) + ".";
        }
        HouseholdRemovalNotice notice = notices.getFirst();
        return "Just so you know - " + displayName(notice.removedByProfileId(), roster) + " took you out of "
                + notice.householdName() + ".";
    }

    @Override
    public String inviteNotice(List<HouseholdInvite> pending, List<Profile> roster) {
        if (pending.isEmpty()) {
            return null;
        }
        if (pending.size() > 1) {
            return "You have " + pending.size() + " invitations - see Household or team to answer them.";
        }
        HouseholdInvite invite = pending.getFirst();
        return displayName(invite.invitedByProfileId(), roster) + " invited you to join " + invite.householdName()
                + " - see Household or team to answer.";
    }
}
