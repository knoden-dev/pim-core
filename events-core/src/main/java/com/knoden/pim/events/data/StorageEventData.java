package com.knoden.pim.events.data;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Event data for storage operations (store, retrieve, update, delete).
 * Used for event-based communication with storage services.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StorageEventData {

    /**
     * Type of storage operation (STORE, RETRIEVE, UPDATE, DELETE, LIST, SEARCH).
     */
    private OperationType operation;

    /**
     * Unique key/identifier for the data being stored or retrieved.
     */
    private String key;

    /**
     * Content to be stored (for STORE and UPDATE operations).
     */
    private String content;

    /**
     * Optional metadata for the storage operation.
     */
    private Map<String, String> metadata;

    /**
     * Search query (for SEARCH operations).
     */
    private String query;

    /**
     * Result of the operation (used in response events).
     */
    private String result;

    /**
     * Status of the operation (SUCCESS, FAILURE, NOT_FOUND).
     */
    private OperationStatus status;

    /**
     * Error message if operation failed.
     */
    private String errorMessage;

    public enum OperationType {
        STORE,
        RETRIEVE,
        UPDATE,
        DELETE,
        LIST,
        SEARCH
    }

    public enum OperationStatus {
        SUCCESS,
        FAILURE,
        NOT_FOUND,
        PENDING
    }

    /**
     * Constructor for STORE/UPDATE operations.
     */
    public StorageEventData(OperationType operation, String key, String content) {
        this.operation = operation;
        this.key = key;
        this.content = content;
        this.status = OperationStatus.PENDING;
    }

    /**
     * Constructor for RETRIEVE/DELETE operations.
     */
    public StorageEventData(OperationType operation, String key) {
        this.operation = operation;
        this.key = key;
        this.status = OperationStatus.PENDING;
    }
}
