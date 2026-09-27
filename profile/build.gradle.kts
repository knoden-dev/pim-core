plugins {
    `java-library`
}

// Deliberately dependency-free beyond Spring's core container: profile is resolved once before
// Spring starts, and storage/ai/server depend on it, never the other way around.
dependencies {
    implementation("org.springframework:spring-context")
}
