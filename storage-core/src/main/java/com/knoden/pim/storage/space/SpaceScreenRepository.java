package com.knoden.pim.storage.space;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpaceScreenRepository extends JpaRepository<SpaceScreenRecord, Long> {

    List<SpaceScreenRecord> findBySpaceIdOrderBySetAtAscIdAsc(UUID spaceId);

    Optional<SpaceScreenRecord> findBySpaceIdAndProfileId(UUID spaceId, String profileId);

    boolean existsBySpaceIdAndProfileId(UUID spaceId, String profileId);

    void deleteBySpaceId(UUID spaceId);
}
