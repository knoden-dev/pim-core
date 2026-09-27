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
 * Entry takes a household id, not a raw tenant string, so a scope can only ever target a
 * household tenant - never another person's profile. Callers don't use this directly: storage's
 * {@code HouseholdTenantScope} wraps it with the checks that must precede entry.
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

    /** Reserved namespace for tenants that belong to no user. */
    public static final String SYSTEM_TENANT_PREFIX = "system:";

    /**
     * The tenant a database session gets when no authenticated profile is bound to its thread
     * (e.g. while a login is being checked). No profile can ever have this id, so such a session
     * sees none of any user's tenant-scoped data.
     */
    public static final String UNBOUND_TENANT_ID = SYSTEM_TENANT_PREFIX + "unbound";

    /** Whether {@code id} is in a namespace no profile may use: household or system tenants. */
    public static boolean isReservedTenantId(String id) {
        return isHouseholdTenantId(id) || (id != null && id.startsWith(SYSTEM_TENANT_PREFIX));
    }

    /** The household tenant this thread is currently acting as, if any. */
    public static Optional<String> active() {
        return Optional.ofNullable(ACTIVE.get());
    }

    /** Runs {@code work} as the household, restoring the previous state afterwards (even on an
     * exception). Re-entering the same household is a harmless no-op; entering a DIFFERENT
     * household from inside one throws - that's never intended, and silently switching would mix
     * two households' data in one operation. */
    public static <T> T callAs(UUID householdId, Supplier<T> work) {
        String tenantId = householdTenantId(householdId);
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

    public static void runAs(UUID householdId, Runnable work) {
        callAs(householdId, () -> {
            work.run();
            return null;
        });
    }
}
