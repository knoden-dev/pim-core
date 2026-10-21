package com.knoden.pim.profile;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import java.util.Collection;
import java.util.function.Supplier;

/**
 * Runs work that no request started - a scheduled reminder check, a sweep at startup - once for
 * each profile it should act for. Such work has no {@link ProfileContext}, so on its own it would
 * act for the desktop's one profile, or, on a server, for nobody at all.
 * <p>
 * The edition decides whose work runs: a multi-user server provides a bean built with
 * {@link #of}, over its enabled accounts. Without one, {@link #APPLICATION_PROFILE} applies: the
 * work runs once, unchanged, as whatever {@link CurrentProfile} answers with nothing bound (the
 * desktop's profile; on a server, a tenant nobody owns, so it touches no one's data).
 */
public interface ProfileSweep {

    /** Runs {@code work} once per profile, with that profile bound for the duration. */
    void forEachProfile(Runnable work);

    /** The application's own profile: runs the work once, binding nothing. */
    ProfileSweep APPLICATION_PROFILE = Runnable::run;

    /**
     * A sweep over the profiles {@code profileIds} lists when it runs, each bound through
     * {@link ProfileContext#runAs}. One profile's failure is logged and doesn't stop the others.
     */
    static ProfileSweep of(Supplier<? extends Collection<String>> profileIds) {
        Log log = LogFactory.getLog(ProfileSweep.class);
        return work -> {
            for (String profileId : profileIds.get()) {
                try {
                    ProfileContext.runAs(profileId, work);
                } catch (RuntimeException e) {
                    log.warn("Scheduled work failed for profile " + profileId + ": " + e.getMessage(), e);
                }
            }
        };
    }
}
