package com.knoden.pim.events.data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * A shared space (docs/SHARED_SPACES.md) as one of its own members sees it: its name, whether it is
 * closed, and who is on it (longest standing first). Only ever handed to a member: a space's name
 * may say whose matter it is, so even its existence is kept from everyone else. Screens are not
 * part of it; they are shown only to whoever the edition's {@link com.knoden.pim.events.SpacePolicy}
 * lets set them.
 *
 * @param closedAt when it was closed (read-only from then on), or null while it is open
 */
public record Space(UUID id, String name, LocalDateTime createdAt, LocalDateTime closedAt, List<SpaceMember> members) {

    public Space {
        members = List.copyOf(members);
    }

    public boolean isClosed() {
        return closedAt != null;
    }

    public boolean isManager(String profileId) {
        return members.stream().anyMatch(m -> m.manager() && m.profileId().equals(profileId));
    }

    public long managerCount() {
        return members.stream().filter(SpaceMember::manager).count();
    }
}
