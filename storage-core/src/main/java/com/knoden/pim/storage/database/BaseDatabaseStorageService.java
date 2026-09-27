package com.knoden.pim.storage.database;

import com.knoden.pim.storage.database.entity.StorageData;
import com.knoden.pim.storage.database.repository.StorageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.util.Map;
import java.util.Optional;

/**
 * Base implementation of the DatabaseStorage interface.
 * STRICTLY DECOUPLED from all Spring Event infrastructure.
 * Provides common database operations with robust error handling, logging, and transactional support.
 */
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public abstract class BaseDatabaseStorageService implements DatabaseStorage {

    protected final StorageRepository repository;

    @Override
    @Transactional
    public int update(String key, byte[] data, Map<String, String> metadata) {
        validateInput(key, data);
        try {
            Optional<StorageData> existingData = repository.findById(key);
            if (existingData.isPresent()) {
                StorageData storageData = existingData.get();
                storageData.setData(data);
                storageData.setMetadata(metadata);
                repository.save(storageData);
                log.debug("Updated data for key: {}", key);
                return 1;
            }
            log.warn("No existing record found for key: {}", key);
            return 0;
        } catch (DataAccessException e) {
            log.error("Database access exception during update for key: {}", key, e);
            return 0;
        }
    }

    /**
     * Validates the input for storage operations.
     */
    private void validateInput(String key, byte[] data) {
        Assert.hasText(key, "Key must not be empty");
        Assert.notNull(data, "Data must not be null");
    }

    @Override
    @Transactional
    public int update(String key, byte[] data) {
        return update(key, data, null);
    }

    @Override
    @Transactional
    public boolean delete(String key) {
        Assert.hasText(key, "Key must not be empty");
        try {
            // deleteById is a silent no-op (not an exception) when the id doesn't exist, so
            // unconditionally returning true afterward misreported success for a key that was
            // never actually deleted - a real bug found by code review, 2026-09-04.
            if (!repository.existsById(key)) {
                log.debug("No existing record found for key: {}", key);
                return false;
            }
            repository.deleteById(key);
            log.debug("Deleted data with key: {}", key);
            return true;
        } catch (DataAccessException e) {
            log.error("Failed to delete key: {}", key, e);
            return false;
        }
    }
}