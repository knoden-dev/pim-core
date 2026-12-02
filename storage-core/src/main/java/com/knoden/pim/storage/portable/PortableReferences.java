package com.knoden.pim.storage.portable;

import jakarta.persistence.metamodel.Metamodel;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * For each app's own test: the fields that look like references to other rows ({@code ...Id}, a
 * number, UUID or string) but are marked neither {@link PortableReference} nor
 * {@link NotAReference}. Moving a person's data would leave such a field pointing at an old id, so
 * every app asserts this list is empty for its entities.
 */
public final class PortableReferences {

    private static final Set<Class<?>> ID_TYPES = Set.of(Long.class, long.class, Integer.class, int.class, UUID.class, String.class);

    private PortableReferences() {
    }

    /** {@code Entity.field} for each unmarked reference-like field of the tenant-scoped entities. */
    public static List<String> unmarked(Metamodel metamodel) {
        List<String> unmarked = new ArrayList<>();
        for (PortableTable table : PortableTable.of(metamodel)) {
            table.fields().forEach((name, field) -> {
                if (looksLikeReference(name, field) && !table.ids().contains(field)
                        && !field.isAnnotationPresent(PortableReference.class)
                        && !field.isAnnotationPresent(NotAReference.class)) {
                    unmarked.add(table.name() + "." + name);
                }
            });
        }
        return unmarked;
    }

    /**
     * The same check without a running JPA: every {@code @Entity} with a {@code @TenantId} found under
     * {@code basePackage} on the class path, by its fields. For an app's plain unit test.
     */
    public static List<String> unmarkedInPackage(String basePackage) {
        var scanner = new org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new org.springframework.core.type.filter.AnnotationTypeFilter(jakarta.persistence.Entity.class));
        List<String> unmarked = new ArrayList<>();
        List<String> found = new ArrayList<>();
        for (var candidate : scanner.findCandidateComponents(basePackage)) {
            found.add(candidate.getBeanClassName());
        }
        if (found.isEmpty()) {
            throw new IllegalArgumentException("No entities under " + basePackage);
        }
        for (String className : found.stream().sorted().toList()) {
            Class<?> type;
            try {
                type = Class.forName(className, false, PortableReferences.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
            if (PortableTable.tenantField(type).isEmpty()) {
                continue;
            }
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                            || field.isAnnotationPresent(jakarta.persistence.Transient.class)
                            || field.isAnnotationPresent(jakarta.persistence.Id.class)
                            || field.isAnnotationPresent(org.hibernate.annotations.TenantId.class)) {
                        continue;
                    }
                    if (looksLikeReference(field.getName(), field)
                            && !field.isAnnotationPresent(PortableReference.class)
                            && !field.isAnnotationPresent(NotAReference.class)) {
                        unmarked.add(type.getSimpleName() + "." + field.getName());
                    }
                }
            }
        }
        return unmarked;
    }

    private static boolean looksLikeReference(String name, Field field) {
        return name.endsWith("Id") && name.length() > 2 && ID_TYPES.contains(field.getType());
    }
}
