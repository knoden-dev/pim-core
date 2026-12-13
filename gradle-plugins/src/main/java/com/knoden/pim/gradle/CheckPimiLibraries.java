package com.knoden.pim.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Refuses, before anything is relocated, a bundled library the application already provides (a
 * second, relocated copy would be cut off from the application's: its own logging, its own
 * Jackson), native code (a .so or .dll can't be relocated, and loads once per process), and a
 * signed jar (relocating rewrites the classes the signature covers).
 */
@DisableCachingByDefault(because = "A check with no output; it is quicker to run than to fetch from a cache")
public abstract class CheckPimiLibraries extends DefaultTask {

    /** The pimi's id, for the message. */
    @Input
    public abstract Property<String> getPimiId();

    /** Each bundled library's jar file name to its {@code group:name:version}. */
    @Input
    public abstract MapProperty<String, String> getLibraryIds();

    /** The bundled libraries' jars. */
    @InputFiles
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract ConfigurableFileCollection getLibraries();

    @TaskAction
    void check() {
        Map<String, String> ids = getLibraryIds().get();
        List<String> problems = new ArrayList<>();
        for (File jar : getLibraries().getFiles()) {
            String id = ids.getOrDefault(jar.getName(), jar.getName());
            if (PimiRules.provided(id.substring(0, Math.max(0, id.indexOf(':'))))) {
                problems.add(id + ": the application provides it; compile against it (compileOnly) instead");
            }
            List<String> names = entryNames(jar);
            names.stream().filter(name -> PimiRules.NATIVE_CODE.matcher(name).matches()).findFirst()
                    .ifPresent(name -> problems.add(id + ": native code (" + name + ") can't be relocated"));
            names.stream().filter(name -> PimiRules.JAR_SIGNATURE.matcher(name).matches()).findFirst()
                    .ifPresent(name -> problems.add(id + ": a signed jar (" + name + "); relocating would break its signature"));
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException(getPimiId().get() + ".pimi can't bundle these libraries:\n  "
                    + String.join("\n  ", problems));
        }
    }

    private static List<String> entryNames(File jar) {
        try (ZipFile zip = new ZipFile(jar)) {
            return Collections.list(zip.entries()).stream().map(ZipEntry::getName).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
