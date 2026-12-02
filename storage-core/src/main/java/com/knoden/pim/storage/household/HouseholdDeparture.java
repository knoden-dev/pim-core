package com.knoden.pim.storage.household;

import com.knoden.pim.events.HouseholdDirectory;
import com.knoden.pim.events.data.Household;
import com.knoden.pim.profile.CurrentProfile;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Takes the current profile out of households for good, when their account is being deleted: out of
 * the household they're in - which is deleted with everything it shared if they were the last one
 * in it - and every invitation and removal notice waiting for them dropped. What they shared in a
 * household others stay in stays there, as when anyone leaves.
 * <p>
 * Call it with the profile bound and no transaction open (deleting a household enters its tenant
 * scope). Safe to repeat: someone in no household has nothing to leave.
 */
@Component
public class HouseholdDeparture {

    /** Someone may join or leave while this runs; past this many tries, it gives up and says so. */
    private static final int ATTEMPTS = 3;

    private final HouseholdDirectory directory;
    private final HouseholdDatabaseHandler handler;
    private final HouseholdDataPurger purger;
    private final CurrentProfile currentProfile;

    HouseholdDeparture(HouseholdDirectory directory, HouseholdDatabaseHandler handler, HouseholdDataPurger purger,
                       CurrentProfile currentProfile) {
        this.directory = directory;
        this.handler = handler;
        this.purger = purger;
        this.currentProfile = currentProfile;
    }

    public void leaveForGood() {
        String profileId = currentProfile.profileId();
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            Optional<UUID> household = directory.householdOf(profileId).map(Household::id);
            if (household.isEmpty()) {
                handler.forget(profileId);
                return;
            }
            // Leaving is refused only to the last one in it; then the household goes with them.
            if (handler.leave(profileId, household.get()) != null
                    && handler.sealForDeletion(profileId, household.get()) == null) {
                purger.purge(household.get());
                handler.deleteSealed(profileId, household.get());
            }
        }
        throw new IllegalStateException("Couldn't take " + profileId + " out of their household");
    }
}
