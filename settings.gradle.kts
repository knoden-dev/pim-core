// Every artifact comes from exactly one place. By default that's Maven Central (plus the Gradle
// Plugin Portal for build plugins, and Knoden's own aisl-core registry for com.knoden.aisl only). On a government network, set PIM_MAVEN_MIRROR (or
// -PpimMavenMirror=...) to an internal Artifactory/Nexus URL and BOTH are replaced by it, so the
// build never reaches the public internet. gradle/verification-metadata.xml still checks every
// artifact's SHA-256, so a mirror can't swap in a different jar.
//
// Deliberately absent (all present in PIM): mavenLocal(), jitpack, Spring milestone/snapshot
// repositories, the foojay JDK auto-download resolver, and any includeBuild of a sibling checkout.
val mirror: String? = providers.gradleProperty("pimMavenMirror")
    .orElse(providers.environmentVariable("PIM_MAVEN_MIRROR"))
    .orNull
    ?.takeIf { it.isNotBlank() }

pluginManagement {
    val pluginMirror: String? = providers.gradleProperty("pimMavenMirror")
        .orElse(providers.environmentVariable("PIM_MAVEN_MIRROR"))
        .orNull
        ?.takeIf { it.isNotBlank() }
    repositories {
        if (pluginMirror != null) {
            maven { url = uri(pluginMirror) }
        } else {
            gradlePluginPortal()
            mavenCentral()
        }
    }
    // This repository's own build plugins (com.knoden.pim.*), released with pim-core for every other
    // PIM build. Part of this checkout, never a sibling's.
    includeBuild("gradle-plugins")
}

// The AISL framework (com.knoden.aisl, from knoden/aisl-core) is Knoden's own library, published to
// that project's GitLab package registry. Only that group resolves from there (exclusiveContent),
// so every artifact still has exactly one source, and verification-metadata.xml pins its checksums
// like any other. The registry is public, so no token is needed; CI still sends its job token, and
// a workstation may pass one in PIM_GITLAB_TOKEN or -PgitlabToken. With a mirror, the mirror
// proxies it too and nothing here is used.
val aislRegistry = "https://gitlab.com/api/v4/projects/86960067/packages/maven"
val pimCoreRegistry = "https://gitlab.com/api/v4/projects/86961681/packages/maven"
val ciJobToken: String? = providers.environmentVariable("CI_JOB_TOKEN").orNull
val gitlabToken: String? = providers.gradleProperty("gitlabToken")
    .orElse(providers.environmentVariable("PIM_GITLAB_TOKEN"))
    .orNull
    ?.takeIf { it.isNotBlank() }

dependencyResolutionManagement {
    // A module declaring its own repository fails the build - the list here is the only one.
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (mirror != null) {
            maven { url = uri(mirror) }
        } else {
            exclusiveContent {
                forRepository {
                    maven {
                        name = "aislCore"
                        url = uri(aislRegistry)
                        credentials(HttpHeaderCredentials::class) {
                            name = if (ciJobToken != null) "Job-Token" else "Private-Token"
                            value = ciJobToken ?: gitlabToken ?: ""
                        }
                        authentication { create<HttpHeaderAuthentication>("header") }
                    }
                }
                filter { includeGroup("com.knoden.aisl") }
            }
            // This project's own releases, only as the baseline its API is checked against
            // (checkApiCompatibility): never a dependency of a module.
            exclusiveContent {
                forRepository {
                    maven {
                        name = "pimCoreReleases"
                        url = uri(pimCoreRegistry)
                        credentials(HttpHeaderCredentials::class) {
                            name = if (ciJobToken != null) "Job-Token" else "Private-Token"
                            value = ciJobToken ?: gitlabToken ?: ""
                        }
                        authentication { create<HttpHeaderAuthentication>("header") }
                    }
                }
                filter { includeGroup("com.knoden.pim.core") }
            }
            mavenCentral()
        }
    }
}

rootProject.name = "pim-core"

include("profile")
include("events-wire")
include("events-core")
include("events-apps")
include("apps-runtime")
include("workspaces")
include("security")
include("storage-core")
include("ai-core")
include("household")
