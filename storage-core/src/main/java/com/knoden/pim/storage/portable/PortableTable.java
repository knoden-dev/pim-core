package com.knoden.pim.storage.portable;

import jakarta.persistence.GeneratedValue;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Version;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.Metamodel;
import org.hibernate.annotations.TenantId;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * One tenant-scoped entity as moving a person's data sees it: its persistent fields by name, which
 * of them is the tenant, the version, the id (and whether the id is generated, so given anew on
 * import), references to other rows ({@link PortableReference}), file locations
 * ({@link PortableFileLocation}) and timestamps Hibernate or Spring would overwrite on insert.
 * Found from the JPA metamodel, like {@code TenantRowPurger}'s tables, so every app and pimi is
 * covered without a list.
 */
public final class PortableTable {

    private static final Set<String> STAMPED = Set.of("CreationTimestamp", "UpdateTimestamp", "CreatedDate",
            "LastModifiedDate", "CurrentTimestamp");

    private final String name;
    private final Class<?> javaType;
    private final Field tenant;
    private final List<Field> ids;
    private final boolean generatedId;
    private final Map<String, Field> fields;
    private final List<Field> stamped;
    private final Map<Field, Class<?>> associations;
    private final Set<String> leftBehind;
    private Map<String, Class<?>> entitiesByName = Map.of();

    private PortableTable(EntityType<?> type, Field tenant) {
        this.name = type.getName();
        this.javaType = type.getJavaType();
        this.tenant = tenant;
        Map<String, Field> byName = new LinkedHashMap<>();
        List<Field> idFields = new ArrayList<>();
        List<Field> stampedFields = new ArrayList<>();
        Map<Field, Class<?>> links = new LinkedHashMap<>();
        Set<String> behind = new java.util.HashSet<>();
        for (Attribute<?, ?> attribute : type.getAttributes()) {
            Field field = field(javaType, attribute.getName())
                    .orElseThrow(() -> new IllegalStateException("No field for " + name + "." + attribute.getName()));
            if (field.equals(tenant) || field.isAnnotationPresent(Version.class)) {
                behind.add(attribute.getName());
                continue;
            }
            if (attribute.isAssociation()) {
                if (attribute.isCollection()) {
                    OneToMany oneToMany = field.getAnnotation(OneToMany.class);
                    if (oneToMany != null && !oneToMany.mappedBy().isEmpty()) {
                        continue; // the other side holds the link and moves with its own rows
                    }
                    throw new IllegalStateException(name + "." + attribute.getName()
                            + ": only links held on one row (@ManyToOne, @OneToOne) can be moved");
                }
                links.put(field, attribute.getJavaType());
            }
            byName.put(attribute.getName(), field);
            if (stamped(field)) {
                stampedFields.add(field);
            }
        }
        if (type.hasSingleIdAttribute()) {
            idFields.add(field(javaType, type.getId(type.getIdType().getJavaType()).getName()).orElseThrow());
        } else {
            type.getIdClassAttributes().forEach(attribute -> idFields.add(field(javaType, attribute.getName()).orElseThrow()));
        }
        this.ids = List.copyOf(idFields);
        this.generatedId = ids.size() == 1 && ids.getFirst().isAnnotationPresent(GeneratedValue.class);
        this.fields = Collections.unmodifiableMap(byName);
        this.stamped = List.copyOf(stampedFields);
        this.associations = Collections.unmodifiableMap(links);
        this.leftBehind = Set.copyOf(behind);
    }

    /** The tenant and version fields: never moved, and ignored if a file has them. */
    public boolean leftBehind(String fieldName) {
        return leftBehind.contains(fieldName);
    }

    /** Every tenant-scoped entity, those that others refer to before those referring to them. */
    public static List<PortableTable> of(Metamodel metamodel) {
        List<PortableTable> remaining = new ArrayList<>();
        for (EntityType<?> type : metamodel.getEntities()) {
            tenantField(type.getJavaType()).ifPresent(tenant -> remaining.add(new PortableTable(type, tenant)));
        }
        remaining.sort(java.util.Comparator.comparing(PortableTable::name));
        Map<String, Class<?>> names = new java.util.HashMap<>();
        metamodel.getEntities().forEach(type -> names.put(type.getName(), type.getJavaType()));
        for (PortableTable table : remaining) {
            table.entitiesByName = Map.copyOf(names);
            table.checkReferences();
        }
        List<PortableTable> ordered = new ArrayList<>();
        while (!remaining.isEmpty()) {
            PortableTable next = remaining.stream()
                    .filter(candidate -> candidate.referencedTypes().stream().noneMatch(target -> target != candidate.javaType
                            && remaining.stream().anyMatch(other -> other.javaType == target)))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Tenant tables refer to each other in a cycle: "
                            + remaining.stream().map(PortableTable::name).toList()));
            remaining.remove(next);
            ordered.add(next);
        }
        return ordered;
    }

    public String name() {
        return name;
    }

    public Class<?> javaType() {
        return javaType;
    }

    /** Persistent fields by name: everything moved, the id included; not the tenant or the version. */
    public Map<String, Field> fields() {
        return fields;
    }

    public List<Field> ids() {
        return ids;
    }

    /** Whether the database or Hibernate gives the id, so import gives each row a new one. */
    public boolean generatedId() {
        return generatedId;
    }

    /** Fields set on insert by Hibernate or Spring, put back to the exported values afterwards. */
    public List<Field> stamped() {
        return stamped;
    }

    public Object tenantOf(Object row) {
        return get(tenant, row);
    }

    /** JPA links held on this row ({@code @ManyToOne}, {@code @OneToOne}), with the entity each points at. */
    public Map<Field, Class<?>> associations() {
        return associations;
    }

    /** The entity whose id {@code field} holds, as a JPA link or a {@link PortableReference}; null if neither. */
    public Class<?> referenceTarget(Field field) {
        Class<?> linked = associations.get(field);
        if (linked != null) {
            return linked;
        }
        PortableReference reference = field.getAnnotation(PortableReference.class);
        if (reference == null) {
            return null;
        }
        if (reference.value() != void.class) {
            return reference.value();
        }
        return entitiesByName.getOrDefault(reference.entity(), Missing.class);
    }

    /** The target of a reference by name to an entity this installation doesn't have. */
    static final class Missing {
        private Missing() {
        }
    }

    private void checkReferences() {
        for (Map.Entry<String, Field> entry : fields.entrySet()) {
            PortableReference reference = entry.getValue().getAnnotation(PortableReference.class);
            if (reference != null && (reference.value() == void.class) == reference.entity().isEmpty()) {
                throw new IllegalStateException(name + "." + entry.getKey()
                        + ": @PortableReference needs either the entity's class or its name");
            }
        }
    }

    List<Class<?>> referencedTypes() {
        return fields.values().stream().<Class<?>>map(this::referenceTarget).filter(java.util.Objects::nonNull).toList();
    }

    static Object get(Field field, Object row) {
        try {
            return field.get(row);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    static void set(Field field, Object row, Object value) {
        try {
            field.set(row, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean stamped(Field field) {
        for (Annotation annotation : field.getAnnotations()) {
            if (STAMPED.contains(annotation.annotationType().getSimpleName())) {
                return true;
            }
        }
        return false;
    }

    static Optional<Field> tenantField(Class<?> type) {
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

    private static Optional<Field> field(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                if (!Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    return Optional.of(field);
                }
            } catch (NoSuchFieldException e) {
                // look in the superclass
            }
        }
        return Optional.empty();
    }
}
