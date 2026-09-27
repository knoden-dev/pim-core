package com.knoden.pim.ai.rag;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Tracks processing statistics for RAG operations.
 * Provides metrics about document processing, embedding generation,
 * and query operations.
 */
public interface ProcessingStats {

    /**
     * Gets total number of documents processed
     */
    long getTotalProcessed();

    /**
     * Gets number of successfully processed documents
     */
    long getSuccessfullyProcessed();

    /**
     * Gets number of failed document processing attempts
     */
    long getFailedProcessing();

    /**
     * Gets average time taken to process a document
     */
    Duration getAverageProcessingTime();

    /**
     * Gets total time spent processing documents
     */
    Duration getTotalProcessingTime();

    /**
     * Gets timestamp of last processed document
     */
    LocalDateTime getLastProcessed();

    /**
     * Gets total number of queries processed
     */
    long getTotalQueries();

    /**
     * Gets average query response time
     */
    Duration getAverageQueryTime();

    /**
     * Gets map of error types and their counts
     */
    Map<String, Integer> getErrorTypes();

    /**
     * Records a successful document processing operation
     *
     * @param processingTime Time taken to process the document
     */
    void recordSuccess(Duration processingTime);

    /**
     * Records a failed document processing operation
     *
     * @param errorType Type of error that occurred
     */
    void recordFailure(String errorType);

    /**
     * Records a successful query operation
     *
     * @param queryTime Time taken to process the query
     */
    void recordQuery(Duration queryTime);

    /**
     * Resets all statistics to zero
     */
    void reset();
}