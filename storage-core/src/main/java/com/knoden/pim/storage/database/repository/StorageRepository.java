package com.knoden.pim.storage.database.repository;

import com.knoden.pim.storage.database.entity.StorageData;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Repository interface for storage operations.
 * Leverages Spring Data JPA for efficient database operations.
 */
@Repository
@Transactional(readOnly = true)
public interface StorageRepository extends JpaRepository<StorageData, String> {

    /**
     * Finds all storage entries with keys matching the given pattern.
     * Uses database indexing for efficient prefix search.
     *
     * @param pattern the pattern to match (using SQL LIKE syntax)
     * @param pageable pagination information
     * @return page of matching keys
     */
    @Query(value = "SELECT s.key FROM StorageData s WHERE s.key LIKE :pattern%")
    Page<String> findKeysByPattern(@Param("pattern") String pattern, Pageable pageable);

    /**
     * Searches storage entries by metadata content.
     * Note: Performance depends on database metadata column indexing.
     *
     * @param criteria criteria to search in metadata
     * @param pageable pagination information
     * @return page of matching keys
     */
    @Query("SELECT s.key FROM StorageData s WHERE s.metadata LIKE %:criteria%")
    Page<String> searchByMetadata(@Param("criteria") String criteria, Pageable pageable);

    /**
     * Calculates total size of all stored data.
     * Uses database aggregation for efficiency.
     *
     * @return sum of all data sizes
     */
    @Query("SELECT COALESCE(SUM(s.size), 0) FROM StorageData s")
    Long getTotalStorageSize();
}