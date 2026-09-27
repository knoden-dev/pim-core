package com.knoden.pim.ai.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Default implementation of ProcessingStats.
 * Thread-safe tracking of RAG processing statistics using atomic variables.
 */
@Component
public class DefaultProcessingStats implements ProcessingStats {

    private static final Logger log = LoggerFactory.getLogger(DefaultProcessingStats.class);

    // Document processing stats
    private final AtomicLong totalProcessed = new AtomicLong(0);
    private final AtomicLong successfullyProcessed = new AtomicLong(0);
    private final AtomicLong failedProcessing = new AtomicLong(0);
    private final AtomicReference<Duration> totalProcessingTime = new AtomicReference<>(Duration.ZERO);
    private final AtomicReference<LocalDateTime> lastProcessed = new AtomicReference<>();

    // Query stats
    private final AtomicLong totalQueries = new AtomicLong(0);
    private final AtomicReference<Duration> totalQueryTime = new AtomicReference<>(Duration.ZERO);

    // Error tracking
    private final Map<String, Integer> errorTypes = new ConcurrentHashMap<>();

    @Override
    public long getTotalProcessed() {
        return totalProcessed.get();
    }

    @Override
    public long getSuccessfullyProcessed() {
        return successfullyProcessed.get();
    }

    @Override
    public long getFailedProcessing() {
        return failedProcessing.get();
    }

    @Override
    public Duration getAverageProcessingTime() {
        long total = totalProcessed.get();
        if (total == 0) {
            return Duration.ZERO;
        }
        return totalProcessingTime.get().dividedBy(total);
    }

    @Override
    public Duration getTotalProcessingTime() {
        return totalProcessingTime.get();
    }

    @Override
    public LocalDateTime getLastProcessed() {
        return lastProcessed.get();
    }

    @Override
    public long getTotalQueries() {
        return totalQueries.get();
    }

    @Override
    public Duration getAverageQueryTime() {
        long total = totalQueries.get();
        if (total == 0) {
            return Duration.ZERO;
        }
        return totalQueryTime.get().dividedBy(total);
    }

    @Override
    public Map<String, Integer> getErrorTypes() {
        return Map.copyOf(errorTypes);
    }

    @Override
    public synchronized void recordSuccess(Duration processingTime) {
        try {
            Assert.notNull(processingTime, "Processing time must not be null");

            totalProcessed.incrementAndGet();
            successfullyProcessed.incrementAndGet();
            totalProcessingTime.accumulateAndGet(processingTime, Duration::plus);
            lastProcessed.set(LocalDateTime.now());

            log.debug("Recorded successful processing: {} ms", processingTime.toMillis());
        } catch (Exception e) {
            log.error("Failed to record processing success", e);
        }
    }

    @Override
    public synchronized void recordFailure(String errorType) {
        try {
            Assert.hasText(errorType, "Error type must not be empty");

            totalProcessed.incrementAndGet();
            failedProcessing.incrementAndGet();
            errorTypes.merge(errorType, 1, Integer::sum);
            lastProcessed.set(LocalDateTime.now());

            log.warn("Recorded processing failure: {}", errorType);
        } catch (Exception e) {
            log.error("Failed to record processing failure", e);
        }
    }

    @Override
    public synchronized void recordQuery(Duration queryTime) {
        try {
            Assert.notNull(queryTime, "Query time must not be null");

            totalQueries.incrementAndGet();
            totalQueryTime.accumulateAndGet(queryTime, Duration::plus);

            log.debug("Recorded query processing: {} ms", queryTime.toMillis());
        } catch (Exception e) {
            log.error("Failed to record query time", e);
        }
    }

    @Override
    public synchronized void reset() {
        try {
            totalProcessed.set(0);
            successfullyProcessed.set(0);
            failedProcessing.set(0);
            totalProcessingTime.set(Duration.ZERO);
            lastProcessed.set(null);
            totalQueries.set(0);
            totalQueryTime.set(Duration.ZERO);
            errorTypes.clear();

            log.info("Processing statistics reset");
        } catch (Exception e) {
            log.error("Failed to reset statistics", e);
        }
    }
}