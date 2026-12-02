package com.knoden.pim.storage.portable;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a string field holding where a file is on this machine (an absolute path, as
 * {@code FileStorage.keep} and {@code locate} give it). Moving a person's data rewrites a path inside
 * their storage folder to the same file in their folder on the new PIM. A path outside it (a file
 * PIM Desktop only refers to where it lies) moves unchanged, and the file itself does not move.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface PortableFileLocation {
}
