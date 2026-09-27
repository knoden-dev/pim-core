package com.knoden.pim.storage.database;

import com.knoden.pim.storage.StorageService;
import org.jspecify.annotations.Nullable;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * Interface for database storage operations. Extends StorageService
 * to add database-specific functionality.
 */
@Validated
public interface DatabaseStorage extends StorageService {

    /**
     * Updates existing data with metadata in the database.
     *
     * @param key      unique identifier
     * @param data     new binary data
     * @param metadata optional metadata
     * @return the number of records updated (0 if none, 1 for a successful update)
     */
    @Transactional
    int update(@NotBlank String key, @NotNull byte[] data, @Nullable Map<String, String> metadata);
}
