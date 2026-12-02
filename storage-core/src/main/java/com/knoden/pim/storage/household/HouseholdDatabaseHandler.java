package com.knoden.pim.storage.household;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Applies membership changes, each in one transaction, re-checking the rules the household module
 * already checked against a directory snapshot - that snapshot can be stale by the time the command
 * arrives (another member left, an invite was answered). Every method returns null when applied,
 * otherwise a short reason in PIM's voice. {@code actor} is always the current profile, never a
 * payload value - see {@code HouseholdMessage}.
 * <p>
 * Deleting a household (its last member leaving) is three steps, because its shared data must be
 * purged from inside the household's tenant scope, which can't be entered mid-transaction:
 * {@link #sealForDeletion} (drops pending invites, so nobody can join a household that's going away),
 * then {@link HouseholdDataPurger}, then {@link #deleteSealed}. A crash between them leaves a sealed
 * household with its one member - still consistent, and leaving again finishes the job.
 */
@Component
@Transactional
public class HouseholdDatabaseHandler {

    private static final String NOT_A_MEMBER = "you're not in that household or team";

    private final HouseholdRepository households;
    private final HouseholdMemberRepository members;
    private final HouseholdInviteRepository invites;
    private final HouseholdRemovalNoticeRepository removalNotices;

    public HouseholdDatabaseHandler(HouseholdRepository households, HouseholdMemberRepository members,
                                    HouseholdInviteRepository invites, HouseholdRemovalNoticeRepository removalNotices) {
        this.households = households;
        this.members = members;
        this.invites = invites;
        this.removalNotices = removalNotices;
    }

    public String create(String actor, String name) {
        if (!members.findByProfileId(actor).isEmpty()) {
            return "you're already in a household or team";
        }
        UUID id = UUID.randomUUID();
        households.save(new HouseholdRecord(id, name, actor));
        members.save(new HouseholdMemberRecord(id, actor));
        return null;
    }

    public String invite(String actor, UUID householdId, String invitee) {
        if (!members.existsByHouseholdIdAndProfileId(householdId, actor)) {
            return NOT_A_MEMBER;
        }
        if (members.existsByHouseholdIdAndProfileId(householdId, invitee)) {
            return "they're already in it";
        }
        if (invites.findByHouseholdIdAndInvitedProfileId(householdId, invitee).isPresent()) {
            return "they're already invited";
        }
        invites.save(new HouseholdInviteRecord(householdId, invitee, actor));
        return null;
    }

    public String accept(String actor, UUID householdId) {
        var invite = invites.findByHouseholdIdAndInvitedProfileId(householdId, actor);
        if (invite.isEmpty()) {
            return "that invitation isn't open any more";
        }
        if (!members.findByProfileId(actor).isEmpty()) {
            return "you're already in a household or team - leave it first";
        }
        invites.delete(invite.get());
        members.save(new HouseholdMemberRecord(householdId, actor));
        // Back in - an old "you were taken out" would now only confuse.
        removalNotices.deleteByRemovedProfileIdAndHouseholdId(actor, householdId);
        return null;
    }

    public String decline(String actor, UUID householdId) {
        var invite = invites.findByHouseholdIdAndInvitedProfileId(householdId, actor);
        if (invite.isEmpty()) {
            return "that invitation isn't open any more";
        }
        invites.delete(invite.get());
        return null;
    }

    private boolean isSoleMember(String actor, UUID householdId) {
        var all = members.findByHouseholdIdOrderByJoinedAtAsc(householdId);
        return all.size() == 1 && all.getFirst().getProfileId().equals(actor);
    }

    /** Leaving while others stay - what anyone shared stays in the household. */
    public String leave(String actor, UUID householdId) {
        if (!members.existsByHouseholdIdAndProfileId(householdId, actor)) {
            return NOT_A_MEMBER;
        }
        if (isSoleMember(actor, householdId)) {
            return "you're the last one in it now - leaving would delete it";
        }
        members.deleteByHouseholdIdAndProfileId(householdId, actor);
        return null;
    }

    /** Only the organizer may remove someone, and never themselves (that's leaving). What the
     * removed person shared stays, same as when someone leaves. */
    public String remove(String actor, UUID householdId, String removed) {
        HouseholdRecord household = households.findById(householdId).orElse(null);
        if (household == null || !members.existsByHouseholdIdAndProfileId(householdId, actor)) {
            return NOT_A_MEMBER;
        }
        List<String> memberIds = members.findByHouseholdIdOrderByJoinedAtAsc(householdId).stream()
                .map(HouseholdMemberRecord::getProfileId).toList();
        if (!actor.equals(DefaultHouseholdDirectory.organizer(household, memberIds))) {
            return "only its organizer can take people out";
        }
        if (actor.equals(removed)) {
            return "that's you - leave it instead";
        }
        if (!memberIds.contains(removed)) {
            return "they're not in it any more";
        }
        members.deleteByHouseholdIdAndProfileId(householdId, removed);
        removalNotices.save(new HouseholdRemovalNoticeRecord(householdId, household.getName(), removed, actor));
        return null;
    }

    /** {@code actor} has been told about their pending removals. */
    public String acknowledgeRemovals(String actor) {
        removalNotices.deleteByRemovedProfileId(actor);
        return null;
    }

    /** Drops what is still waiting for {@code profileId}, whose account is being deleted: invitations
     * to them and notices that they were taken out. Invitations they sent stay with their household. */
    public String forget(String profileId) {
        invites.deleteByInvitedProfileId(profileId);
        removalNotices.deleteByRemovedProfileId(profileId);
        return null;
    }

    public String sealForDeletion(String actor, UUID householdId) {
        if (!isSoleMember(actor, householdId)) {
            return members.existsByHouseholdIdAndProfileId(householdId, actor)
                    ? "someone else joined, so I didn't delete it"
                    : NOT_A_MEMBER;
        }
        invites.deleteByHouseholdId(householdId);
        return null;
    }

    public String deleteSealed(String actor, UUID householdId) {
        if (!isSoleMember(actor, householdId)) {
            return NOT_A_MEMBER;
        }
        invites.deleteByHouseholdId(householdId);
        members.deleteByHouseholdId(householdId);
        households.deleteById(householdId);
        return null;
    }
}
