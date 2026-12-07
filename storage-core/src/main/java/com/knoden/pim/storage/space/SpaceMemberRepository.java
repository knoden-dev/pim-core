package com.knoden.pim.storage.space;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpaceMemberRepository extends JpaRepository<SpaceMemberRecord, Long> {

    List<SpaceMemberRecord> findByProfileId(String profileId);

    List<SpaceMemberRecord> findBySpaceIdOrderByAddedAtAscIdAsc(UUID spaceId);

    Optional<SpaceMemberRecord> findBySpaceIdAndProfileId(UUID spaceId, String profileId);

    boolean existsBySpaceIdAndProfileId(UUID spaceId, String profileId);

    long countBySpaceIdAndManagerTrue(UUID spaceId);

    void deleteByProfileId(String profileId);

    void deleteBySpaceId(UUID spaceId);
}
