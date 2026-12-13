package com.knoden.pim.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.attributes.Usage;
import org.gradle.api.attributes.java.TargetJvmEnvironment;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.process.CommandLineArgumentProvider;

import java.util.List;

/**
 * No release breaks a consumer: applied to a published library module, {@code checkApiCompatibility}
 * (part of {@code check}) compares the module's jar with the same module as last released and fails
 * on any binary or source incompatibility in its public API (public and protected members). Every
 * edition and every pimi, free or paid, built against an older release shares one class loader with
 * these libraries, so a removed or changed member fails at run time, far from the change.
 * <p>
 * The baseline is {@code <group>:<module>:<apiBaselineVersion>}: {@code apiBaselineVersion} is a
 * project property (gradle.properties) set to each release once it is published, never lowered, and
 * required: a library without it fails the build ({@code none} only before its first release); the
 * module defaults to {@code pim-<project name>} ({@link ApiCompatibilityExtension}). A baseline that
 * can't be found fails the build too, so a check never passes by not running: a module new since the
 * baseline release says so ({@code apiCompatibility.baselineVersion = "none"} in its build) until
 * that release names it. japicmp compares; its report is
 * {@code build/reports/api-compatibility/<project name>.html} of the root project.
 */
public final class ApiCompatibilityPlugin implements Plugin<Project> {

    /** japicmp's version; a new one comes with its pins regenerated. */
    static final String JAPICMP = "com.github.siom79.japicmp:japicmp:0.28.0";
    /** japicmp 0.28.0 brings Guava 33.4.8, which has GHSA-xxph-c9ww-hj94 (High), fixed in 33.7.2. */
    static final String GUAVA = "com.google.guava:guava:33.8.0-jre";
    /** {@code apiBaselineVersion} of a library not released yet. */
    static final String NONE = "none";

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply("java-library");
        ApiCompatibilityExtension extension = project.getExtensions()
                .create("apiCompatibility", ApiCompatibilityExtension.class);
        extension.getBaselineVersion().convention(project.getProviders().gradleProperty("apiBaselineVersion"));
        extension.getBaselineModule().convention(project.provider(() -> "pim-" + project.getName()));

        Configuration checker = project.getConfigurations().create("apiChecker", configuration -> {
            configuration.setDescription("japicmp, which compares this module's API with its last release.");
            configuration.setCanBeConsumed(false);
            configuration.attributes(attributes -> {
                attributes.attribute(Usage.USAGE_ATTRIBUTE, project.getObjects().named(Usage.class, Usage.JAVA_RUNTIME));
                attributes.attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                        project.getObjects().named(TargetJvmEnvironment.class, TargetJvmEnvironment.STANDARD_JVM));
            });
        });
        project.getDependencies().add(checker.getName(), JAPICMP);
        project.getDependencies().getConstraints().add(checker.getName(), GUAVA);

        Configuration baseline = project.getConfigurations().create("apiBaseline", configuration -> {
            configuration.setDescription("This module as last released: what its API must stay compatible with.");
            configuration.setCanBeConsumed(false);
            configuration.setTransitive(false);
        });
        Provider<String> released = extension.getBaselineVersion().filter(version -> !NONE.equals(version));
        baseline.getDependencies().addLater(released.zip(extension.getBaselineModule(),
                (version, module) -> project.getDependencies().create(project.getGroup() + ":" + module + ":" + version)));
        FileCollection baselineJar = baseline.getIncoming().artifactView(view -> view.setLenient(true)).getFiles();
        Provider<RegularFile> currentJar = project.getTasks().named("jar", Jar.class).flatMap(Jar::getArchiveFile);
        // What the module's classes refer to: compile-only libraries, and the runtime ones that classes
        // compiled outside javac (AISL skills, with the AISL runtime's annotations) refer to.
        FileCollection apiClasspath = project.files(project.getConfigurations().named("compileClasspath"),
                project.getConfigurations().named("runtimeClasspath"));
        Provider<RegularFile> report = project.getRootProject().getLayout().getBuildDirectory()
                .file("reports/api-compatibility/" + project.getName() + ".html");

        var check = project.getTasks().register("checkApiCompatibility", JavaExec.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails if this module's API breaks compatibility with its last release.");
            task.setClasspath(checker);
            task.getMainClass().set("japicmp.JApiCmp");
            task.getInputs().files(baselineJar).withPropertyName("baseline");
            task.getInputs().file(currentJar).withPropertyName("current");
            task.getInputs().files(apiClasspath).withPropertyName("apiClasspath");
            task.getInputs().property("baselineVersion", extension.getBaselineVersion());
            task.getOutputs().file(report);
            task.onlyIf("the module has a release to keep compatible with", ignored -> {
                String version = extension.getBaselineVersion().getOrNull();
                if (version == null || version.isBlank()) {
                    throw new IllegalStateException("Set apiBaselineVersion in gradle.properties to this library's last "
                            + "release (" + NONE + " before its first): no release may break a consumer");
                }
                return !NONE.equals(version);
            });
            task.doFirst("find the baseline", ignored -> {
                if (baselineJar.isEmpty()) {
                    throw new IllegalStateException(project.getGroup() + ":" + extension.getBaselineModule().get() + ":"
                            + extension.getBaselineVersion().get() + " can't be found, so this module's API can't be "
                            + "checked: build where that release resolves, or, for a module new since then, set "
                            + "apiCompatibility.baselineVersion = \"" + NONE + "\" in its build until a release names it");
                }
            });
            // --only-modified, never --only-incompatible: that one compares binary compatibility only.
            task.getArgumentProviders().add((CommandLineArgumentProvider) () -> {
                String dependencies = apiClasspath.getAsPath();
                return List.of("--old", baselineJar.getSingleFile().getPath(),
                        "--new", currentJar.get().getAsFile().getPath(),
                        "--old-classpath", dependencies, "--new-classpath", dependencies,
                        "--error-on-binary-incompatibility", "--error-on-source-incompatibility",
                        "--only-modified", "--html-file", report.get().getAsFile().getPath());
            });
        });
        project.getTasks().named("check").configure(task -> task.dependsOn(check));
    }
}
