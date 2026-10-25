package com.knoden.pim.storage.database;

import com.knoden.pim.storage.database.entity.StorageData;
import com.knoden.pim.storage.database.repository.StorageRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;
import org.springframework.validation.annotation.Validated;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Pure business logic for SQLite/H2 Database Storage interactions.
 * It takes direct commands from the central StorageEventService and executes them.
 */
@Slf4j
@Service
@Transactional
@Validated
public class DefaultDatabaseStorageService extends BaseDatabaseStorageService {

    public DefaultDatabaseStorageService(final StorageRepository repository) {
        super(repository);
    }

    @Override
    @Transactional
    public int store(@NonNull final String key, @NonNull final byte[] data) {
        Assert.hasText(key, "Key must not be empty");
        Assert.notNull(data, "Data must not be null");
        try {
            // Load-then-save (same shape as BaseDatabaseStorageService#update) rather than always
            // building a fresh, version-less StorageData - a real bug found by code review,
            // 2026-09-04: @Version means Spring Data treats an entity with a null version field as
            // always "new" regardless of whether its @Id already exists, so repository.save()
            // called persist() instead of merge() every time, throwing a primary-key constraint
            // violation on any re-store of an already-existing key instead of overwriting it.
            StorageData storageData = repository.findByKey(key)
                    .orElseGet(() -> StorageData.builder().key(key).build());
            storageData.setData(data);
            repository.save(storageData);
            log.debug("Stored {} bytes for key: {}", data.length, key);
            return data.length;
        } catch (Exception e) {
            log.error("Failed to store data for key: {}", key, e);
            throw new RuntimeException("Error storing data", e);
        }
    }

    @Override
    @NonNull
    public Optional<byte[]> retrieveData(@NonNull final String key) {
        Assert.hasText(key, "Key must not be empty");
        try {
            Optional<StorageData> data = repository.findByKey(key);
            return data.map(StorageData::getData);
        } catch (Exception e) {
            log.error("Failed to retrieve data for key: {}", key, e);
            throw new RuntimeException("Error retrieving data", e);
        }
    }

    @Override
    @NonNull
    public Map<String, String> getMetadata(@NonNull final String key) {
        Assert.hasText(key, "Key must not be empty");
        try {
            Optional<StorageData> data = repository.findByKey(key);
            return data.map(StorageData::getMetadata).orElse(Map.of());
        } catch (Exception e) {
            log.error("Failed to retrieve metadata for key: {}", key, e);
            throw new RuntimeException("Error retrieving metadata", e);
        }
    }

    @Override
    @Nullable
    public Instant getLastModified(@NonNull final String key) {
        Assert.hasText(key, "Key must not be empty");
        try {
            Optional<StorageData> data = repository.findByKey(key);
            return data.map(StorageData::getLastModifiedTime).orElse(null);
        } catch (Exception e) {
            log.error("Failed to retrieve last modified time for key: {}", key, e);
            return null;
        }
    }

    @Override
    @NonNull
    public List<String> list() {
        try {
            return repository.findAll().stream()
                    .map(StorageData::getKey)
                    .toList();
        } catch (Exception e) {
            log.error("Failed to list all keys", e);
            throw new RuntimeException("Error listing keys", e);
        }
    }

    @Override
    public boolean isAvailable() {
        try {
            long count = repository.count();
            log.debug("Database check successful. Total records: {}", count);
            return true;
        } catch (Exception e) {
            log.error("Database is unavailable", e);
            return false;
        }
    }

    /**
     * Gets the capabilities of this database storage service.
     *
     * @return map of capability names to their values
     */
    public Map<String, Object> getCapabilities() {
        return Map.of(
                "supportsMetadata", true,
                "supportsContentType", true,
                "supportsConcurrentAccess", true,
                "supportsTransactions", true,
                "storageType", "Embedded Database",
                "databaseEngine", "H2",
                "blobSupport", true,
                "mvccEnabled", true,
                "supportsFullTextSearch", false
        );
    }
}