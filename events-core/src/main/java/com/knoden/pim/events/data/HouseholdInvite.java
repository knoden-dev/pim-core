package com.knoden.pim.events.data;

import java.util.UUID;

/** An unanswered invitation, as the invitee sees it - deliberately nothing beyond the household's
 * name and who invited them. */
public record HouseholdInvite(UUID householdId, String householdName, String invitedByProfileId) {}
