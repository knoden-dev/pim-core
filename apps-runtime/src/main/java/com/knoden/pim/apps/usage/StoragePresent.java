package com.knoden.pim.apps.usage;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.ClassUtils;

/**
 * Whether pim-storage-core is on the class path. apps-runtime only compiles against it: a client
 * (pim-ui's, the PIM Client) uses apps-runtime without storage, and must not get it, or a database
 * layer, through this. Read from the class path, without loading the class it guards.
 */
public class StoragePresent implements Condition {

    static final String STORAGE_SERVICE = "com.knoden.pim.storage.StorageService";

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return ClassUtils.isPresent(STORAGE_SERVICE, context.getClassLoader());
    }
}
