package com.knoden.pim.events;

import com.knoden.pim.events.data.Household;
import com.knoden.pim.events.data.HouseholdInvite;
import com.knoden.pim.events.data.HouseholdRemovalNotice;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Capability interface answering "is this profile in a household, which one" without the asking
 * module depending on storage, which implements it. Read only - every change to membership goes
 * over the bus as a {@code HouseholdMessage.HouseholdCommand}, so storage applies it (and re-checks
 * it) inside one transaction.
 * <p>
 * Membership spans profiles, so its tables are deliberately not tenant-scoped; every method takes
 * the profile explicitly and only ever returns what that profile may see.
 */
public interface HouseholdDirectory {

    /** The household {@code profileId} belongs to: one per profile. */
    Optional<Household> householdOf(String profileId);

    /** Invitations {@code profileId} hasn't accepted or declined yet, oldest first. */
    List<HouseholdInvite> pendingInvitesFor(String profileId);

    boolean isMember(UUID householdId, String profileId);

    /** Removals {@code profileId} hasn't been told about yet, oldest first. */
    List<HouseholdRemovalNotice> removalNoticesFor(String profileId);
}
