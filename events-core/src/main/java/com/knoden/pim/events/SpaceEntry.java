package com.knoden.pim.events;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Capability interface for doing storage work inside a shared space (docs/SHARED_SPACES.md) from a
 * module that doesn't depend on storage, such as a document catalog keeping a matter's documents.
 * Storage implements it with the same checks as its own entry, all failing closed and read at this
 * moment: no transaction may be open yet (Hibernate fixes a session's tenant when it opens), and the
 * current profile must be on the space, not screened from it, with the space not being deleted. A
 * refusal is audited. Callers wrap their transactional work in it, never call it from inside one.
 */
public interface SpaceEntry {

    /**
     * Runs {@code work} as the space for the current profile.
     *
     * @throws Refused if the current profile may not enter the space now
     */
    <T> T callAs(UUID spaceId, Supplier<T> work);

    default void runAs(UUID spaceId, Runnable work) {
        callAs(spaceId, () -> {
            work.run();
            return null;
        });
    }

    /**
     * Someone tried to act in a space they may not enter: not on it, screened from it, or it is being
     * deleted (or it doesn't exist - the same answer, so the refusal says nothing about which). The
     * message is for logs, never for the person.
     */
    class Refused extends IllegalStateException {

        private static final long serialVersionUID = 1L;

        private final UUID spaceId;
        private final String profileId;

        public Refused(String profileId, UUID spaceId) {
            super("Profile '" + profileId + "' may not enter space " + spaceId);
            this.profileId = profileId;
            this.spaceId = spaceId;
        }

        public UUID spaceId() {
            return spaceId;
        }

        public String profileId() {
            return profileId;
        }
    }
}
