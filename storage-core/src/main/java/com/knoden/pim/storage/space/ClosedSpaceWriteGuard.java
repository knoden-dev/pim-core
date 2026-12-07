package com.knoden.pim.storage.space;

import com.knoden.pim.profile.TenantScope;
import org.hibernate.Interceptor;
import org.hibernate.type.Type;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Keeps a closed space read-only where its data is written (docs/SHARED_SPACES.md, rule 8): every
 * insert, update and delete Hibernate flushes - an entity or one of its collections - while acting in
 * a space is refused if that space is closed, whichever app or code path asked. The one exception is a
 * space being deleted, whose data must be purged. A space that can't be found is refused too.
 * <p>
 * Registered as the session factory's interceptor ({@code TenantConfiguration}); the file storage
 * asks it too before each write, so a closed space's files are read-only as well. Bulk JPQL or SQL
 * updates don't pass through an interceptor; nothing in a space uses them.
 */
public class ClosedSpaceWriteGuard implements Interceptor {

    private final ObjectProvider<JdbcTemplate> jdbc;

    public ClosedSpaceWriteGuard(ObjectProvider<JdbcTemplate> jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean onPersist(Object entity, Object id, Object[] state, String[] propertyNames, Type[] types) {
        check();
        return false;
    }

    @Override
    public boolean onFlushDirty(Object entity, Object id, Object[] currentState, Object[] previousState,
                                String[] propertyNames, Type[] types) {
        check();
        return false;
    }

    @Override
    public void onRemove(Object entity, Object id, Object[] state, String[] propertyNames, Type[] types) {
        check();
    }

    @Override
    public void onCollectionRecreate(Object collection, Object key) {
        check();
    }

    @Override
    public void onCollectionRemove(Object collection, Object key) {
        check();
    }

    @Override
    public void onCollectionUpdate(Object collection, Object key) {
        check();
    }

    private void check() {
        checkActiveSpace();
    }

    /**
     * Refuses a write while this thread acts in a closed space (or one that can't be found); does
     * nothing outside a space. Also what keeps a closed space's files read-only ({@code DefaultFileStorage}).
     *
     * @throws ClosedSpaceWriteRefused if the space acted in is closed
     */
    public void checkActiveSpace() {
        Optional<String> tenant = TenantScope.active().filter(TenantScope::isSpaceTenantId);
        if (tenant.isEmpty()) {
            return;
        }
        UUID spaceId = UUID.fromString(tenant.get().substring(TenantScope.SPACE_TENANT_PREFIX.length()));
        List<Boolean> writable = jdbc.getObject().query(
                "select case when closed_at is null or deleting_since is not null then true else false end from space where id = ?",
                (row, n) -> row.getBoolean(1), spaceId);
        if (writable.isEmpty() || !writable.getFirst()) {
            throw new ClosedSpaceWriteRefused(spaceId);
        }
    }

    /** A write into a closed space. The message is for logs only. */
    public static class ClosedSpaceWriteRefused extends IllegalStateException {

        private static final long serialVersionUID = 1L;

        private final UUID spaceId;

        public ClosedSpaceWriteRefused(UUID spaceId) {
            super("Space " + spaceId + " is closed: nothing in it can be changed");
            this.spaceId = spaceId;
        }

        public UUID spaceId() {
            return spaceId;
        }
    }
}
