package com.knoden.pim.storage.space;

import com.knoden.pim.events.SpaceDirectory;
import com.knoden.pim.events.SpacePolicy;
import com.knoden.pim.events.data.Space;
import com.knoden.pim.events.data.SpaceMember;
import com.knoden.pim.events.data.SpaceScreen;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage's {@link SpaceDirectory}: the only read path over the space tables. They aren't
 * tenant-scoped, so Hibernate filters nothing here - every query is keyed by the profile it was
 * asked about, and a space is only described to one of its own members.
 */
@Component
@Transactional(readOnly = true)
public class DefaultSpaceDirectory implements SpaceDirectory {

    private final SpaceRepository spaces;
    private final SpaceMemberRepository members;
    private final SpaceScreenRepository screens;
    private final ObjectProvider<SpacePolicy> policy;

    public DefaultSpaceDirectory(SpaceRepository spaces, SpaceMemberRepository members, SpaceScreenRepository screens,
                                 ObjectProvider<SpacePolicy> policy) {
        this.spaces = spaces;
        this.members = members;
        this.screens = screens;
        this.policy = policy;
    }

    @Override
    public List<Space> spacesOf(String profileId) {
        return members.findByProfileId(profileId).stream()
                .flatMap(m -> spaces.findById(m.getSpaceId()).stream())
                .filter(s -> s.getDeletingSince() == null)
                .map(this::toSpace)
                .sorted(Comparator.comparing(Space::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Space::id))
                .toList();
    }

    @Override
    public Optional<Space> space(UUID spaceId, String profileId) {
        if (spaceId == null || profileId == null || !members.existsBySpaceIdAndProfileId(spaceId, profileId)) {
            return Optional.empty();
        }
        return spaces.findById(spaceId).filter(s -> s.getDeletingSince() == null).map(this::toSpace);
    }

    @Override
    public boolean mayEnter(UUID spaceId, String profileId) {
        if (spaceId == null || profileId == null) {
            return false;
        }
        // Membership and a screen never coexist (screening takes the person off), but both are
        // checked: either alone must be enough to keep someone out.
        return members.existsBySpaceIdAndProfileId(spaceId, profileId)
                && !screens.existsBySpaceIdAndProfileId(spaceId, profileId)
                && spaces.findById(spaceId).map(s -> s.getDeletingSince() == null).orElse(false);
    }

    @Override
    public List<SpaceScreen> screensOf(UUID spaceId, String profileId) {
        if (spaceId == null || profileId == null || !policy().mayScreen(profileId)) {
            return List.of();
        }
        return screens.findBySpaceIdOrderBySetAtAscIdAsc(spaceId).stream()
                .map(s -> new SpaceScreen(s.getProfileId(), s.getReason(), s.getSetBy(), s.getSetAt()))
                .toList();
    }

    @Override
    public boolean isGone(UUID spaceId) {
        return spaceId != null && !spaces.existsById(spaceId);
    }

    private Space toSpace(SpaceRecord space) {
        List<SpaceMember> on = members.findBySpaceIdOrderByAddedAtAscIdAsc(space.getId()).stream()
                .map(m -> new SpaceMember(m.getProfileId(), m.isManager(), m.getAddedBy(), m.getAddedAt()))
                .toList();
        return new Space(space.getId(), space.getName(), space.getCreatedAt(), space.getClosedAt(), on);
    }

    private SpacePolicy policy() {
        return policy.getIfAvailable(() -> SpacePolicy.DEFAULT);
    }
}
