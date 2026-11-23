package com.knoden.pim.apps.usage;

import org.springframework.util.ClassUtils;

/**
 * Whether pim-storage-core is on the class path, i.e. whether anything answers storage's usage
 * commands. apps-runtime doesn't depend on it: a client (pim-ui's, the PIM Client) uses
 * apps-runtime without storage, and must not get it, or a database layer, through this. Read from
 * the class path by name, without loading the class.
 */
final class StoragePresent {

    static final String STORAGE_SERVICE = "com.knoden.pim.storage.StorageService";

    private StoragePresent() {
    }

    static boolean onClassPath(ClassLoader classLoader) {
        return ClassUtils.isPresent(STORAGE_SERVICE, classLoader);
    }
}
