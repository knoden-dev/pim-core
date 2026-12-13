package com.knoden.pim.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The finished package against pim-core's rules, so a refusal shows up in the build rather than
 * when PIM starts: classes only in the pimi's own package or the skills package (no module
 * descriptor), no native code, service files only for the pimi's own services (one for an
 * application interface would reach into the application), resources only in the pimi's own
 * folders (anywhere else they could hide one the application or another pimi reads), and no larger
 * than PIM downloads. The editions scan all of com.knoden.pim for beans and entities, relocated
 * libraries included, so a bundled class may carry none of the annotations those scans pick up.
 */
@DisableCachingByDefault(because = "A check with no output; it is quicker to run than to fetch from a cache")
public abstract class CheckPimiPackage extends DefaultTask {

    private static final Set<String> OWN_FILES = Set.of("pimi.properties", "META-INF/MANIFEST.MF",
            "META-INF/LICENSE", "META-INF/NOTICE");

    /** The pimi's id. */
    @Input
    public abstract Property<String> getPimiId();

    /** The package. */
    @InputFile
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract RegularFileProperty getPimi();

    @TaskAction
    void check() {
        String id = getPimiId().get();
        String ownPackage = "com.knoden.pim.pimi." + id + ".";
        String ownPath = ownPackage.replace('.', '/');
        String libPath = ownPath + "lib/";
        List<String> ownFolders = List.of(ownPath, "com/knoden/aisl/generated/", "db/pimi/" + id + "/",
                "db/pimi-grants/" + id + "/", "META-INF/aisl/skills/", "META-INF/pimi-libraries/");
        File file = getPimi().get().getAsFile();
        List<String> problems = new ArrayList<>();
        if (file.length() > PimiRules.MAX_PIMI_BYTES) {
            problems.add(file.length() + " bytes, more than PIM downloads (" + PimiRules.MAX_PIMI_BYTES + ")");
        }
        try (ZipFile zip = new ZipFile(file)) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                String path = name.replaceFirst("^META-INF/versions/\\d+/", "");
                if (path.endsWith(".class")) {
                    String className = path.substring(0, path.length() - ".class".length()).replace('/', '.');
                    if (className.equals("module-info") || className.endsWith(".module-info")) {
                        problems.add(name + ": a module descriptor");
                    } else if (!className.startsWith(ownPackage) && !className.startsWith("com.knoden.aisl.generated.")) {
                        problems.add(name + ": a class outside " + ownPackage);
                    } else if (path.startsWith(libPath)) {
                        String bytes = new String(read(zip, entry), StandardCharsets.ISO_8859_1);
                        PimiRules.SCANNED_ANNOTATIONS.stream().filter(bytes::contains).findFirst().ifPresent(found ->
                                problems.add(name + ": a bundled class marked with " + found.substring(1)
                                        .replaceAll("[;/]+$", "").replace('/', '.')
                                        + ", which the application's bean or entity scan would take as its own"));
                    }
                } else if (PimiRules.NATIVE_CODE.matcher(name).matches()) {
                    problems.add(name + ": native code");
                } else if (name.startsWith("META-INF/services/")) {
                    String service = name.substring("META-INF/services/".length());
                    if (!service.startsWith(ownPackage)) {
                        problems.add(name + ": registers a service of the application");
                    }
                    for (String line : lines(zip, entry)) {
                        String named = line.replaceFirst("#.*", "").strip();
                        if (!named.isEmpty() && !named.startsWith(ownPackage)) {
                            problems.add(name + ": names " + named + ", a class outside " + ownPackage);
                        }
                    }
                } else if (!OWN_FILES.contains(path) && ownFolders.stream().noneMatch(path::startsWith)) {
                    problems.add(name + ": a resource outside the pimi's own folders");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("pim-core's loader would refuse " + file.getName()
                    + ", or it would reach past it:\n  " + String.join("\n  ", problems));
        }
    }

    private static byte[] read(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static List<String> lines(ZipFile zip, ZipEntry entry) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
            return reader.lines().toList();
        }
    }
}
