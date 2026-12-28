// The AI module's headless core: orchestration, conversation store, skills, prompts, RAG and the
// pgvector-backed memory. It ships no domain tools; later editions contribute ToolCallbackProvider
// beans from their own modules. Nothing here reaches outside the network except the configured
// Ollama endpoint.
plugins {
    `java-library`
}

val springAiVersion = providers.gradleProperty("springAiVersion").get()
val aislVersion = providers.gradleProperty("aislVersion").get()

// Build-time only: the AISL compiler (from aisl-core) turns the skills in src/main/aisl into the
// skill classes @EnableAislSkills registers. Never on the application's runtime class path.
val aislCompiler = configurations.create("aislCompiler")
val aislDtoCompiler = configurations.create("aislDtoCompiler")

dependencies {
    aislCompiler("com.knoden.aisl:aisl-compiler:$aislVersion")
    aislDtoCompiler("com.knoden.aisl:aisl-compiler:$aislVersion")
    // The build-time compiler doesn't get Spring Boot's BOM: the Jackson and Netty that carries, as
    // the compiler's own have known vulnerabilities.
    listOf(aislCompiler, aislDtoCompiler).forEach {
        it(platform("tools.jackson:jackson-bom:3.1.9"))
        it(platform("io.netty:netty-bom:4.2.22.Final"))
    }
    // The AISL runtime: skill classes and the generated DTOs (which implement its
    // SkillRefinementResponse and carry @NotNull on required schema fields).
    api("com.knoden.aisl:aisl-runtime:$aislVersion")
    api("jakarta.validation:jakarta.validation-api")

    api(project(":events-core"))
    implementation(project(":profile"))
    implementation(platform("org.springframework.ai:spring-ai-bom:$springAiVersion"))
    implementation("org.springframework.boot:spring-boot-starter")
    // AislSkillAdapter validates every parsed model response against the DTO's constraints.
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.ai:spring-ai-starter-model-ollama")
    implementation("org.springframework.ai:spring-ai-starter-vector-store-pgvector")
    implementation("org.springframework.ai:spring-ai-vector-store-advisor")
    implementation("org.springframework.ai:spring-ai-rag")
    // Opt-in only (pim.ai.backend.type=REMOTE): an OpenAI-compatible endpoint such as an internal
    // vLLM server. Nothing is called unless an operator configures it.
    implementation("org.springframework.ai:spring-ai-openai")
    implementation("com.fasterxml.jackson.core:jackson-databind")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.mockito:mockito-junit-jupiter")
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
}

// This edition's skills (ConversationSkill, FactFinderSkill), compiled into classes on this
// module's output. events-core generates their DTO records from the same files.
val aislSources = layout.projectDirectory.dir("src/main/aisl")
val compiledSkills = layout.buildDirectory.dir("generated/aisl/classes")

val compileAislSkills = tasks.register<JavaExec>("compileAislSkills") {
    group = "aisl"
    description = "Compiles the .aisl skill definitions into skill classes."
    classpath = aislCompiler
    mainClass.set("com.knoden.aisl.compiler.AislCompiler")
    args(aislSources.asFile.absolutePath, compiledSkills.get().asFile.absolutePath)
    inputs.dir(aislSources)
    outputs.dir(compiledSkills)
}

sourceSets {
    main {
        output.dir(mapOf("builtBy" to compileAislSkills), compiledSkills)
    }
}

// Java records generated from the skills' output_schema blocks (e.g. ConversationResponse), so the
// .aisl file stays the single source of truth for both the model's JSON contract and the Java type.
// Generated here, next to the skills that use them, not in events-core.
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

// SortingQuestionsRun (tag "live") needs Ollama, so a normal build skips it; sortingQuestions runs
// only it. -PaiModel picks the model, -PaiOllama another Ollama server (http://host:port).
tasks.named<Test>("test") {
    useJUnitPlatform { excludeTags("live") }
}

tasks.register<Test>("sortingQuestions") {
    description = "Sorts the labeled questions in routing/sorting-questions.tsv; see SortingQuestionsRun."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("live") }
    outputs.upToDateWhen { false }
    testLogging { showStandardStreams = true }
    providers.gradleProperty("aiModel").orNull?.let { systemProperty("pim.sorting.model", it) }
    providers.gradleProperty("aiOllama").orNull?.let { systemProperty("pim.sorting.ollama", it) }
}
