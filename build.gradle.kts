// PIM core: the shared headless engine every PIM edition builds on - profile scoping, the event
// bus kernel and wire contract, credentials, tenant-scoped storage, and AI orchestration with pgvector
// memory - published as versioned artifacts com.knoden.pim.core:pim-<module>. Extracted from PIM Gov
// (see UPSTREAM.md), with its hardening and security fixes. Apps, UI and server edges live in the
// editions that consume it.
//
// Supply-chain posture, same as the government edition that consumes it: dependency locking,
// SHA-256 verification of every artifact (gradle/verification-metadata.xml), a CycloneDX SBOM,
// warnings as errors, reproducible jars.
import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    id("org.springframework.boot") version "4.1.1" apply false
    id("org.cyclonedx.bom") version "3.4.1"
    id("org.owasp.dependencycheck") version "13.0.0"
}

group = "com.knoden.pim.core"
// Release versions come from the tag (CI passes -PreleaseVersion=0.1.0 for tag v0.1.0); every
// other build is a local SNAPSHOT that is never published.
version = (findProperty("releaseVersion") as String?) ?: "0.1.0-SNAPSHOT"

val javaVersion = providers.gradleProperty("javaVersion").get().toInt()

// No release breaks a consumer: every published module's public API (public and protected members)
// must stay binary and source compatible with the last release, apiBaselineVersion. japicmp
// compares the two jars; checkApiCompatibility, part of check, fails on any incompatible change
// and writes build/reports/api-compatibility/<module>.html. An API that must change gets a new
// type or method beside the old one, and the old one is deprecated, never removed or changed.
val apiBaselineVersion = providers.gradleProperty("apiBaselineVersion").get()
val apiChecker: Configuration = configurations.create("apiChecker") {
    description = "japicmp, which compares a module's API with its last release."
    isCanBeConsumed = false
    // The root project isn't a Java project: ask for what a Java program runs with, on a plain JVM.
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM))
    }
}
dependencies {
    apiChecker("com.github.siom79.japicmp:japicmp:0.28.0")
    constraints {
        // japicmp 0.28.0 brings Guava 33.4.8, which has GHSA-xxph-c9ww-hj94 (High), fixed in 33.7.2.
        // Drop this once japicmp depends on a fixed Guava.
        apiChecker("com.google.guava:guava:33.8.0-jre")
    }
}

allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }
}

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "maven-publish")

    group = rootProject.group
    version = rootProject.version

    extensions.configure<JavaPluginExtension> {
        // Uses an installed JDK; nothing is auto-downloaded.
        toolchain.languageVersion = JavaLanguageVersion.of(javaVersion)
        withSourcesJar()
        withJavadocJar()
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        // -processing: reports every runtime annotation no compile-time processor claims (noise
        // whenever Lombok's processor is on the path), so it is the one category left out.
        options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-processing", "-Werror"))
    }

    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).apply {
            encoding = "UTF-8"
            // Every doclint check fails the build except "missing": the imported code documents
            // its public types but not every member, and filling that in is its own task.
            addBooleanOption("Xdoclint:all,-missing", true)
            addBooleanOption("Werror", true)
        }
    }

    // Byte-for-byte reproducible jars, so a consumer's pinned checksum can be re-derived from source.
    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    // The license travels with every jar (classes, sources, javadoc), not only with the repository.
    tasks.withType<Jar>().configureEach {
        metaInf { from(rootProject.files("LICENSE", "NOTICE")) }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }

    dependencies {
        val bom = platform(SpringBootPlugin.BOM_COORDINATES)
        // Jackson above Spring Boot 4.1.1's pins: 2.21.5 and 3.1.5 have GHSA-q4xh-88c3-wmh7 (High,
        // number-parsing DoS) and GHSA-wjgm-6hv5-3cvf, fixed in 2.21.6 and 3.1.6; those in turn have
        // GHSA-cxp5-3px4-pw24 and GHSA-wv8q-qhhj-9h54 (High), fixed in 2.21.7 and 3.1.7. Drop these
        // once Spring Boot's BOM carries the fixed versions.
        listOf("implementation", "testImplementation").forEach { configuration ->
            configuration(platform("com.fasterxml.jackson:jackson-bom:2.21.7"))
            configuration(platform("tools.jackson:jackson-bom:3.1.7"))
            // Netty above Spring Boot 4.1.1's 4.2.17, which has CVE-2026-89044 (fixed in 4.2.18).
            // Drop this once Spring Boot's BOM carries a fixed Netty.
            configuration(platform("io.netty:netty-bom:4.2.20.Final"))
        }
        "implementation"(bom)
        "annotationProcessor"(bom)
        "testImplementation"(bom)
        "testAnnotationProcessor"(bom)
        "testImplementation"("org.junit.jupiter:junit-jupiter")
        "testImplementation"("org.assertj:assertj-core")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    extensions.configure<PublishingExtension> {
        publications {
            register<MavenPublication>("maven") {
                from(components["java"])
                // pim-profile, pim-security, ... - the module names alone are too generic for a registry.
                artifactId = "pim-${project.name}"
                // Consumers see the resolved versions they will actually get, not BOM-managed ones.
                versionMapping {
                    allVariants { fromResolutionResult() }
                }
                pom {
                    url.set("https://gitlab.com/knoden/pim-core")
                    licenses {
                        license {
                            name.set("GNU Affero General Public License v3.0")
                            url.set("https://www.gnu.org/licenses/agpl-3.0.txt")
                        }
                    }
                    developers {
                        developer {
                            name.set("Knoden LLC")
                            url.set("https://knoden.com")
                        }
                    }
                    scm {
                        url.set("https://gitlab.com/knoden/pim-core")
                        connection.set("scm:git:https://gitlab.com/knoden/pim-core.git")
                    }
                }
            }
        }
        repositories {
            // This project's own GitLab package registry, written only by the CI release job with
            // its job token. Nothing else publishes.
            val api = System.getenv("CI_API_V4_URL")
            val projectId = System.getenv("CI_PROJECT_ID")
            if (api != null && projectId != null) {
                maven {
                    name = "gitlab"
                    url = uri("$api/projects/$projectId/packages/maven")
                    credentials(HttpHeaderCredentials::class) {
                        name = "Job-Token"
                        value = System.getenv("CI_JOB_TOKEN")
                    }
                    authentication { create<HttpHeaderAuthentication>("header") }
                }
            }
        }
    }

    // The module as last released; a module new since then has no baseline and nothing to keep.
    val apiBaseline = configurations.create("apiBaseline") {
        description = "pim-${project.name} $apiBaselineVersion, the release this module's API must stay compatible with."
        isCanBeConsumed = false
        isTransitive = false
    }
    dependencies {
        apiBaseline("${rootProject.group}:pim-${project.name}:$apiBaselineVersion")
    }
    val baselineJar = apiBaseline.incoming.artifactView { lenient(true) }.files
    val currentJar = tasks.named<Jar>("jar").flatMap { it.archiveFile }
    val apiClasspath = configurations.named("compileClasspath")
    val apiReport = rootProject.layout.buildDirectory.file("reports/api-compatibility/${project.name}.html")
    val checkApiCompatibility = tasks.register<JavaExec>("checkApiCompatibility") {
        group = "verification"
        description = "Fails if this module's API breaks compatibility with release $apiBaselineVersion."
        classpath = apiChecker
        mainClass.set("japicmp.JApiCmp")
        inputs.files(baselineJar).withPropertyName("baseline")
        inputs.file(currentJar).withPropertyName("current")
        inputs.files(apiClasspath).withPropertyName("apiClasspath")
        outputs.file(apiReport)
        onlyIf("pim-${project.name} was released by $apiBaselineVersion") { !baselineJar.isEmpty }
        argumentProviders.add(CommandLineArgumentProvider {
            val dependencies = apiClasspath.get().asPath
            listOf("--old", baselineJar.singleFile.path, "--new", currentJar.get().asFile.path,
                "--old-classpath", dependencies, "--new-classpath", dependencies,
                "--error-on-binary-incompatibility", "--error-on-source-incompatibility",
                "--only-modified", "--html-file", apiReport.get().asFile.path)
        })
    }
    tasks.named("check") { dependsOn(checkApiCompatibility) }

    // A SNAPSHOT is never published: a consumer must always be able to pin what it got.
    // (The version is read at configuration time: touching Task.project while a task runs is
    // deprecated, and --warning-mode fail turns that into a failed release job.)
    val publishedVersion = version.toString()
    tasks.withType<PublishToMavenRepository>().configureEach {
        doFirst {
            check(!publishedVersion.endsWith("SNAPSHOT")) {
                "Refusing to publish a SNAPSHOT; release from a v<version> tag"
            }
        }
    }
}

dependencyCheck {
    failBuildOnCVSS = 7.0f
    formats = listOf("HTML", "JSON", "SARIF")
    scanConfigurations = listOf("runtimeClasspath")
    // The scan needs CVE data from one of two places: the public NVD API with a key
    // (-PnvdApiKey=..., CI variable NVD_API_KEY), or, on an air-gapped network, an internal mirror
    // of the NVD JSON data feeds (-PnvdDatafeedUrl=...). With neither, the task fails rather than
    // passing on stale or missing data.
    nvd.apiKey = (findProperty("nvdApiKey") as String?)?.takeIf { it.isNotBlank() }
    nvd.datafeedUrl = (findProperty("nvdDatafeedUrl") as String?)?.takeIf { it.isNotBlank() }
    nvd.validForHours = 24
    analyzers.apply {
        // Needs Sonatype credentials; unauthenticated calls 401 and abort the whole scan.
        ossIndex.enabled = false
        // Pure JVM project: the other ecosystems' analyzers only add false positives and runtime.
        nodePackage.enabled = false
        nodeAudit.enabled = false
        assemblyEnabled = false
        golangDepEnabled = false
        golangModEnabled = false
        cocoapodsEnabled = false
        swiftEnabled = false
        swiftPackageResolvedEnabled = false
        bundleAuditEnabled = false
        composerEnabled = false
        retirejs.enabled = false
        // Air-gapped (NVD mirror configured): skip the analyzers that call out to Maven Central
        // and CISA's exploited-vulnerabilities feed, which the network can't reach.
        if (findProperty("nvdDatafeedUrl")?.toString()?.isNotBlank() == true) {
            centralEnabled = false
            kev.enabled = false
        }
    }
}
