package com.knoden.pim.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pimi with tables must grant the application role DML on each ({@code db/pimi-grants/<id>/}), or a
 * server edition refuses to load it: this catches a table a later migration adds but the grants leave out.
 */
@DisableCachingByDefault(because = "A check with no output; it is quicker to run than to fetch from a cache")
public abstract class CheckPimiGrants extends DefaultTask {

    private static final Pattern TABLE = Pattern.compile(
            "(CREATE|DROP)\\s+TABLE\\s+(?:IF\\s+(?:NOT\\s+)?EXISTS\\s+)?(\\w+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern VERSION = Pattern.compile("^V([\\d_.]+)__");

    /** The pimi's migrations, {@code db/pimi/<id>/V*.sql}. */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getMigrations();

    /** The pimi's grants, {@code db/pimi-grants/<id>/R__*.sql}. */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getGrants();

    @TaskAction
    void check() {
        // The tables there are after every migration, in order: one a later migration drops needs no grant.
        Set<String> tables = new TreeSet<>();
        List<File> scripts = getMigrations().getFiles().stream().sorted(CheckPimiGrants::byVersion).toList();
        for (File script : scripts) {
            Matcher statement = TABLE.matcher(read(script));
            while (statement.find()) {
                String table = statement.group(2).toLowerCase(Locale.ROOT);
                if (statement.group(1).equalsIgnoreCase("create")) {
                    tables.add(table);
                } else {
                    tables.remove(table);
                }
            }
        }
        StringBuilder granted = new StringBuilder();
        getGrants().getFiles().forEach(file -> granted.append(read(file).toLowerCase(Locale.ROOT)).append('\n'));
        Set<String> missing = new TreeSet<>();
        for (String table : tables) {
            if (!Pattern.compile("\\b" + Pattern.quote(table) + "\\b").matcher(granted).find()) {
                missing.add(table);
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No grants for the application role on " + missing
                    + ": add them to db/pimi-grants/<id>/");
        }
    }

    /** Flyway's order: V2 before V10, V1_1 before V2. */
    private static int byVersion(File a, File b) {
        long[] left = version(a);
        long[] right = version(b);
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int compared = Long.compare(i < left.length ? left[i] : 0, i < right.length ? right[i] : 0);
            if (compared != 0) {
                return compared;
            }
        }
        return a.getName().compareTo(b.getName());
    }

    private static long[] version(File script) {
        Matcher matcher = VERSION.matcher(script.getName());
        if (!matcher.find()) {
            return new long[0];
        }
        return Arrays.stream(matcher.group(1).split("[_.]")).filter(part -> !part.isEmpty())
                .mapToLong(Long::parseLong).toArray();
    }

    private static String read(File file) {
        try {
            return Files.readString(file.toPath());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
