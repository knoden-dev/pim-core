// The plugins every PIM repository builds with, so each rule lives once:
// - com.knoden.pim.pimi: packages a pimi-<id> module as <id>.pimi with pim-core's loader rules
//   checked at build time (PimiPlugin);
// - com.knoden.pim.api-compatibility: fails the build when a library's API breaks compatibility
//   with its last release (ApiCompatibilityPlugin).
// Written in Java, like the rest of pim-core, so they bring no Kotlin toolchain into anyone's pins.
plugins {
    `java-gradle-plugin`
    `maven-publish`
}

group = "com.knoden.pim.core"
version = (findProperty("releaseVersion") as String?) ?: "0.1.0-SNAPSHOT"

dependencyLocking {
    lockAllConfigurations()
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(providers.gradleProperty("javaVersion").getOrElse("25").toInt())
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-processing", "-Werror"))
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).apply {
        encoding = "UTF-8"
        addBooleanOption("Xdoclint:all,-missing", true)
        addBooleanOption("Werror", true)
    }
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.withType<Jar>().configureEach {
    metaInf { from(layout.projectDirectory.files("../LICENSE", "../NOTICE")) }
}

dependencies {
    // Relocates the libraries a pimi bundles (pimiBundle) into the pimi's own package.
    implementation("com.gradleup.shadow:shadow-gradle-plugin:9.6.1")
    constraints {
        // Shadow 9 brings plexus-xml 4.x, which is built on Maven 4.0.0 pre-releases. 3.0.2 has no
        // dependencies and is what plexus-utils 4 itself uses; Shadow needs plexus-xml only to merge
        // Plexus components.xml files, which no pimi does. So builds stay on final releases.
        implementation("org.codehaus.plexus:plexus-xml") { version { strictly("3.0.2") } }
    }
}

gradlePlugin {
    plugins {
        register("pimi") {
            id = "com.knoden.pim.pimi"
            implementationClass = "com.knoden.pim.gradle.PimiPlugin"
            displayName = "PIM pimi package"
            description = "Packages a pimi-<id> module as <id>.pimi and checks it against pim-core's loader rules."
        }
        register("apiCompatibility") {
            id = "com.knoden.pim.api-compatibility"
            implementationClass = "com.knoden.pim.gradle.ApiCompatibilityPlugin"
            displayName = "PIM API compatibility"
            description = "Fails the build when a library's API breaks compatibility with its last release."
        }
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        if (name == "pluginMaven") artifactId = "pim-gradle-plugins"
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
        }
    }
    repositories {
        // pim-core's own GitLab package registry, written only by the CI release job.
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

val publishedVersion = version.toString()
tasks.withType<PublishToMavenRepository>().configureEach {
    doFirst {
        check(!publishedVersion.endsWith("SNAPSHOT")) { "Refusing to publish a SNAPSHOT; release from a v<version> tag" }
    }
}
