package com.knoden.pim.storage.portable;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.Query;
import jakarta.validation.ConstraintViolationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Reads rows written by {@link TenantRowExporter} into one person's own, empty, data.
 * <ul>
 *   <li>Every row is persisted as a new row of the person in this session's tenant: Hibernate stamps
 *   the tenant, and a tenant, version or row in the file never decides whose row it is. Rows are
 *   only ever inserted, never merged, so an id in the file can't reach an existing row.</li>
 *   <li>Generated ids are given anew; {@link PortableReference} fields are pointed at the new ids.
 *   A reference to a row that isn't in the file is cleared and reported.</li>
 *   <li>Timestamps that Hibernate or Spring set on insert get the exported values back.</li>
 *   <li>Each app's {@link PortableImportStep} runs last, for values built from ids.</li>
 *   <li>A table this PIM doesn't have, or a field its entity no longer has, is left out and reported
 *   ({@link Result#leftOut}); a row that isn't valid here stops the import.</li>
 * </ul>
 * Runs in the caller's transaction, so a failure leaves nothing behind.
 */
@Component
public class TenantRowImporter {

    private final EntityManager entityManager;
    private final ObjectProvider<PortableImportStep> steps;
    private final ObjectMapper mapper = PortableRows.mapper();

    public TenantRowImporter(EntityManager entityManager, ObjectProvider<PortableImportStep> steps) {
        this.entityManager = entityManager;
        this.steps = steps;
    }

    /**
     * @param rows    the number of rows read in
     * @param leftOut what was in the file but not read in, in words for the person
     */
    public record Result(int rows, List<String> leftOut) {
        public Result {
            leftOut = List.copyOf(leftOut);
        }
    }

    /** Whether {@code tenantId} (this session's) has no row in any tenant-scoped table. */
    public boolean isEmpty() {
        for (PortableTable table : PortableTable.of(entityManager.getMetamodel())) {
            Long count = entityManager.createQuery("select count(e) from " + table.name() + " e", Long.class).getSingleResult();
            if (count > 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Must run inside a transaction whose session was opened for {@code tenantId}, which must have
     * no rows yet.
     *
     * @param ownerFolder the person's storage folder here, for {@link PortableFileLocation} fields
     * @throws ImportRefused when the rows can't be read in; the caller's transaction must roll back
     */
    public Result importAll(String tenantId, Path folder, Optional<Path> ownerFolder) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Import rows inside a transaction opened for their tenant");
        }
        if (!isEmpty()) {
            throw new ImportRefused("This account already has data. Data can only be moved into an empty account.");
        }
        Set<String> leftOut = new LinkedHashSet<>();
        Map<Class<?>, Map<String, Object>> newIds = new HashMap<>();
        List<Stamp> stamps = new ArrayList<>();
        int total = 0;
        try {
            Map<String, Integer> listed = PortableRows.readTables(mapper, folder);
            List<PortableTable> tables = PortableTable.of(entityManager.getMetamodel());
            Set<String> known = new LinkedHashSet<>();
            tables.forEach(table -> known.add(table.name()));
            listed.keySet().stream().filter(name -> !known.contains(name))
                    .forEach(name -> leftOut.add("Data of " + name + ", which this PIM doesn't have"));
            try (Stream<Path> files = Files.list(folder)) {
                files.map(path -> path.getFileName().toString())
                        .filter(name -> name.endsWith(PortableRows.ROWS_SUFFIX))
                        .map(name -> name.substring(0, name.length() - PortableRows.ROWS_SUFFIX.length()))
                        .filter(name -> !listed.containsKey(name))
                        .forEach(name -> {
                            throw new ImportRefused("This file is damaged or incomplete.");
                        });
            }
            Map<Class<?>, PortableTable> byType = new HashMap<>();
            tables.forEach(table -> byType.put(table.javaType(), table));
            for (PortableTable table : tables) {
                Path file = folder.resolve(table.name() + PortableRows.ROWS_SUFFIX);
                if (!listed.containsKey(table.name()) || !Files.isRegularFile(file)) {
                    continue;
                }
                int count = importTable(table, file, ownerFolder, byType, newIds, stamps, leftOut);
                if (count != listed.get(table.name())) {
                    throw new ImportRefused("This file is damaged or incomplete.");
                }
                total += count;
            }
            entityManager.flush();
            for (Stamp stamp : stamps) {
                stamp.restore(entityManager);
            }
            entityManager.flush();
            entityManager.clear();
            PortableImportStep.MovedIds moved = (entity, oldId) ->
                    Optional.ofNullable(newIds.getOrDefault(entity, Map.of()).get(String.valueOf(oldId)));
            steps.orderedStream().forEach(step -> step.afterRowsImported(moved));
            entityManager.flush();
            entityManager.clear();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (ConstraintViolationException | PersistenceException e) {
            throw new ImportRefused("Some of the data in this file doesn't fit this PIM.", e);
        }
        return new Result(total, new ArrayList<>(leftOut));
    }

    private int importTable(PortableTable table, Path file, Optional<Path> ownerFolder, Map<Class<?>, PortableTable> byType,
                            Map<Class<?>, Map<String, Object>> newIds, List<Stamp> stamps, Set<String> leftOut)
            throws IOException {
        Map<String, Object> ids = newIds.computeIfAbsent(table.javaType(), type -> new HashMap<>());
        List<Runnable> selfReferences = new ArrayList<>();
        int count = 0;
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            for (String line; (line = in.readLine()) != null; ) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode node = parse(line);
                Object row = newRow(table);
                Object oldId = null;
                Map<Field, Object> stampValues = new HashMap<>();
                for (Map.Entry<String, JsonNode> property : node.properties()) {
                    Field field = table.fields().get(property.getKey());
                    if (field == null && table.leftBehind(property.getKey())) {
                        continue; // whose row it is, and its version, are decided here
                    }
                    if (field == null) {
                        leftOut.add("The " + property.getKey() + " of " + table.name() + ", which this PIM doesn't keep");
                        continue;
                    }
                    Class<?> target = table.referenceTarget(field);
                    boolean linked = table.associations().containsKey(field);
                    Object value;
                    if (linked) {
                        PortableTable targetTable = byType.get(target);
                        if (targetTable == null || targetTable.ids().size() != 1) {
                            throw new IllegalStateException(table.name() + "." + field.getName() + " links to an entity that can't be moved");
                        }
                        value = convert(property.getValue(), targetTable.ids().getFirst(), table);
                    } else {
                        value = convert(property.getValue(), field, table);
                    }
                    if (table.ids().contains(field) && table.ids().size() == 1) {
                        oldId = value;
                        if (table.generatedId()) {
                            continue;
                        }
                    }
                    if (target != null && value != null) {
                        Object old = value;
                        if (target == table.javaType()) {
                            selfReferences.add(() -> PortableTable.set(field, row,
                                    resolved(table, field, target, linked, ids, old, leftOut)));
                            value = null;
                        } else {
                            value = resolved(table, field, target, linked, newIds.getOrDefault(target, Map.of()), old, leftOut);
                        }
                    }
                    if (value instanceof String location && field.isAnnotationPresent(PortableFileLocation.class)) {
                        value = PortableRows.localLocation(location, ownerFolder).orElseThrow(
                                () -> new ImportRefused("This file is damaged or incomplete."));
                    }
                    if (table.stamped().contains(field)) {
                        stampValues.put(field, value);
                    }
                    if (value == null && field.getType().isPrimitive()) {
                        continue;
                    }
                    PortableTable.set(field, row, value);
                }
                if (table.generatedId()) {
                    PortableTable.set(table.ids().getFirst(), row, null);
                }
                entityManager.persist(row);
                if (table.ids().size() == 1) {
                    if (table.generatedId()) {
                        entityManager.flush(); // so an identity column has given the id
                    }
                    Object newId = PortableTable.get(table.ids().getFirst(), row);
                    if (oldId != null && ids.putIfAbsent(String.valueOf(oldId), newId) != null) {
                        throw new ImportRefused("This file is damaged or incomplete.");
                    }
                }
                if (!stampValues.isEmpty()) {
                    stamps.add(new Stamp(table, row, stampValues));
                }
                count++;
            }
        }
        selfReferences.forEach(Runnable::run);
        return count;
    }

    /**
     * What {@code field} holds on this PIM for the row that had id {@code old} in the file: its new
     * id (as the field's type), or a reference to it for a JPA link. Only rows read in from this same
     * file count, so nothing can be pointed at a row that was already here. Null, and reported, if
     * that row wasn't in the file.
     */
    private Object resolved(PortableTable table, Field field, Class<?> target, boolean linked, Map<String, Object> ids,
                            Object old, Set<String> leftOut) {
        Object id = ids.get(String.valueOf(old));
        if (id == null) {
            String targetName = target == PortableTable.Missing.class
                    ? field.getAnnotation(PortableReference.class).entity() : target.getSimpleName();
            leftOut.add("Links from " + table.name() + " to " + targetName + " entries that weren't in the file");
            return null;
        }
        if (linked) {
            return entityManager.getReference(target, id);
        }
        Class<?> type = field.getType();
        if (type == String.class) {
            return id.toString();
        }
        if (type == UUID.class && !(id instanceof UUID)) {
            return UUID.fromString(id.toString());
        }
        if ((type == Long.class || type == long.class) && id instanceof Number number) {
            return number.longValue();
        }
        if ((type == Integer.class || type == int.class) && id instanceof Number number) {
            return number.intValue();
        }
        return id;
    }

    private JsonNode parse(String line) {
        try {
            JsonNode node = mapper.readTree(line);
            if (node == null || !node.isObject()) {
                throw new ImportRefused("This file is damaged or incomplete.");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new ImportRefused("This file is damaged or incomplete.");
        }
    }

    private Object convert(JsonNode value, Field field, PortableTable table) {
        try {
            return mapper.convertValue(value, mapper.constructType(field.getGenericType()));
        } catch (IllegalArgumentException e) {
            throw new ImportRefused("Some of the " + table.name() + " data in this file doesn't fit this PIM.");
        }
    }

    private static Object newRow(PortableTable table) {
        try {
            Constructor<?> constructor = table.javaType().getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(table.name() + " has no constructor without arguments", e);
        }
    }

    /** Timestamps to put back once a row is in: a bulk update sets them without Hibernate's generators. */
    private record Stamp(PortableTable table, Object row, Map<Field, Object> values) {

        void restore(EntityManager entityManager) {
            StringBuilder jpql = new StringBuilder("update ").append(table.name()).append(" e set ");
            List<Field> fields = new ArrayList<>(values.keySet());
            for (int i = 0; i < fields.size(); i++) {
                jpql.append(i == 0 ? "" : ", ").append("e.").append(fields.get(i).getName()).append(" = :v").append(i);
            }
            jpql.append(" where ");
            for (int i = 0; i < table.ids().size(); i++) {
                jpql.append(i == 0 ? "" : " and ").append("e.").append(table.ids().get(i).getName()).append(" = :id").append(i);
            }
            Query update = entityManager.createQuery(jpql.toString());
            for (int i = 0; i < fields.size(); i++) {
                update.setParameter("v" + i, values.get(fields.get(i)));
            }
            for (int i = 0; i < table.ids().size(); i++) {
                update.setParameter("id" + i, PortableTable.get(table.ids().get(i), row));
            }
            if (update.executeUpdate() != 1) {
                throw new IllegalStateException("A " + table.name() + " row moved in could not be found again");
            }
        }
    }
}
