package com.knoden.pim.storage.config;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;

import java.util.Optional;

/**
 * Whose data the work in flight reads and writes: the household's tenant inside a
 * {@link TenantScope}, otherwise the bound profile's. One rule for every kind of storage, so a
 * database row and a stored file of the same work always belong to the same owner.
 * <p>
 * A profile id in a reserved namespace is refused outright - otherwise a profile named e.g.
 * "household:&lt;id&gt;" (a free-form PIM_PROFILE_ID, a hand-edited profiles file, a Remote account name)
 * would simply BE that household's tenant, with no membership involved.
 */
public final class StorageOwner {

    private StorageOwner() {
    }

    /**
     * The owner's tenant id, or empty when no profile is bound (and no household scope is active).
     *
     * @throws IllegalStateException when the bound profile id is in a reserved tenant namespace
     */
    public static Optional<String> current(CurrentProfile currentProfile) {
        Optional<String> household = TenantScope.active();
        if (household.isPresent()) {
            return household;
        }
        Optional<String> profileId = currentProfile.boundProfileId();
        if (profileId.isPresent() && TenantScope.isReservedTenantId(profileId.get())) {
            throw new IllegalStateException("Profile id '" + profileId.get() + "' is in a reserved "
                    + "tenant namespace - refusing to use it as a tenant");
        }
        return profileId;
    }
}
