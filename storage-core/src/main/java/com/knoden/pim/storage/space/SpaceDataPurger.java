package com.knoden.pim.storage.space;

import com.knoden.pim.profile.TenantScope;
import com.knoden.pim.storage.database.TenantRowPurger;
import com.knoden.pim.storage.file.FileStorage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Deletes everything kept in a space: its rows in every tenant-scoped table ({@link TenantRowPurger})
 * and its files ({@link FileStorage}). Only for a space sealed for deletion, by one of its managers
 * ({@link SpaceTenantScope#callAsToPurge} checks both).
 */
@Slf4j
@Component
class SpaceDataPurger {

    private final TenantRowPurger rows;
    private final TransactionTemplate transactions;
    private final SpaceTenantScope scope;
    private final FileStorage files;

    SpaceDataPurger(TenantRowPurger rows, PlatformTransactionManager transactionManager, SpaceTenantScope scope,
                    FileStorage files) {
        this.rows = rows;
        this.transactions = new TransactionTemplate(transactionManager);
        this.scope = scope;
        this.files = files;
    }

    int purge(UUID spaceId) {
        String tenantId = TenantScope.spaceTenantId(spaceId);
        Integer rowCount = scope.callAsToPurge(spaceId, () -> transactions.execute(status -> rows.removeAll(tenantId)));
        // After the rows, outside their transaction: files can't roll back, so they go once the
        // database is done. A failure here leaves the space sealed, and deleting again retries.
        int fileCount = scope.callAsToPurge(spaceId, files::deleteSpaceFiles);
        log.info("Purged {} rows and {} files kept in space {}", rowCount, fileCount, spaceId);
        return (rowCount == null ? 0 : rowCount) + fileCount;
    }
}
