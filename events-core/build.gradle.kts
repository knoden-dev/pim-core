// The event bus's shared kernel for the headless edition: the base event-service types and the
// messages every core module exchanges. App-support types (context handlers, modules, forms, views,
// per-app records and messages) are deliberately absent; they belong to the UI/app editions.
// No AI dependency: the skills' generated DTOs live in ai-core, so anything that only needs the
// event bus (a desktop UI, an app) doesn't carry the AI stack.
plugins {
    `java-library`
}

dependencies {
    // The client-facing messages and their codec live in events-wire; everything here builds on them.
    api(project(":events-wire"))
    api("org.springframework:spring-context")
    implementation("org.slf4j:slf4j-api")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
}
