package com.knoden.pim.gradle;

import java.util.List;
import java.util.regex.Pattern;

/** pim-core's loader rules for a {@code .pimi}, as the build checks them before the loader does. */
final class PimiRules {

    /** What every application loading pimis provides; a pimi compiles against these and never bundles them. */
    static final List<String> PROVIDED_BY_THE_APPLICATION = List.of(
            "com.knoden", "org.springframework", "jakarta", "org.hibernate", "org.hibernate.orm", "org.slf4j",
            "ch.qos.logback", "org.apache.logging.log4j", "com.fasterxml.jackson", "tools.jackson", "io.netty",
            "io.micrometer", "org.projectlombok", "org.jspecify", "org.flywaydb");
    static final Pattern NATIVE_CODE = Pattern.compile(".*\\.(so(\\.\\d+)*|dll|dylib|jnilib)$");
    static final Pattern JAR_SIGNATURE = Pattern.compile("META-INF/[^/]+\\.(SF|DSA|RSA|EC)$");
    /**
     * Annotations the editions' bean and entity scans (all of com.knoden.pim) pick up, as they appear
     * in a class file: a bundled class carrying one would join the application.
     */
    static final List<String> SCANNED_ANNOTATIONS = List.of(
            "Lorg/springframework/stereotype/", "Lorg/springframework/context/annotation/Configuration;",
            "Lorg/springframework/boot/autoconfigure/", "Ljakarta/persistence/Entity;", "Ljakarta/persistence/Embeddable;",
            "Ljakarta/persistence/MappedSuperclass;", "Ljakarta/persistence/Converter;", "Ljakarta/inject/Named;",
            "Ljakarta/annotation/ManagedBean;");
    /** The most PIM downloads for one pimi: HttpCatalogSource.MAX_PIMI_BYTES in pim-apps' apps-page. */
    static final long MAX_PIMI_BYTES = 64L << 20;
    /** A version bound pim-core accepts in pimi.properties (PimiVersions.isBound). */
    static final Pattern BOUND = Pattern.compile("^\\d{1,9}(?:\\.\\d{1,9}){0,2}$");

    private PimiRules() {
    }

    static boolean provided(String group) {
        return PROVIDED_BY_THE_APPLICATION.stream().anyMatch(it -> group.equals(it) || group.startsWith(it + "."));
    }
}
