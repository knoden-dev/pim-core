package com.knoden.pim.storage;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Unified interface for all storage services. Provides common operations
 * for storing, retrieving, updating, deleting, searching data, and managing metadata.
 * Includes default implementations for unsupported systems.
 */
public interface StorageService {

    /**
     * Checks if the storage service is available and operational.
     *
     * @return true if the storage is accessible and functioning, false otherwise
     */
    default boolean isAvailable() {
        return false;
    }

    /**
     * Stores binary data in the storage service.
     *
     * @param key  unique identifier for the data, must not be blank
     * @param data binary data to store, must not be null
     * @return the size of the data stored
     * @throws IllegalArgumentException if key or data is invalid
     * @throws RuntimeException if the operation fails
     */
    default int store(@NonNull String key, @NonNull byte[] data) {
        return 0;
    }

    /**
     * Stores string data in the storage service.
     *
     * @param key  unique identifier for the data, must not be blank
     * @param data string data to store, must not be null
     * @return the size of the data stored
     * @throws IllegalArgumentException if key or data is invalid
     * @throws RuntimeException if the operation fails
     */
    default int store(@NonNull String key, @NonNull String data) {
        return store(key, data.getBytes());
    }

    /**
     * Retrieves binary data from the storage service.
     *
     * @param key unique identifier for the data, must not be blank
     * @return Optional containing the binary data if found
     * @throws IllegalArgumentException if key is invalid
     * @throws RuntimeException if the operation fails
     */
    @NonNull
    default Optional<byte[]> retrieveData(@NonNull String key){
        return Optional.empty();
    }

    /**
     * Retrieves string data from the storage service.
     *
     * @param key unique identifier for the data, must not be blank
     * @return Optional containing the string data if found
     * @throws IllegalArgumentException if key is invalid
     * @throws RuntimeException if the operation fails
     */
    default Optional<String> retrieveText(@NonNull String key) {
        return retrieveData(key).map(String::new);
    }

    /**
     * Updates binary data in the storage service.
     *
     * @param key  unique identifier for the data, must not be blank
     * @param data binary data to update, must not be null
     * @return the size of the data updated
     * @throws IllegalArgumentException if key or data is invalid
     * @throws RuntimeException if the operation fails
     */
    default int update(@NonNull String key, @NonNull byte[] data) {
        return 0;
    }

    /**
     * Updates string data in the storage service.
     *
     * @param key  unique identifier for the data, must not be blank
     * @param data string data to update, must not be null
     * @return the size of the data updated
     * @throws IllegalArgumentException if key or data is invalid
     * @throws RuntimeException if the operation fails
     */
    default int update(@NonNull String key, @NonNull String data) {
        return update(key, data.getBytes());
    }

    /**
     * Deletes data from the storage service.
     *
     * @param key unique identifier for the data, must not be blank
     * @return true if deletion is successful
     * @throws IllegalArgumentException if key is invalid
     * @throws RuntimeException if the operation fails
     */
    default boolean delete(@NonNull String key) {
        return false;
    };

    /**
     * Retrieves metadata for a specific key.
     *
     * @param key unique identifier for the data
     * @return metadata map, never null but may be empty
     * @throws IllegalArgumentException if key is invalid
     */
    @NonNull
    default Map<String, String> getMetadata(@NonNull String key) {
        return Map.of();
    }

    /**
     * Updates metadata for a specific key.
     *
     * @param key      unique identifier for the data
     * @param metadata metadata map to update
     * @return true if update succeeds
     * @throws IllegalArgumentException if key or metadata is invalid
     */
    default boolean updateMetadata(@NonNull String key, @NonNull Map<String, String> metadata) {
        return false;
    }

    /**
     * Retrieves the last modified timestamp for a specific key.
     *
     * @param key unique identifier for the data
     * @return last modified timestamp, or null if not available
     */
    @Nullable
    default Instant getLastModified(@NonNull String key) {
        return null;
    }

    /**
     * Searches for keys matching a specific query.
     *
     * @param query search query string
     * @return list of matching keys, never null but may be empty
     * @throws IllegalArgumentException if query is invalid
     * @throws RuntimeException if the operation fails
     */
    @NonNull
    default List<String> search(@NonNull String query) {
        throw new UnsupportedOperationException("Search not supported by this storage type");
    }

    /**
     * Lists all keys stored in the storage service.
     *
     * @return list of all keys, never null but may be empty
     * @throws RuntimeException if the operation fails
     */
    @NonNull
    default List<String> list() {
        return List.of();
    }
}