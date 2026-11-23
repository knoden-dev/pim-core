package com.knoden.pim.storage.household;

import com.knoden.pim.events.HouseholdDirectory;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * The one way storage code enters a household's tenant: wraps
 * {@link TenantScope} with the checks that must happen BEFORE entry, both failing closed:
 * <ul>
 *   <li><b>No open transaction.</b> Hibernate fixes a session's tenant when the session opens;
 *   entering a scope mid-transaction would silently keep reading and writing the person's own data
 *   (and {@code validateExistingCurrentSessions} would then fail the next call).</li>
 *   <li><b>The current profile is a member.</b> A household id arriving on an event is only a
 *   claim - a forged or stale one (someone who has since left) is refused here, next to the data,
 *   rather than trusted from whichever module sent it.</li>
 * </ul>
 * Callers wrap the call INTO their {@code @Transactional} handler method, never code inside one:
 * {@code scope.callAs(householdId, () -> financeDatabaseHandler.saveTransaction(event))}.
 */
@Component
public class HouseholdTenantScope {

    private final HouseholdDirectory directory;
    private final CurrentProfile currentProfile;

    public HouseholdTenantScope(HouseholdDirectory directory, CurrentProfile currentProfile) {
        this.directory = directory;
        this.currentProfile = currentProfile;
    }

    public <T> T callAs(UUID householdId, Supplier<T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Enter a household scope before starting a transaction - "
                    + "Hibernate resolves the tenant when the session opens");
        }
        if (!directory.isMember(householdId, currentProfile.profileId())) {
            throw new IllegalStateException("Profile '" + currentProfile.profileId()
                    + "' is not a member of household " + householdId);
        }
        return TenantScope.callAs(householdId, work);
    }

    public void runAs(UUID householdId, Runnable work) {
        callAs(householdId, () -> {
            work.run();
            return null;
        });
    }
}
