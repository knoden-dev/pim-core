// The engine side of the app layer: the live module directory (from the application's PimModule
// beans), and the Messengers that answer a client's module directory request and relay its module
// actions to the module's own handler. Moved from upstream PIM's ui module so a server can serve
// the app layer without the desktop UI. Used by the desktop UI (Local mode) and by servers that
// desktop clients connect to; the headless edition doesn't depend on it.
plugins {
    `java-library`
}

dependencies {
    api(project(":events-apps"))
    implementation(project(":profile"))
    // No storage-core: the app usage ranking asks the storage module over the bus
    // (StorageMessage.RecordUsage/RankUsage), as every module does; a client using apps-runtime
    // (pim-ui's, the PIM Client) gets no storage or database layer through it.
    implementation("org.springframework:spring-context")
    implementation("org.slf4j:slf4j-api")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.mockito:mockito-junit-jupiter")
    testImplementation("org.springframework:spring-test")
}
