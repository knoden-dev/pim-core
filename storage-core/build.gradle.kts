// Tenant-scoped persistence, reached over the bus (StorageMessage): the StorageData key/value store,
// AI conversation records and files. Pimis bring their own tables (pim-core PimiMigrations). IPFS and
// cloud storage stay out: they would reach outside the network.
plugins {
    `java-library`
}

dependencies {
    api(project(":events-core"))
    implementation(project(":profile"))
    implementation(project(":security"))
    api("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework:spring-tx")
    // @NotBlank/@NotNull on the storage contract.
    implementation("jakarta.validation:jakarta.validation-api")
    implementation("com.fasterxml.jackson.core:jackson-databind")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")
    // storage-core ships only the PostgreSQL driver; H2 here is for tests. A single-user edition
    // brings its own embedded H2 (pim-desktop's desktop-storage), without the H2 console.
    runtimeOnly("org.postgresql:postgresql")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-data-jpa-test")
    testImplementation("org.mockito:mockito-junit-jupiter")
    testRuntimeOnly("com.h2database:h2")
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
}
