package com.knoden.pim.household;

import com.knoden.pim.events.data.Household;
import com.knoden.pim.events.data.HouseholdInvite;
import com.knoden.pim.events.data.HouseholdRemovalNotice;
import com.knoden.pim.profile.Profile;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The Worker behind households: membership rules and what PIM says about a household, checked
 * against a directory snapshot before anything is sent to storage (which re-checks the same rules
 * inside its transaction). No event bus, no I/O - every input is a parameter.
 * <p>
 * Every {@code validate*} returns null when the request may go ahead, otherwise a short reason in
 * PIM's voice. {@code roster} is the people on this installation - the only ones who can be invited.
 */
public interface HouseholdService {

    int MAX_NAME_LENGTH = 60;

    String validateCreate(String name, Optional<Household> current);

    /** The roster entry {@code typed} names, by id or shown name, ignoring case. */
    Optional<Profile> findProfile(String typed, List<Profile> roster);

    String validateInvite(String inviter, Optional<Profile> invitee, String typed, Optional<Household> current);

    /** The invitation to {@code householdId} among {@code pending}, if it is still open. */
    Optional<HouseholdInvite> inviteTo(List<HouseholdInvite> pending, UUID householdId);

    String validateAccept(Optional<Household> current);

    String validateLeave(Optional<Household> current);

    /** Only the organizer removes people, never themselves. */
    String validateRemove(String actor, String removedProfileId, Optional<Household> current, List<Profile> roster);

    /** Whether leaving deletes the household - true when {@code actor} is its only member. */
    boolean leavingDeletes(String actor, Household household);

    /** The one line announcing pending invitations, or null when there are none. */
    String inviteNotice(List<HouseholdInvite> pending, List<Profile> roster);

    /** The one line telling someone they were taken out of a household, or null when there's
     * nothing to tell. */
    String removalNotice(List<HouseholdRemovalNotice> notices, List<Profile> roster);

    String displayName(String profileId, List<Profile> roster);
}
