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
    implementation("org.slf4j:slf4j-api")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.mockito:mockito-junit-jupiter")
    testImplementation("org.springframework:spring-test")
}
