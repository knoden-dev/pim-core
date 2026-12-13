package com.knoden.pim.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ArchiveOperations;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.List;

/** Copies each bundled library's license and notice files into META-INF/pimi-libraries/, with a list of the libraries. */
@DisableCachingByDefault(because = "Copies a few small files; quicker to redo than to fetch from a cache")
public abstract class CollectLibraryNotices extends DefaultTask {

    /** The bundled libraries' jars. */
    @InputFiles
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract ConfigurableFileCollection getLibraries();

    /** Each bundled library as {@code group:name:version (file)}. */
    @Input
    public abstract ListProperty<String> getLibraryIds();

    /** Where META-INF/pimi-libraries/ goes. */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDir();

    @Inject
    protected abstract ArchiveOperations getArchives();

    @Inject
    protected abstract FileSystemOperations getFiles();

    @TaskAction
    void collect() {
        getFiles().delete(spec -> spec.delete(getOutputDir()));
        Directory target = getOutputDir().get().dir("META-INF/pimi-libraries");
        if (getLibraryIds().get().isEmpty()) {
            getOutputDir().get().getAsFile().mkdirs();
            return;
        }
        getLibraries().getFiles().stream().sorted(Comparator.comparing(File::getName)).forEach(jar ->
                getFiles().copy(copy -> {
                    copy.from(getArchives().zipTree(jar), from -> {
                        from.include("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*/LICENSE*", "META-INF/*/NOTICE*");
                        from.eachFile(file -> file.setPath(file.getName()));
                        from.setIncludeEmptyDirs(false);
                    });
                    String name = jar.getName();
                    copy.into(target.dir(name.endsWith(".jar") ? name.substring(0, name.length() - 4) : name));
                }));
        List<String> ids = getLibraryIds().get().stream().sorted().toList();
        StringBuilder list = new StringBuilder("Libraries this pimi bundles, relocated into its own package:\n");
        ids.forEach(id -> list.append(id).append('\n'));
        try {
            Files.writeString(target.file("LIBRARIES.txt").getAsFile().toPath(), list.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
