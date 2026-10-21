package com.knoden.pim.profile;

/**
 * Holds the tenant profile id for the duration of one client connection/request. Set by the STOMP
 * command bridge (engine module) when a Remote-mode client's command arrives, read by
 * {@link DefaultCurrentProfile}, and propagated across the async event-bus executor threads via
 * {@link ProfileContextPropagatingTaskDecorator}. Left unset (null) in the single-process desktop
 * flow, where {@code DefaultCurrentProfile} falls back to the profile resolved once at boot.
 */
public final class ProfileContext {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private ProfileContext() {
    }

    public static void set(String profileId) {
        CURRENT.set(profileId);
    }

    public static String get() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Runs {@code work} with {@code profileId} bound, then restores what this thread had before
     * (even on an exception). For work that no client request started; see {@link ProfileSweep}. */
    public static void runAs(String profileId, Runnable work) {
        java.util.Objects.requireNonNull(profileId, "profileId");
        String previous = CURRENT.get();
        CURRENT.set(profileId);
        try {
            work.run();
        } finally {
            if (previous != null) {
                CURRENT.set(previous);
            } else {
                CURRENT.remove();
            }
        }
    }

    /** Whether the current unit of work arrived over the STOMP remote gateway rather than the
     * local desktop UI - see this class's own Javadoc for why that's exactly what a bound value
     * here means. A file-path-accepting command (import a contacts/calendar file, export mail,
     * add a mail account by path) uses this to tell "the user's own disk" (local, trusted) apart
     * from "some path on the server's disk" (remote, untrusted) - see DEFERRED_DESIGN_NOTES.md's
     * "Per-user scoping for file-path-accepting commands" entry, which this closes for the
     * currently-known commands. */
    public static boolean isRemote() {
        return CURRENT.get() != null;
    }
}
