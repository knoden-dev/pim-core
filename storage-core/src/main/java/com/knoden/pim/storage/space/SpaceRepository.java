package com.knoden.pim.storage.space;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SpaceRepository extends JpaRepository<SpaceRecord, UUID> {

    /** The space, locked until the transaction ends: every change to one space's membership takes
     * this first, so two changes to the same space never both pass a "last manager" check. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SpaceRecord s where s.id = :id")
    Optional<SpaceRecord> lockById(@Param("id") UUID id);
}
