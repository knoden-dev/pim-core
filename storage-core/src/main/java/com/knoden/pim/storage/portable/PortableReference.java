package com.knoden.pim.storage.portable;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a plain field that holds the id of another row (a foreign key kept as a number, UUID or
 * string rather than a JPA association), so that moving a person's data to another PIM
 * ({@link TenantRowImporter}) can point it at that row's new id: numbered and generated ids are
 * given anew on import. Without it, the field would keep pointing at the old id, which on the new
 * PIM is nobody's row or someone else's.
 * <p>
 * Every app checks its entities with {@link PortableReferences#unmarked} in a test, so a new
 * reference field can't be forgotten.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface PortableReference {

    /** The entity whose id this field holds. */
    Class<?> value() default void.class;

    /**
     * The entity's name instead of its class, for an entity of another pimi that this one may not
     * depend on (Tasks pointing at a Plan). A name this installation doesn't have (that pimi isn't
     * installed) makes the reference one to rows that weren't in the file: cleared and reported.
     */
    String entity() default "";
}
