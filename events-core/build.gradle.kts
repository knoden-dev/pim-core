// The event bus's shared kernel for the headless edition: the base event-service types and the
// messages every core module exchanges. App-support types (context handlers, modules, forms, views,
// per-app records and messages) are deliberately absent; they belong to the UI/app editions.
plugins {
    `java-library`
}

val aislDtoCompiler = configurations.create("aislDtoCompiler")

dependencies {
    // The client-facing messages and their codec live in events-wire; everything here builds on them.
    api(project(":events-wire"))
    // Generated DTOs implement aisl-runtime's SkillRefinementResponse.
    api("com.knoden.aisl:aisl-runtime:${providers.gradleProperty("aislVersion").get()}")
    api("org.springframework:spring-context")
    // The generated DTOs carry @NotNull on required schema fields.
    api("jakarta.validation:jakarta.validation-api")
    implementation("org.slf4j:slf4j-api")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    aislDtoCompiler("com.knoden.aisl:aisl-compiler:${providers.gradleProperty("aislVersion").get()}")
}

// Java records generated from the output_schema blocks of ai-core's .aisl skills, so the .aisl
// file stays the single source of truth for both the model's JSON contract and the Java type.
// (Read from ai-core's directory: the records must be here, below ai-core, for the events kernel.)
val aislSources = rootProject.layout.projectDirectory.dir("ai-core/src/main/aisl")
val generatedDtos = layout.buildDirectory.dir("generated/aisl-dto/java")

val generateAislDtos = tasks.register<JavaExec>("generateAislDtos") {
    group = "aisl"
    description = "Generates Java DTO records from .aisl output_schema blocks."
    classpath = aislDtoCompiler
    mainClass.set("com.knoden.aisl.compiler.AislDtoCompiler")
    args(aislSources.asFile.absolutePath, generatedDtos.get().asFile.absolutePath)
    inputs.dir(aislSources)
    outputs.dir(generatedDtos)
}

sourceSets {
    main {
        java.srcDir(generateAislDtos)
    }
}
