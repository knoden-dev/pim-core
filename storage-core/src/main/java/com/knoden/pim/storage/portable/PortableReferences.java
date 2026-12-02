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

    private static boolean looksLikeReference(String name, Field field) {
        return name.endsWith("Id") && name.length() > 2 && ID_TYPES.contains(field.getType());
    }
}
