package com.knoden.pim.events.data;

import java.time.LocalDateTime;

/**
 * Someone kept off a space whatever anyone else does: they can't be added, and setting the screen
 * took them off it. Shown only to whoever the edition's {@link com.knoden.pim.events.SpacePolicy}
 * lets set screens, since the reason itself can be confidential.
 */
public record SpaceScreen(String profileId, String reason, String setBy, LocalDateTime setAt) {
}
