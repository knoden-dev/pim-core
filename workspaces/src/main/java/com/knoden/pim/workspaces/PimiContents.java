package com.knoden.pim.workspaces;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The classes a {@code .pimi} carries, and whether they all belong to it.
 * <p>
 * Every pimi of a workspace shares one class loader (see
 * {@link WorkspaceClasspathEnvironmentPostProcessor}), so a pimi must not bring its own copy of any
 * class the application or another pimi also provides: with parent-first delegation the
 * application's copy would quietly win, and between two pimis whichever came first on the class
 * path, so a pimi built against a different version of a library would fail later with a
 * {@code NoSuchMethodError} or {@code LinkageError} instead of at startup. A trusted checksum says
 * the package is the one we meant to load, not that it links. Libraries a pimi uses therefore come
 * from the application, which is what its {@code core-min}/{@code core-max} range stands for, and
 * a pimi is compiled against them, never packaged with them.
 * <p>
 * So a pimi's classes may live only under its own package, {@code com.knoden.pim.pimi.<id>}, or
 * under {@code com.knoden.aisl.generated}, where AISL compiles skills and where pim-core's AI
 * module looks for them. That package is shared by every pimi, so the loader also refuses a pimi
 * whose class there is one an earlier pimi of the workspace already brought. Classes in a
 * multi-release jar's {@code META-INF/versions/<n>/} are judged by the class name they stand for;
 * a {@code module-info.class} anywhere counts as foreign.
 */
final class PimiContents {

    static final String GENERATED_SKILLS = "com/knoden/aisl/generated/";

    private static final String CLASS_SUFFIX = ".class";
    private static final Pattern VERSIONED = Pattern.compile("^META-INF/versions/\\d+/");

    private PimiContents() {
    }

    /** The binary class names the package carries ({@code com.knoden.pim.pimi.notes.NotesService}), in entry order. */
    static List<String> classNames(Path pimiPath) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipFile zip = new ZipFile(pimiPath.toFile())) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                String name = entry.getName();
                if (!entry.isDirectory() && name.endsWith(CLASS_SUFFIX)) {
                    String path = VERSIONED.matcher(name).replaceFirst("");
                    String className = path.substring(0, path.length() - CLASS_SUFFIX.length()).replace('/', '.');
                    if (!names.contains(className)) {
                        names.add(className);
                    }
                }
            }
        }
        return names;
    }

    /** The first class that lives outside {@code pimiId}'s own package and the generated-skills package, if any. */
    static Optional<String> foreignClass(String pimiId, List<String> classNames) {
        String own = "com.knoden.pim.pimi." + pimiId + ".";
        String generated = GENERATED_SKILLS.replace('/', '.');
        return classNames.stream()
                .filter(name -> !(name.startsWith(own) || name.startsWith(generated)) || isModuleInfo(name))
                .findFirst();
    }

    private static boolean isModuleInfo(String className) {
        return className.equals("module-info") || className.endsWith(".module-info");
    }
}
