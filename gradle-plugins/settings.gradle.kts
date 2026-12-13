// PIM's build conventions as Gradle plugins (com.knoden.pim.pimi, com.knoden.pim.api-compatibility),
// built with pim-core (an included build of this repository, never a sibling checkout) and published
// with each pim-core release as com.knoden.pim.core:pim-gradle-plugins. Repositories as in pim-core.
val mirror: String? = providers.gradleProperty("pimMavenMirror")
    .orElse(providers.environmentVariable("PIM_MAVEN_MIRROR"))
    .orNull
    ?.takeIf { it.isNotBlank() }

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (mirror != null) {
            maven { url = uri(mirror) }
        } else {
            mavenCentral()
        }
    }
}

rootProject.name = "gradle-plugins"
