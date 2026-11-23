package com.knoden.pim.events.data;

import java.util.UUID;

/** Someone took this person out of a household, and they haven't been told yet. The household's
 * name is kept as it was then - the household itself may be gone by the time they're told. */
public record HouseholdRemovalNotice(UUID householdId, String householdName, String removedByProfileId) {}
