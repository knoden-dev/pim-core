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

    private static final Pattern CREATE = Pattern.compile(
            "CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?(\\w+)", Pattern.CASE_INSENSITIVE);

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
        Set<String> tables = new TreeSet<>();
        for (File script : getMigrations().getFiles()) {
            Matcher create = CREATE.matcher(read(script));
            while (create.find()) {
                tables.add(create.group(1).toLowerCase(Locale.ROOT));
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

    private static String read(File file) {
        try {
            return Files.readString(file.toPath());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
