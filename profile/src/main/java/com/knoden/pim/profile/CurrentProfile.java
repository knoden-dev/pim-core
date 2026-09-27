package com.knoden.pim.profile;

/**
 * The active tenant profile for the current unit of work. In the single-process desktop flow
 * (Local mode), one profile is active for the whole process lifetime - switching profiles means
 * restarting the app (see {@code ProfileSelectionOrchestrator} in the engine module) - and this
 * reads that boot-time value from any thread. In a multi-user server deployment (Remote mode),
 * each client connection binds its own profile id via {@link ProfileContext} for the duration of
 * that connection's in-flight work, propagated across async event-bus executor threads by
 * {@link ProfileContextPropagatingTaskDecorator}, and this returns the contextual value instead.
 * Callers should treat this as "whichever profile owns the work currently in flight," not assume
 * either mode specifically.
 */
public interface CurrentProfile {

    /** The active profile's short id (e.g. "sam"), used as the DB tenant discriminator, vector-store userId, and file-path scoping segment. */
    String profileId();

    /**
     * The profile bound to this unit of work, or empty when there is none. For callers that must
     * tell "nobody" apart from a real profile without an exception - the database tenant resolver
     * in particular. Implementations that never lack a profile can keep the default.
     */
    default java.util.Optional<String> boundProfileId() {
        return java.util.Optional.ofNullable(profileId());
    }
}
