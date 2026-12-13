package com.knoden.pim.gradle;

import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.result.ResolvedArtifactResult;
import org.gradle.api.attributes.Bundling;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.attributes.Usage;
import org.gradle.api.attributes.java.TargetJvmEnvironment;
import org.gradle.api.file.Directory;
import org.gradle.api.provider.Provider;
import org.gradle.api.publish.PublishingExtension;
import org.gradle.api.publish.maven.MavenPublication;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.language.jvm.tasks.ProcessResources;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Packages a {@code pimi-<id>} module as {@code <id>.pimi} for pim-core's pimi loader, and checks the
 * package against the loader's rules at build time, so a refusal shows up in the build rather than
 * when PIM starts. Every pimi build, free or paid, applies this one plugin: the rules live once.
 * <p>
 * <b>pimi.properties</b>: {@code version=@version@} becomes the project's version (the loader, the
 * Apps page and the installer compare it with the catalog's, so it is never typed by hand). The
 * ranges are stamped the same way: {@code core-min}, the pim-core release the pimi is built on, and
 * {@code apps-min}, the PIM apps release, if it builds on one ({@link PimiExtension}). Nothing ever
 * breaks, so there is no max; an older edition refuses the pimi instead of failing at run time.
 * <p>
 * <b>Libraries</b>: every pimi shares one class loader with the application, so the loader accepts only
 * classes under {@code com.knoden.pim.pimi.<id>} plus its skills in {@code com.knoden.aisl.generated}.
 * A library the application doesn't provide can still come along: declared as
 * {@code pimiBundle("group:name:version")}, it is relocated with what it depends on under
 * {@code com.knoden.pim.pimi.<id>.lib}, and the pimi's own classes are rewritten to use that copy. What
 * the application provides (pim-core, Spring, JPA, Jackson, logging) is compiled against, never
 * bundled. Bundled libraries are ordinary dependencies of the build: locked, pinned, in the SBOM and
 * scanned like every other.
 * <p>
 * <b>Tables</b>: a pimi's migrations ({@code db/pimi/<id>/}) must come with the application role's
 * grants on every table ({@code db/pimi-grants/<id>/}), or a server edition refuses it.
 */
public final class PimiPlugin implements Plugin<Project> {

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply("java-library");
        PimiExtension pimi = project.getExtensions().create("pimi", PimiExtension.class);
        pimi.getId().convention(project.provider(() -> project.getName().replaceFirst("^pimi-", "")));
        pimi.getCoreMin().convention(project.getProviders().gradleProperty("pimCoreVersion"));
        pimi.getAppsMin().convention(project.getProviders().gradleProperty("pimAppsVersion"));
        pimi.getPublish().convention(true);

