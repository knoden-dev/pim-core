package com.knoden.pim.storage.household;

import com.knoden.pim.profile.TenantScope;
import com.knoden.pim.storage.database.TenantRowPurger;
import com.knoden.pim.storage.file.FileStorage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Deletes everything a household shared: its rows in every tenant-scoped table
 * ({@link TenantRowPurger}) and its files ({@link FileStorage}).
 */
@Slf4j
@Component
class HouseholdDataPurger {

    private final TenantRowPurger rows;
    private final TransactionTemplate transactions;
    private final HouseholdTenantScope householdScope;
    private final FileStorage files;

    HouseholdDataPurger(TenantRowPurger rows, PlatformTransactionManager transactionManager,
                        HouseholdTenantScope householdScope, FileStorage files) {
        this.rows = rows;
        this.transactions = new TransactionTemplate(transactionManager);
        this.householdScope = householdScope;
        this.files = files;
    }

    /** Must be called by a member (the scope checks), before the membership rows go. */
    int purge(UUID householdId) {
        String tenantId = TenantScope.householdTenantId(householdId);
        Integer rowCount = householdScope.callAs(householdId,
                () -> transactions.execute(status -> rows.removeAll(tenantId)));
        // After the rows, outside their transaction: files can't roll back, so they go once the
        // database is done. A failure here leaves the household sealed, and leaving again retries.
        int fileCount = householdScope.callAs(householdId, files::deleteHouseholdFiles);
        int removed = (rowCount == null ? 0 : rowCount) + fileCount;
        log.info("Purged {} rows and {} files shared in household {}", rowCount, fileCount, householdId);
        return removed;
    }
}
