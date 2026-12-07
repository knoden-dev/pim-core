package com.knoden.pim.profile;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * "Acting as a household" for one operation: while a scope is active on this thread, storage's
 * Hibernate tenant resolver answers with the household's tenant id instead of the current
 * profile's, so the household's shared data is read and written with exactly the code and tables
 * personal data already uses (see HOUSEHOLD_DESIGN.md).
 * <p>
 * Deliberately separate from {@link ProfileContext}: that one says WHO is acting (and a bound
 * value there means "a remote request"), this one says WHOSE data they're acting on - the person
 * stays the person inside a household scope. And deliberately NOT propagated to other threads
 * (unlike ProfileContext's task decorator): a scope covers one explicit piece of work, never every
 * listener reacting to an event published from inside it.
 * <p>
 * Entry takes a household or space id, not a raw tenant string, so a scope can only ever target a
 * shared tenant - never another person's profile. Callers don't use this directly: storage's
 * {@code HouseholdTenantScope} and {@code SpaceTenantScope} wrap it with the checks that must
 * precede entry.
 * <p>
 * Spaces (docs/SHARED_SPACES.md) are the second kind of shared tenant: many per person, each with
 * its own members (a law firm's matters). They use the same seam, under {@code space:<uuid>}.
 */
public final class TenantScope {

    /** Reserved namespace for household tenant ids; storage refuses any PROFILE id starting with
     * it, so a profile can never alias a household's tenant. */
    public static final String HOUSEHOLD_TENANT_PREFIX = "household:";

    private static final ThreadLocal<String> ACTIVE = new ThreadLocal<>();

    private TenantScope() {
    }

    public static String householdTenantId(UUID householdId) {
        return HOUSEHOLD_TENANT_PREFIX + Objects.requireNonNull(householdId, "householdId");
    }

    public static boolean isHouseholdTenantId(String tenantId) {
        return tenantId != null && tenantId.startsWith(HOUSEHOLD_TENANT_PREFIX);
    }

    /** Reserved namespace for space tenant ids; refused as a profile id like the household one. */
    public static final String SPACE_TENANT_PREFIX = "space:";

    public static String spaceTenantId(UUID spaceId) {
        return SPACE_TENANT_PREFIX + Objects.requireNonNull(spaceId, "spaceId");
    }

    public static boolean isSpaceTenantId(String tenantId) {
        return tenantId != null && tenantId.startsWith(SPACE_TENANT_PREFIX);
    }

    /** Reserved namespace for tenants that belong to no user. */
    public static final String SYSTEM_TENANT_PREFIX = "system:";

    /**
     * The tenant a database session gets when no authenticated profile is bound to its thread
     * (e.g. while a login is being checked). No profile can ever have this id, so such a session
     * sees none of any user's tenant-scoped data.
     */
    public static final String UNBOUND_TENANT_ID = SYSTEM_TENANT_PREFIX + "unbound";

    /** Whether {@code id} is in a namespace no profile may use: household, space or system tenants. */
    public static boolean isReservedTenantId(String id) {
        return isHouseholdTenantId(id) || isSpaceTenantId(id) || (id != null && id.startsWith(SYSTEM_TENANT_PREFIX));
    }

    /**
     * Who owns what is written now for {@code profileId}: the space, while this thread acts in one
     * (its tenant id, {@code space:<uuid>}), otherwise the person. The one rule for data kept outside
     * the database's tenant columns - memories, indexed passages, in-memory caches - so a space's
     * never lands with a person and a person's never with a space. A household scope doesn't change
     * it: households keep nothing of their own outside their rows.
     */
    public static String dataOwner(String profileId) {
        return active().filter(TenantScope::isSpaceTenantId).orElse(profileId);
    }

    /** The space this thread is acting as, if it is acting as one. */
    public static Optional<UUID> activeSpace() {
        return active().filter(TenantScope::isSpaceTenantId)
                .map(id -> UUID.fromString(id.substring(SPACE_TENANT_PREFIX.length())));
    }

    /** The shared tenant (household or space) this thread is currently acting as, if any. */
    public static Optional<String> active() {
        return Optional.ofNullable(ACTIVE.get());
    }

    /** Runs {@code work} as the household, restoring the previous state afterwards (even on an
     * exception). Re-entering the same household is a harmless no-op; entering a DIFFERENT shared
     * tenant from inside one throws - that's never intended, and silently switching would mix two
     * tenants' data in one operation. */
    public static <T> T callAs(UUID householdId, Supplier<T> work) {
        return enter(householdTenantId(householdId), work);
    }

    public static void runAs(UUID householdId, Runnable work) {
        callAs(householdId, () -> {
            work.run();
            return null;
        });
    }

    /** As {@link #callAs}, for a space: the same rules, under the space's tenant id. */
    public static <T> T callAsSpace(UUID spaceId, Supplier<T> work) {
        return enter(spaceTenantId(spaceId), work);
    }

    public static void runAsSpace(UUID spaceId, Runnable work) {
        callAsSpace(spaceId, () -> {
            work.run();
            return null;
        });
    }

    private static <T> T enter(String tenantId, Supplier<T> work) {
        String previous = ACTIVE.get();
        if (previous != null && !previous.equals(tenantId)) {
            throw new IllegalStateException("Already acting as " + previous + " - can't enter " + tenantId + " inside it");
        }
        ACTIVE.set(tenantId);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                ACTIVE.remove();
            }
        }
    }
}
