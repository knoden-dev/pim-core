package com.knoden.pim.events.data;

import java.time.LocalDateTime;

/**
 * Someone on a space. Every member reads and writes its data; a {@code manager} may also add and
 * remove members, close it and delete it.
 *
 * @param addedBy who added them, or their own id for whoever opened the space
 */
public record SpaceMember(String profileId, boolean manager, String addedBy, LocalDateTime addedAt) {
}
