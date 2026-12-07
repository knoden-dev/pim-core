package com.knoden.pim.storage.config;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Whose data the work in flight reads and writes: the household's or space's tenant inside a
 * {@link TenantScope}, otherwise the bound profile's. One rule for every kind of storage, so a
 * database row and a stored file of the same work always belong to the same owner.
 * <p>
 * A profile id in a reserved namespace is refused outright - otherwise a profile named e.g.
 * "household:&lt;id&gt;" (a free-form PIM_PROFILE_ID, a hand-edited profiles file, a Remote account name)
 * would simply BE that household's tenant, with no membership involved.
 */
public final class StorageOwner {

    private static final Pattern SAFE_PROFILE_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final Pattern UUID_TEXT = Pattern.compile("[0-9a-f-]{36}");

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

    /**
     * The folder an owner's files are kept in, under the storage folder: {@code profile-<id>} for a
     * profile id of lower case letters, digits, {@code -} and {@code _}; {@code profile~<sha-256 of
     * the id>} for any other (so ids differing only in case, or holding characters a file system
     * refuses, never share a folder); {@code household-<uuid>} for a household's tenant id; {@code space-<uuid>} for a space's.
     */
    public static String folderName(String owner) {
        if (TenantScope.isHouseholdTenantId(owner)) {
            String householdId = owner.substring(TenantScope.HOUSEHOLD_TENANT_PREFIX.length());
            if (!UUID_TEXT.matcher(householdId).matches()) {
                throw new IllegalStateException("Household tenant id is not a UUID");
            }
            return "household-" + householdId;
        }
        if (TenantScope.isSpaceTenantId(owner)) {
            String spaceId = owner.substring(TenantScope.SPACE_TENANT_PREFIX.length());
            if (!UUID_TEXT.matcher(spaceId).matches()) {
                throw new IllegalStateException("Space tenant id is not a UUID");
            }
            return "space-" + spaceId;
        }
        if (SAFE_PROFILE_ID.matcher(owner).matches()) {
            return "profile-" + owner;
        }
        return "profile~" + sha256Hex(owner);
    }

    private static String sha256Hex(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
