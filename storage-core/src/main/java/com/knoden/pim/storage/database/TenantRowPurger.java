package com.knoden.pim.storage.database;

import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.Metamodel;
import com.knoden.pim.storage.portable.PortableReference;
import org.hibernate.Hibernate;
import org.hibernate.annotations.TenantId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Deletes every row one tenant owns in every tenant-scoped table: a household's when it is deleted,
 * a person's when their account is. The tables are found from the JPA metamodel rather than listed
 * by hand, so an app or pimi that starts storing data later is covered without anyone remembering to
 * add it here. Tables without a {@code @TenantId} (membership tables, shared caches) are never touched.
 * <p>
 * Rows are loaded and removed one by one through the {@link EntityManager} rather than with a bulk
 * {@code DELETE}: a bulk statement skips cascades and {@code @ElementCollection} tables, which would
 * either fail on a foreign key or leave orphaned child rows behind. Entities that other entities
 * point at go last. Each row's tenant is checked before it's removed - Hibernate already filters by
 * tenant, but this is a destructive operation, so a row from anywhere else aborts the whole purge
 * instead of being deleted.
 */
@Component
public class TenantRowPurger {

    private final EntityManager entityManager;

    public TenantRowPurger(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /**
     * Removes every row of {@code tenantId}. Must run inside a transaction whose session was opened
     * for that tenant (Hibernate fixes the tenant when the session opens).
     *
     * @return the number of rows removed
     */
    public int removeAll(String tenantId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Purge rows inside a transaction opened for their tenant");
        }
        int removed = 0;
        for (TenantTable table : deletionOrder(entityManager.getMetamodel())) {
            for (Object loaded : entityManager.createQuery("select e from " + table.entityName() + " e",
                    table.javaType()).getResultList()) {
                // A row an earlier table pointed at comes back as that reference's lazy proxy,
                // whose own fields are empty - the check below must read the real entity.
                Object row = Hibernate.unproxy(loaded);
                if (!tenantId.equals(table.tenantOf(row))) {
                    throw new IllegalStateException("Refusing to purge a " + table.entityName()
                            + " row that belongs to another tenant");
                }
                entityManager.remove(row);
                removed++;
            }
        }
        entityManager.flush();
        return removed;
    }

    /** Every tenant-scoped entity, ordered so nothing is removed while another table still points at
     * it. A reference cycle can't be ordered safely, so it fails instead. */
    public static List<TenantTable> deletionOrder(Metamodel metamodel) {
        List<EntityType<?>> remaining = new ArrayList<>(metamodel.getEntities().stream()
                .filter(type -> tenantField(type.getJavaType()).isPresent())
                .toList());
        List<TenantTable> ordered = new ArrayList<>();
        while (!remaining.isEmpty()) {
            EntityType<?> next = remaining.stream()
                    .filter(candidate -> remaining.stream().noneMatch(other -> other != candidate
                            && references(other, candidate.getJavaType())))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Tenant tables reference each other in a cycle: "
                            + remaining.stream().map(EntityType::getName).toList()));
            remaining.remove(next);
            ordered.add(new TenantTable(next.getName(), next.getJavaType(), tenantField(next.getJavaType()).orElseThrow()));
        }
        return ordered;
    }

    /**
     * Whether {@code from} points at {@code to}: by a JPA link, or by a plain id field marked
     * {@link PortableReference} (Mail's done-marks name their account by id, and the database
     * removes them with it, so they must go first or their own delete finds nothing).
     */
    private static boolean references(EntityType<?> from, Class<?> to) {
        if (from.getSingularAttributes().stream()
                .filter(Attribute::isAssociation)
                .anyMatch(attribute -> attribute.getJavaType().equals(to))) {
            return true;
        }
        for (Class<?> c = from.getJavaType(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                PortableReference reference = field.getAnnotation(PortableReference.class);
                if (reference != null && (reference.value().equals(to)
                        || (!reference.entity().isEmpty() && reference.entity().equals(entityName(to))))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String entityName(Class<?> type) {
        jakarta.persistence.Entity entity = type.getAnnotation(jakarta.persistence.Entity.class);
        return entity == null || entity.name().isEmpty() ? type.getSimpleName() : entity.name();
    }

    private static Optional<Field> tenantField(Class<?> type) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (field.isAnnotationPresent(TenantId.class)) {
                    field.setAccessible(true);
                    return Optional.of(field);
                }
            }
        }
        return Optional.empty();
    }

    public record TenantTable(String entityName, Class<?> javaType, Field tenantField) {
        Object tenantOf(Object row) {
            try {
                return tenantField.get(row);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