        Provider<String> pimiVersion = project.provider(() -> project.getVersion().toString());
        Provider<String> pimiId = pimi.getId();
        stampProperties(project, pimi, pimiVersion);
        checkGrants(project);
        packagePimi(project, pimi, pimiId);
    }

    /** pimi.properties: the version, and the ranges the pimi was built on. */
    private static void stampProperties(Project project, PimiExtension pimi, Provider<String> pimiVersion) {
        Provider<Map<String, String>> ranges = project.provider(() -> {
            Map<String, String> stamped = new LinkedHashMap<>();
            String core = pimi.getCoreMin().getOrNull();
            if (core == null || core.isBlank()) {
                throw new IllegalStateException("A pimi build needs pimCoreVersion (gradle.properties): "
                        + "the pim-core release it is built on");
            }
            stamped.put("core-min", core);
            String apps = pimi.getAppsMin().getOrNull();
            // A SNAPSHOT names no release; a pimi built on one loads only where the apps are a development build too.
            if (apps != null && !apps.isBlank() && !apps.contains("-")) {
                stamped.put("apps-min", apps);
            }
            return stamped;
        });
        project.getTasks().named("processResources", ProcessResources.class).configure(task -> {
            task.getInputs().property("pimiVersion", pimiVersion);
            task.getInputs().property("pimiRanges", ranges);
            task.filesMatching("pimi.properties", file ->
                    file.filter(line -> line.replace("@version@", pimiVersion.get())));
            task.doLast(new StampPimiProperties(task.getDestinationDir().toPath().resolve("pimi.properties").toFile(), ranges));
        });
    }

    private static void checkGrants(Project project) {
        Directory resources = project.getLayout().getProjectDirectory().dir("src/main/resources");
        var check = project.getTasks().register("checkPimiGrants", CheckPimiGrants.class, task -> {
            task.setGroup("verification");
            task.setDescription("Checks that the pimi's grants name every table its migrations create.");
            task.getMigrations().from(project.fileTree(resources.dir("db/pimi"), tree -> tree.include("*/V*.sql")));
            task.getGrants().from(project.fileTree(resources.dir("db/pimi-grants"), tree -> tree.include("*/R__*.sql")));
        });
        project.getTasks().named("check").configure(task -> task.dependsOn(check));
    }

    private static void packagePimi(Project project, PimiExtension pimi, Provider<String> pimiId) {
        Provider<String> ownPackage = pimiId.map(id -> "com.knoden.pim.pimi." + id + ".");
        Configuration bundle = project.getConfigurations().create("pimiBundle", configuration -> {
            configuration.setDescription("Libraries the pimi carries inside its package, relocated under its own package's lib.");
            configuration.setCanBeConsumed(false);
            configuration.setCanBeResolved(false);
        });
        project.getConfigurations().named("implementation").configure(implementation -> implementation.extendsFrom(bundle));
        Configuration bundleClasspath = project.getConfigurations().create("pimiBundleClasspath", configuration -> {
            configuration.setDescription("The bundled libraries with what they depend on, at the versions the pimi compiles against.");
            configuration.extendsFrom(bundle);
            configuration.setCanBeConsumed(false);
            configuration.setCanBeResolved(true);
            configuration.shouldResolveConsistentlyWith(project.getConfigurations().getByName("runtimeClasspath"));
            var objects = project.getObjects();
            configuration.attributes(attributes -> {
                attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.class, Usage.JAVA_RUNTIME));
                attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, Category.LIBRARY));
                attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.class, LibraryElements.JAR));
                attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.class, Bundling.EXTERNAL));
                attributes.attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                        objects.named(TargetJvmEnvironment.class, TargetJvmEnvironment.STANDARD_JVM));
            });
        });
        Provider<Set<ResolvedArtifactResult>> bundled = bundleClasspath.getIncoming().getArtifacts().getResolvedArtifacts();

        var checkLibraries = project.getTasks().register("checkPimiLibraries", CheckPimiLibraries.class, task -> {
            task.setGroup("verification");
            task.setDescription("Checks that the libraries the pimi bundles can be relocated into it.");
            task.getPimiId().set(pimiId);
            task.getLibraries().from(bundleClasspath);
            task.getLibraryIds().set(bundled.map(artifacts -> {
                Map<String, String> ids = new LinkedHashMap<>();
                artifacts.forEach(artifact -> ids.put(artifact.getFile().getName(), id(artifact)));
                return ids;
            }));
        });

        // The pimi's own classes and the bundled libraries, relocated together so the pimi's references
        // follow the libraries to their new package; service files merged and relocated with them. With
        // nothing bundled this is just the pimi's own classes.
        var mainOutput = project.getExtensions().getByType(SourceSetContainer.class).getByName("main").getOutput();
        var relocate = project.getTasks().register("relocatePimiLibraries", ShadowJar.class, task -> {
            task.setGroup("build");
            task.setDescription("Relocates the libraries the pimi bundles into its own package.");
            task.dependsOn(checkLibraries);
            task.from(mainOutput);
            task.getConfigurations().set(List.of(bundleClasspath));
            task.getEnableAutoRelocation().set(true);
            task.getRelocationPrefix().set(ownPackage.map(own -> own + "lib"));
            task.mergeServiceFiles();
            // The libraries' license files go to META-INF/pimi-libraries/ (pimiLibraryNotices).
            task.exclude("module-info.class", "META-INF/versions/*/module-info.class", "META-INF/maven/**",
                    "META-INF/MANIFEST.MF", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES*",
                    "META-INF/*.kotlin_module");
            task.getArchiveFileName().set(pimiId.map(id -> id + "-relocated.jar"));
            task.getDestinationDirectory().set(project.getLayout().getBuildDirectory().dir("pimi-relocated"));
        });

        var notices = project.getTasks().register("pimiLibraryNotices", CollectLibraryNotices.class, task -> {
            task.getLibraries().from(bundleClasspath);
            task.getLibraryIds().set(bundled.map(artifacts -> artifacts.stream()
                    .map(artifact -> id(artifact) + " (" + artifact.getFile().getName() + ")")
                    .collect(Collectors.toList())));
            task.getOutputDir().set(project.getLayout().getBuildDirectory().dir("pimi-library-notices"));
        });

        // <id>.pimi: the loader expects <pimi id>.pimi, so the file carries no version. Jar tasks write
        // directory entries, which Spring's package scan and Flyway both need.
        var pimiJar = project.getTasks().register("pimi", Jar.class, task -> {
            task.setGroup("build");
            task.setDescription("Packages the pimi for pim-core's pimi loader.");
            task.from(project.zipTree(relocate.flatMap(ShadowJar::getArchiveFile)),
                    from -> from.exclude("META-INF/MANIFEST.MF", "META-INF/LICENSE", "META-INF/NOTICE"));
            task.from(notices);
            task.getArchiveBaseName().set(pimiId);
            task.getArchiveVersion().set("");
            task.getArchiveExtension().set("pimi");
            task.getDestinationDirectory().set(project.getLayout().getBuildDirectory().dir("pimi"));
        });
        project.getTasks().named("assemble").configure(task -> task.dependsOn(pimiJar));

        var checkPackage = project.getTasks().register("checkPimiPackage", CheckPimiPackage.class, task -> {
            task.setGroup("verification");
            task.setDescription("Checks that the pimi holds only what pim-core's loader accepts.");
            task.getPimiId().set(pimiId);
            task.getPimi().set(pimiJar.flatMap(Jar::getArchiveFile));
        });
        project.getTasks().named("check").configure(task -> task.dependsOn(checkPackage));

        // Published as <group>:pimi-<id>:<version>@pimi: the package itself, no dependencies declared
        // (the loading application supplies them; bundled libraries are inside).
        project.getPluginManager().withPlugin("maven-publish", ignored -> project.afterEvaluate(evaluated -> {
            if (Boolean.TRUE.equals(pimi.getPublish().get())) {
                evaluated.getExtensions().getByType(PublishingExtension.class).getPublications()
                        .register("pimi", MavenPublication.class, publication -> {
                            publication.setArtifactId(evaluated.getName());
                            publication.artifact(pimiJar, artifact -> artifact.setExtension("pimi"));
                        });
            }
        }));
    }

    private static String id(ResolvedArtifactResult artifact) {
        return artifact.getId().getComponentIdentifier() instanceof ModuleComponentIdentifier module
                ? module.getGroup() + ":" + module.getModule() + ":" + module.getVersion()
                : artifact.getId().getComponentIdentifier().getDisplayName();
    }
}
