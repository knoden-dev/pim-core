package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;

/**
 * Whose memory the work in flight reads and writes: a shared space's, while {@link SpaceMemoryScope}
 * (or storage's space scope) has this thread acting in one, otherwise the acting person's. One rule
 * for every store, recall and delete, so a space's records never land in a person's memory and a
 * person's are never recalled for a space's work.
 * <p>
 * A household scope doesn't change it: households keep no memory of their own, and their members'
 * memories stay their own, as before spaces.
 */
final class MemoryOwner {

    private MemoryOwner() {
    }

    /** Throws when no profile is acting (CurrentProfile's rule), even inside a space: nothing is kept for nobody. */
    static String of(CurrentProfile currentProfile) {
        String person = currentProfile.profileId();
        return TenantScope.active().filter(TenantScope::isSpaceTenantId).orElse(person);
    }
}
