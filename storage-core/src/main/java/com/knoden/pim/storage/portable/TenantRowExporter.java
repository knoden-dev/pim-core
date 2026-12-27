package com.knoden.pim.storage.portable;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Writes every row one person owns, in every tenant-scoped table, as JSON lines: one file per
 * entity ({@code <Entity>.jsonl}, one object per row, keyed by field name) and {@code tables.json}
 * listing them with their row counts. Element collections (tags, phone numbers) go with their row.
 * The tenant and the version stay behind; ids go along so references between rows can be put back
 * together ({@link TenantRowImporter}). File locations inside the person's storage folder are
 * written relative to it ({@link PortableFileLocation}). A table marked {@link NotBackedUp} is left out.
 */
@Component
public class TenantRowExporter {

    private final EntityManager entityManager;
    private final ObjectMapper mapper = PortableRows.mapper();

    public TenantRowExporter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /**
     * Must run inside a transaction whose session was opened for {@code tenantId}.
     *
     * @param folder      an empty folder to write into
     * @param ownerFolder the person's storage folder, where file locations are made relative to
     * @return the number of rows written
     */
    public int exportAll(String tenantId, Path folder, Optional<Path> ownerFolder) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Export rows inside a transaction opened for their tenant");
        }
        Map<String, Integer> counts = new TreeMap<>();
        int total = 0;
        try {
            Files.createDirectories(folder);
            Session session = entityManager.unwrap(Session.class);
            Set<String> notBackedUp = session.doReturningWork(NotBackedUp::tables);
            for (PortableTable table : PortableTable.of(entityManager.getMetamodel())) {
                if (notBackedUp.contains(tableName(session, table))) {
                    continue;
                }
                int count = 0;
                try (BufferedWriter out = Files.newBufferedWriter(folder.resolve(table.name() + PortableRows.ROWS_SUFFIX),
                        StandardCharsets.UTF_8)) {
                    for (Object loaded : entityManager.createQuery("select e from " + table.name() + " e",
                            table.javaType()).getResultList()) {
                        Object row = Hibernate.unproxy(loaded);
                        if (!tenantId.equals(table.tenantOf(row))) {
                            throw new IllegalStateException("Refusing to export a " + table.name()
                                    + " row that belongs to another tenant");
                        }
                        out.write(mapper.writeValueAsString(toJson(table, row, ownerFolder)));
                        out.write('\n');
                        count++;
                    }
                }
                counts.put(table.name(), count);
                total += count;
            }
            PortableRows.writeTables(mapper, folder, counts);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return total;
    }

    private static String tableName(Session session, PortableTable table) {
        String name = session.getSessionFactory().unwrap(SessionFactoryImplementor.class).getMappingMetamodel()
                .getEntityDescriptor(table.javaType()).getMappedTableDetails().getTableName();
        return name.substring(name.lastIndexOf('.') + 1).replace("\"", "").toLowerCase(Locale.ROOT);
    }

    private ObjectNode toJson(PortableTable table, Object row, Optional<Path> ownerFolder) {
        ObjectNode node = mapper.createObjectNode();
        for (Map.Entry<String, Field> entry : table.fields().entrySet()) {
            Field field = entry.getValue();
            Object value = PortableTable.get(field, row);
            if (value instanceof String location && field.isAnnotationPresent(PortableFileLocation.class)) {
                value = PortableRows.portableLocation(location, ownerFolder);
            }
            if (value != null && table.associations().containsKey(field)) {
                value = entityManager.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(value);
            }
            if (value instanceof java.util.Collection<?> collection) {
                value = new java.util.ArrayList<>(collection); // a Hibernate collection, as a plain list
            }
            node.set(entry.getKey(), mapper.valueToTree(value));
        }
        return node;
    }
}
