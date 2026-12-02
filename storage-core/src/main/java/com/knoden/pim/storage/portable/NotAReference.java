package com.knoden.pim.storage.portable;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a field whose name looks like a reference ({@code ...Id}) but that holds no row id of this
 * PIM: an id from outside (a mail's Message-ID, a chat network's user id), or a business key that
 * moves unchanged. {@link PortableReferences#unmarked} then leaves it alone.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface NotAReference {
}
