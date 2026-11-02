// The pimi loader: puts the active workspace's .pimi packages (apps built as plain jars) on the
// class path before Spring scans for beans, entities and repositories, then announces them. Ported
// from upstream PIM's workspaces module, with a SHA-256 allow-list every package must pass first.
// Optional, like the rest of the app layer: the headless edition never depends on it, and it does
// nothing until an application configures its folders (see WorkspaceProperties).
plugins {
    `java-library`
}

dependencies {
    // ModuleColorMessage, and the event bus the startup narration goes out on.
    api(project(":events-apps"))
    // EnvironmentPostProcessor, Binder, ApplicationStartedEvent, @ConfigurationProperties.
    implementation("org.springframework.boot:spring-boot")
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.slf4j:slf4j-api")
    // Each loaded pimi's own database migrations (PimiMigrations) run only in an application that
    // has Flyway and JPA itself; this module adds neither to anyone's class path.
    compileOnly("org.flywaydb:flyway-core")
    compileOnly("org.springframework.boot:spring-boot-jpa")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.mockito:mockito-junit-jupiter")
    testImplementation("org.springframework:spring-test")
    testImplementation("org.flywaydb:flyway-core")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa")
    testImplementation("com.h2database:h2")
}

// The release this jar belongs to, read by PimCoreVersion for the pimis' core-min/core-max checks.
val coreVersion = project.version.toString()
tasks.processResources {
    inputs.property("coreVersion", coreVersion)
    filesMatching("com/knoden/pim/workspaces/pim-core.properties") {
        expand("coreVersion" to coreVersion)
    }
}
