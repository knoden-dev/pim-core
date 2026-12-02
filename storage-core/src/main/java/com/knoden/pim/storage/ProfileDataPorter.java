package com.knoden.pim.storage;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.ProfileContext;
import com.knoden.pim.profile.TenantScope;
import com.knoden.pim.storage.config.StorageOwner;
import com.knoden.pim.storage.file.FileStorage;
import com.knoden.pim.storage.portable.ImportRefused;
import com.knoden.pim.storage.portable.TenantRowExporter;
import com.knoden.pim.storage.portable.TenantRowImporter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Storage's part of moving a person's data ({@link com.knoden.pim.events.messages.ProfileMessage.Export}
 * and {@code Import}): every row they own ({@link TenantRowExporter}, {@link TenantRowImporter}) in
 * {@code rows/}, and their files in {@code files/}. Runs as that person, bound the way scheduled
 * work is ({@link ProfileContext#runAs}), so it reaches exactly what they could reach themselves.
 * A household's shared data stays with the household.
 * <p>
 * Import goes only into an account with no rows and no files. The rows go in one transaction; the
 * files after it, since files can't roll back. If the files fail, the rows are in and the failure is
 * reported, so the edition can erase and try again.
 */
@Slf4j
@Component
public class ProfileDataPorter {

    public static final String ROWS = "rows";
    public static final String FILES = "files";

    private final TenantRowExporter exporter;
    private final TenantRowImporter importer;
    private final TransactionTemplate transactions;
    private final FileStorage files;
    private final CurrentProfile currentProfile;
    private final long maxFileBytes;

    public ProfileDataPorter(TenantRowExporter exporter, TenantRowImporter importer,
                             PlatformTransactionManager transactionManager, FileStorage files,
                             CurrentProfile currentProfile,
                             @Value("${pim.storage.import.max-file-bytes:1073741824}") long maxFileBytes) {
        this.exporter = exporter;
        this.importer = importer;
        this.transactions = new TransactionTemplate(transactionManager);
        this.files = files;
        this.currentProfile = currentProfile;
        this.maxFileBytes = maxFileBytes;
    }

    /** What an import took in, and what it left out (in words for the person). */
    public record Imported(int rows, int files, List<String> leftOut) {}

    /** Writes the person's rows and files into {@code folder}, which must be empty or not exist. */
    public void exportTo(String profileId, Path folder) {
        asThePerson(profileId, () -> {
            Optional<Path> ownerFolder = files.profileFolder();
            TransactionTemplate readOnly = new TransactionTemplate(transactions.getTransactionManager());
            readOnly.setReadOnly(true);
            Integer rows = readOnly.execute(status -> exporter.exportAll(profileId, folder.resolve(ROWS), ownerFolder));
            int fileCount = files.exportProfileFiles(folder.resolve(FILES));
            log.info("Exported profile {}: {} rows and {} files", profileId, rows, fileCount);
        });
    }

    /**
     * Reads {@code folder} into the person's own data, which must be empty.
     *
     * @throws ImportRefused or {@link com.knoden.pim.storage.file.FileRefused} with words for the person
     */
    public Imported importFrom(String profileId, Path folder) {
        Imported[] result = new Imported[1];
        asThePerson(profileId, () -> {
            Optional<Path> ownerFolder = files.profileFolder();
            if (files.hasProfileFiles()) {
                throw new ImportRefused("This account already has files. Data can only be moved into an empty account.");
            }
            TenantRowImporter.Result rows = transactions.execute(status ->
                    importer.importAll(profileId, folder.resolve(ROWS), ownerFolder));
            int fileCount = files.importProfileFiles(folder.resolve(FILES), maxFileBytes);
            log.info("Imported profile {}: {} rows and {} files", profileId, rows.rows(), fileCount);
            result[0] = new Imported(rows.rows(), fileCount, rows.leftOut());
        });
        return result[0];
    }

    private void asThePerson(String profileId, Runnable work) {
        if (profileId == null || profileId.isBlank() || TenantScope.isReservedTenantId(profileId)) {
            throw new IllegalArgumentException("Not a person's profile id");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive() || TenantScope.active().isPresent()) {
            throw new IllegalStateException("Move a profile's data outside any transaction or household scope");
        }
        ProfileContext.runAs(profileId, () -> {
            String owner = StorageOwner.current(currentProfile).orElseThrow();
            if (!owner.equals(profileId)) {
                throw new IllegalStateException("Bound to another owner than the profile being moved");
            }
            work.run();
        });
    }
}
