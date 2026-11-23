package com.knoden.pim.storage.household;

import com.knoden.pim.events.HouseholdDirectory;
import com.knoden.pim.events.data.Household;
import com.knoden.pim.events.data.HouseholdInvite;
import com.knoden.pim.events.data.HouseholdRemovalNotice;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage's {@link HouseholdDirectory}: the only read path over the household tables. They aren't
 * tenant-scoped, so Hibernate filters nothing here - every query is keyed by the profile it was
 * asked about, and a household's member list is only built for one of its own members.
 */
@Component
@Transactional(readOnly = true)
public class DefaultHouseholdDirectory implements HouseholdDirectory {

    private final HouseholdRepository households;
    private final HouseholdMemberRepository members;
    private final HouseholdInviteRepository invites;
    private final HouseholdRemovalNoticeRepository removalNotices;

    public DefaultHouseholdDirectory(HouseholdRepository households, HouseholdMemberRepository members,
                                     HouseholdInviteRepository invites, HouseholdRemovalNoticeRepository removalNotices) {
        this.households = households;
        this.members = members;
        this.invites = invites;
        this.removalNotices = removalNotices;
    }

    @Override
    public List<HouseholdRemovalNotice> removalNoticesFor(String profileId) {
        return removalNotices.findByRemovedProfileIdOrderByCreatedAtAsc(profileId).stream()
                .map(n -> new HouseholdRemovalNotice(n.getHouseholdId(), n.getHouseholdName(), n.getRemovedByProfileId()))
                .toList();
    }

    @Override
    public Optional<Household> householdOf(String profileId) {
        return members.findByProfileId(profileId).stream()
                .findFirst()
                .flatMap(membership -> households.findById(membership.getHouseholdId()))
                .map(this::toHousehold);
    }

    @Override
    public List<HouseholdInvite> pendingInvitesFor(String profileId) {
        return invites.findByInvitedProfileIdOrderByCreatedAtAsc(profileId).stream()
                .flatMap(invite -> households.findById(invite.getHouseholdId()).stream()
                        .map(household -> new HouseholdInvite(household.getId(), household.getName(),
                                invite.getInvitedByProfileId())))
                .toList();
    }

    @Override
    public boolean isMember(UUID householdId, String profileId) {
        return members.existsByHouseholdIdAndProfileId(householdId, profileId);
    }

    private Household toHousehold(HouseholdRecord household) {
        List<String> memberIds = members.findByHouseholdIdOrderByJoinedAtAsc(household.getId()).stream()
                .map(HouseholdMemberRecord::getProfileId).toList();
        List<String> invited = invites.findByHouseholdIdOrderByCreatedAtAsc(household.getId()).stream()
                .map(HouseholdInviteRecord::getInvitedProfileId).toList();
        return new Household(household.getId(), household.getName(), memberIds, invited,
                organizer(household, memberIds));
    }

    /** The starter while they're in it, otherwise the longest-standing member. */
    static String organizer(HouseholdRecord household, List<String> memberIdsLongestFirst) {
        return household.getCreatedBy() != null && memberIdsLongestFirst.contains(household.getCreatedBy())
                ? household.getCreatedBy()
                : memberIdsLongestFirst.isEmpty() ? null : memberIdsLongestFirst.getFirst();
    }
}
