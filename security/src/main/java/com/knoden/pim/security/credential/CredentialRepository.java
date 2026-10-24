package com.knoden.pim.security.credential;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * The sign-in bookkeeping is written by single atomic statements rather than by saving the record:
 * two sign-ins of the same user at the same moment (two devices, or parallel guesses) would
 * otherwise conflict on the record's version, failing one sign-in or losing a failed attempt from
 * the lockout count. Each still bumps the version, so a concurrent password change notices.
 */
@Repository
public interface CredentialRepository extends JpaRepository<CredentialRecord, Long> {

    Optional<CredentialRecord> findByUsernameIgnoreCase(String username);

    /** Counts one failed sign-in; concurrent ones each count. */
    @Modifying
    @Query("update CredentialRecord c set c.failedAttempts = c.failedAttempts + 1, c.lastFailedAttempt = :at, "
            + "c.version = c.version + 1 where c.id = :id")
    int recordFailedAttempt(@Param("id") Long id, @Param("at") LocalDateTime at);

    /** Clears the failed sign-ins, if there are any; returns how many records changed (0 or 1). */
    @Modifying
    @Query("update CredentialRecord c set c.failedAttempts = 0, c.lastFailedAttempt = null, c.version = c.version + 1 "
            + "where c.id = :id and (c.failedAttempts <> 0 or c.lastFailedAttempt is not null)")
    int clearFailedAttempts(@Param("id") Long id);

    /** Replaces the password hash with a stronger encoding of the same password, only if it is still
     * {@code oldHash} (a password change in between wins). */
    @Modifying
    @Query("update CredentialRecord c set c.passwordHash = :newHash, c.updatedAt = :at, c.version = c.version + 1 "
            + "where c.id = :id and c.passwordHash = :oldHash")
    int upgradePasswordHash(@Param("id") Long id, @Param("oldHash") String oldHash, @Param("newHash") String newHash,
                            @Param("at") LocalDateTime at);
}
