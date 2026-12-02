// Credentials, password hashing, symmetric crypto and the key store. Part of the shared kernel:
// other modules may depend on it directly.
plugins {
    `java-library`
}

dependencies {
    api(project(":events-core"))
    implementation("org.springframework.security:spring-security-core")
    implementation("org.springframework.security:spring-security-crypto")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework:spring-tx")
    // The manifest and secrets a person's export carries (portable.BasePersonalDataMover).
    implementation("com.fasterxml.jackson.core:jackson-databind")
    compileOnly("org.jspecify:jspecify")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.mockito:mockito-junit-jupiter")
    testCompileOnly("org.jspecify:jspecify")
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
}
