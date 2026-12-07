package com.knoden.pim.storage;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.ProfileContext;
import com.knoden.pim.profile.TenantScope;
import com.knoden.pim.storage.config.StorageOwner;
import com.knoden.pim.storage.database.TenantRowPurger;
import com.knoden.pim.storage.file.FileStorage;
import com.knoden.pim.storage.household.HouseholdDeparture;
import com.knoden.pim.storage.space.SpaceDatabaseHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Storage's part of erasing a person whose account is being deleted
 * ({@link com.knoden.pim.events.messages.ProfileMessage.Erase}): out of their household for good
 * ({@link HouseholdDeparture}) and off every space ({@link SpaceDatabaseHandler#forget}), then every row they own in every tenant-scoped table
 * ({@link TenantRowPurger}), then their files. All of it runs as that person, bound the way scheduled
 * work is ({@link ProfileContext#runAs}), so it reaches exactly what they could reach themselves and
 * nobody else's. Safe to repeat: a step that fails leaves the rest for the next try.
 */
@Slf4j
@Component
public class ProfileDataEraser {

    private final HouseholdDeparture households;
    private final SpaceDatabaseHandler spaces;
    private final TenantRowPurger rows;
    private final TransactionTemplate transactions;
    private final FileStorage files;
    private final CurrentProfile currentProfile;

    public ProfileDataEraser(HouseholdDeparture households, SpaceDatabaseHandler spaces, TenantRowPurger rows,
                             PlatformTransactionManager transactionManager, FileStorage files,
                             CurrentProfile currentProfile) {
        this.households = households;
        this.spaces = spaces;
        this.rows = rows;
        this.transactions = new TransactionTemplate(transactionManager);
        this.files = files;
        this.currentProfile = currentProfile;
    }

    public void erase(String profileId) {
        if (profileId == null || profileId.isBlank() || TenantScope.isReservedTenantId(profileId)) {
            throw new IllegalArgumentException("Not a person's profile id");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive() || TenantScope.active().isPresent()) {
            throw new IllegalStateException("Erase a profile outside any transaction or household scope");
        }
        ProfileContext.runAs(profileId, () -> {
            String owner = StorageOwner.current(currentProfile).orElseThrow();
            if (!owner.equals(profileId)) {
                throw new IllegalStateException("Bound to another owner than the profile being erased");
            }
            households.leaveForGood();
            // Off every space before anything else: an account given this id later must not
            // inherit a matter. Its own transaction; safe to repeat.
            spaces.forget(profileId);
            // Files after the rows, outside their transaction: files can't roll back.
            Integer rowCount = transactions.execute(status -> rows.removeAll(profileId));
            int fileCount = files.deleteProfileFiles();
            log.info("Erased profile {}: {} rows and {} files", profileId, rowCount, fileCount);
        });
    }
}
