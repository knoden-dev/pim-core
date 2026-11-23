package com.knoden.pim.storage.household;

import com.knoden.pim.profile.TenantScope;
import com.knoden.pim.storage.file.FileStorage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.Metamodel;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.hibernate.annotations.TenantId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Deletes everything a household shared: its rows in every tenant-scoped table - found from the JPA
 * metamodel rather than listed by hand, so an app or pimi that starts storing household data later
 * is covered without anyone remembering to add it here - and its files ({@link FileStorage}). Tables
 * without a {@code @TenantId} (the membership tables themselves, shared caches) are never touched.
 * <p>
 * Rows are loaded and removed one by one through the {@link EntityManager} rather than with a bulk
 * {@code DELETE}: a bulk statement skips cascades and {@code @ElementCollection} tables, which would
 * either fail on a foreign key or leave orphaned child rows behind. Entities that other entities
 * point at go last. Each row's tenant is checked before it's removed - Hibernate already filters by
 * tenant inside the scope, but this is a destructive operation, so a row from anywhere else aborts
 * the whole purge instead of being deleted.
 */
@Slf4j
@Component
class HouseholdDataPurger {

    private final EntityManager entityManager;
    private final TransactionTemplate transactions;
    private final HouseholdTenantScope householdScope;
    private final FileStorage files;

    HouseholdDataPurger(EntityManager entityManager, PlatformTransactionManager transactionManager,
                        HouseholdTenantScope householdScope, FileStorage files) {
        this.entityManager = entityManager;
        this.transactions = new TransactionTemplate(transactionManager);
        this.householdScope = householdScope;
        this.files = files;
    }

    /** Must be called by a member (the scope checks), before the membership rows go. */
    int purge(UUID householdId) {
        String tenantId = TenantScope.householdTenantId(householdId);
        List<TenantTable> tables = deletionOrder(entityManager.getMetamodel());
        Integer rows = householdScope.callAs(householdId,
                () -> transactions.execute(status -> removeAll(tables, tenantId)));
        // After the rows, outside their transaction: files can't roll back, so they go once the
        // database is done. A failure here leaves the household sealed, and leaving again retries.
        int fileCount = householdScope.callAs(householdId, files::deleteHouseholdFiles);
        int removed = (rows == null ? 0 : rows) + fileCount;
        log.info("Purged {} rows and {} files shared in household {}", rows, fileCount, householdId);
        return removed;
    }

    private int removeAll(List<TenantTable> tables, String tenantId) {
        int removed = 0;
        for (TenantTable table : tables) {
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
    static List<TenantTable> deletionOrder(Metamodel metamodel) {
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

    private static boolean references(EntityType<?> from, Class<?> to) {
        return from.getSingularAttributes().stream()
                .filter(Attribute::isAssociation)
                .anyMatch(attribute -> attribute.getJavaType().equals(to));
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

    record TenantTable(String entityName, Class<?> javaType, Field tenantField) {
        Object tenantOf(Object row) {
            try {
                return tenantField.get(row);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
