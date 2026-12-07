package com.knoden.pim.ai.vector;

import com.knoden.pim.events.SpaceAuditObserver;
import com.knoden.pim.events.SpaceDirectory;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * The AI module's way into a shared space's memory (docs/SHARED_SPACES.md): while {@code work} runs,
 * every memory store, recall and delete on this thread is the space's ({@link MemoryOwner}). Entered
 * only when the acting person may enter the space now ({@link SpaceDirectory#mayEnter}: on it, not
 * screened, not being deleted), read at each entry, so a removal or a screen counts from the next
 * message. Without a {@link SpaceDirectory} (an edition with no spaces) nobody gets in.
 * <p>
 * A refusal is told to the edition's {@link SpaceAuditObserver}s (its audit log).
 * <p>
 * Not propagated to other threads, like every {@link TenantScope}.
 */
@Component
public class SpaceMemoryScope {

    private final ObjectProvider<SpaceDirectory> directory;
    private final CurrentProfile currentProfile;
    private final ObjectProvider<SpaceAuditObserver> audit;

    public SpaceMemoryScope(ObjectProvider<SpaceDirectory> directory, CurrentProfile currentProfile,
                            ObjectProvider<SpaceAuditObserver> audit) {
        this.directory = directory;
        this.currentProfile = currentProfile;
        this.audit = audit;
    }

    public <T> T callAs(UUID spaceId, Supplier<T> work) {
        SpaceDirectory spaces = directory.getIfAvailable();
        String profileId = currentProfile.profileId();
        if (spaces == null || spaceId == null || !spaces.mayEnter(spaceId, profileId)) {
            SpaceAuditObserver.Entry entry = new SpaceAuditObserver.Entry(SpaceAuditObserver.Action.MEMORY_ENTRY,
                    profileId, spaceId, null, false, "refused");
            audit.orderedStream().forEach(o -> o.recorded(entry));
            throw new SpaceMemoryRefused(profileId, spaceId);
        }
        return TenantScope.callAsSpace(spaceId, work);
    }

    public void runAs(UUID spaceId, Runnable work) {
        callAs(spaceId, () -> {
            work.run();
            return null;
        });
    }

    /**
     * Runs {@code work} as a space that no longer exists, to drop what it left in memory. Refused
     * while the space exists, so this never empties a live space's memory.
     */
    public void runAsDeleted(UUID spaceId, Runnable work) {
        SpaceDirectory spaces = directory.getIfAvailable();
        if (spaces == null || spaceId == null || !spaces.isGone(spaceId)) {
            throw new SpaceMemoryRefused(currentProfile.profileId(), spaceId);
        }
        TenantScope.runAsSpace(spaceId, work);
    }

    /** Whether the space no longer exists (deleted, or never was); never true without spaces. */
    public boolean isGone(UUID spaceId) {
        SpaceDirectory spaces = directory.getIfAvailable();
        return spaces != null && spaceId != null && spaces.isGone(spaceId);
    }

    /** Someone asked for a space's memory they may not have; the message is for logs only. */
    public static class SpaceMemoryRefused extends IllegalStateException {

        private static final long serialVersionUID = 1L;

        SpaceMemoryRefused(String profileId, UUID spaceId) {
            super("Profile '" + profileId + "' may not use the memory of space " + spaceId);
        }
    }
}
