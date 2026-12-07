package com.knoden.pim.storage.space;

import com.knoden.pim.events.SpaceAuditObserver;
import com.knoden.pim.events.SpaceDirectory;
import com.knoden.pim.events.SpaceEntry;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * The one way storage code enters a space's tenant: wraps {@link TenantScope} with the checks that
 * must happen BEFORE entry, all failing closed:
 * <ul>
 *   <li><b>No open transaction.</b> Hibernate fixes a session's tenant when the session opens;
 *   entering mid-transaction would silently keep reading and writing the person's own data.</li>
 *   <li><b>The current profile may enter now:</b> on the space, not screened from it, and the
 *   space isn't being deleted - read from the tables at this moment, never cached, so a removal
 *   or a screen counts from the very next entry. A space id arriving on an event is only a claim.</li>
 * </ul>
 * Callers wrap the call INTO their {@code @Transactional} handler method, never code inside one.
 */
@Component
public class SpaceTenantScope implements SpaceEntry {

    private final SpaceDirectory directory;
    private final SpaceRepository spaces;
    private final SpaceMemberRepository members;
    private final CurrentProfile currentProfile;
    private final SpaceAudit audit;

    public SpaceTenantScope(SpaceDirectory directory, SpaceRepository spaces, SpaceMemberRepository members,
                            CurrentProfile currentProfile, SpaceAudit audit) {
        this.directory = directory;
        this.spaces = spaces;
        this.members = members;
        this.currentProfile = currentProfile;
        this.audit = audit;
    }

    /**
     * Runs {@code work} as the space. A refused entry, and a write the work tried in a closed space
     * ({@link ClosedSpaceWriteGuard}, whose transaction has rolled back by the time it arrives here),
     * are audited before the exception goes on.
     */
    @Override
    public <T> T callAs(UUID spaceId, Supplier<T> work) {
        requireNoTransaction();
        String profileId = currentProfile.profileId();
        if (!directory.mayEnter(spaceId, profileId)) {
            audit.record(SpaceAuditObserver.Action.ENTRY, profileId, spaceId, null, "refused", null);
            throw new SpaceEntryRefused(profileId, spaceId);
        }
        try {
            return TenantScope.callAsSpace(spaceId, work);
        } catch (RuntimeException e) {
            if (closedWrite(e)) {
                audit.record(SpaceAuditObserver.Action.WRITE_CLOSED, profileId, spaceId, null, "refused", null);
            }
            throw e;
        }
    }

    private static boolean closedWrite(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ClosedSpaceWriteGuard.ClosedSpaceWriteRefused) {
                return true;
            }
        }
        return false;
    }

    public void runAs(UUID spaceId, Runnable work) {
        callAs(spaceId, () -> {
            work.run();
            return null;
        });
    }

    /** Entry to purge a space being deleted, which {@link #callAs} refuses: only one of its managers,
     * only once deleting it was confirmed ({@link SpaceDatabaseHandler#sealForDeletion}). */
    <T> T callAsToPurge(UUID spaceId, Supplier<T> work) {
        requireNoTransaction();
        String profileId = currentProfile.profileId();
        boolean sealed = spaces.findById(spaceId).map(s -> s.getDeletingSince() != null).orElse(false);
        boolean manager = members.findBySpaceIdAndProfileId(spaceId, profileId)
                .map(SpaceMemberRecord::isManager).orElse(false);
        if (!sealed || !manager) {
            throw new SpaceEntryRefused(profileId, spaceId);
        }
        return TenantScope.callAsSpace(spaceId, work);
    }

    private static void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Enter a space scope before starting a transaction - "
                    + "Hibernate resolves the tenant when the session opens");
        }
    }
}
