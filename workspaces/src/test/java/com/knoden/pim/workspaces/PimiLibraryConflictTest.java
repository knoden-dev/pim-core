package com.knoden.pim.workspaces;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Two pimis built against incompatible versions of the same library, each packaged with its own
 * copy: {@code alpha} against a {@code Greeter} with {@code greet()}, {@code beta} against one with
 * {@code greet(String)}. Both are trusted (their checksums match), which says nothing about whether
 * they link. On the workspace's one shared class loader only one {@code Greeter} can win, so the
 * other pimi would fail with a {@code NoSuchMethodError} once its code runs. The loader must catch
 * this at startup: neither pimi loads, the application still starts, and the result says why.
 */
class PimiLibraryConflictTest {

    private static final String GREETER = "org/example/greeting/Greeter";

    @TempDir
    Path tempDir;

    private ClassLoader originalContextClassLoader;

    @BeforeEach
    void rememberContextClassLoader() {
        originalContextClassLoader = Thread.currentThread().getContextClassLoader();
    }

    @AfterEach
    void restoreContextClassLoader() {
        Thread.currentThread().setContextClassLoader(originalContextClassLoader);
    }

    @Configuration
    @ComponentScan("com.knoden.pim.pimi")
    static class PimiScanningApplication {
    }

    /** The conflict is real: put side by side on one class loader, the pimi listed second breaks. */
    @Test
    void onOneClassLoader_theSecondPimisLibraryCopyLoses_andItsCodeFailsAtRuntime() throws Exception {
        Path alpha = buildAlpha();
        Path beta = buildBeta();

        try (URLClassLoader shared = new URLClassLoader(new URL[] {alpha.toUri().toURL(), beta.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            assertThat(shared.loadClass("com.knoden.pim.pimi.alpha.AlphaService").getConstructor().newInstance())
                    .isNotNull();
            assertThatThrownBy(() -> shared.loadClass("com.knoden.pim.pimi.beta.BetaService").getConstructor().newInstance())
                    .isInstanceOf(InvocationTargetException.class)
                    .cause().isInstanceOf(NoSuchMethodError.class);
        }
    }

    @Test
    void atStartup_neitherPimiLoads_theApplicationStarts_andTheResultNamesTheLibraryClass() throws IOException {
        Path alpha = buildAlpha();
        Path beta = buildBeta();
        Path workspaces = tempDir.resolve("workspaces");
        new WorkspaceManifest("home", List.of("alpha", "beta")).writeTo(workspaces.resolve("home.properties"));
        String[] args = {
                "--pim.workspaces.dir=" + workspaces,
                "--pim.workspaces.pimis-dir=" + alpha.getParent(),
                "--pim.workspaces.trusted.alpha=" + PimiTestPackages.sha256Hex(alpha),
                "--pim.workspaces.trusted.beta=" + PimiTestPackages.sha256Hex(beta),
        };
        SpringApplication application = new SpringApplication(PimiScanningApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);

        try (ConfigurableApplicationContext context = application.run(args)) {
            assertThat(context.containsBean("alphaService")).isFalse();
            assertThat(context.containsBean("betaService")).isFalse();
            WorkspaceLoadResult result = WorkspaceLoadResult.from(context.getEnvironment()).orElseThrow();
            assertThat(result.descriptors()).isEmpty();
            assertThat(result.incompatiblePimis()).extracting(WorkspaceLoadResult.IncompatiblePimi::id)
                    .containsExactly("alpha", "beta");
            assertThat(result.incompatiblePimis()).allSatisfy(pimi ->
                    assertThat(pimi.reason()).contains("org.example.greeting.Greeter"));
        }
    }

    private Path buildAlpha() throws IOException {
        Path library = compile("greeter-v1", null, """
                package org.example.greeting;
                public class Greeter {
                    public static String greet() { return "hello"; }
                }
                """);
        Path pimi = compile("alpha", library, """
                package com.knoden.pim.pimi.alpha;
                @org.springframework.stereotype.Component
                public class AlphaService {
                    public final String greeting = org.example.greeting.Greeter.greet();
                }
                """);
        return pack("alpha", pimi, library);
    }

    private Path buildBeta() throws IOException {
        Path library = compile("greeter-v2", null, """
                package org.example.greeting;
                public class Greeter {
                    public static String greet(String name) { return "hello " + name; }
                }
                """);
        Path pimi = compile("beta", library, """
                package com.knoden.pim.pimi.beta;
                @org.springframework.stereotype.Component
                public class BetaService {
                    public final String greeting = org.example.greeting.Greeter.greet("beta");
                }
                """);
        return pack("beta", pimi, library);
    }

    /** Compiles one source file into {@code <tempDir>/classes/<name>}, against {@code library} too if given. */
    private Path compile(String name, Path library, String code) throws IOException {
        String type = code.lines().filter(line -> line.contains("class ")).findFirst().orElseThrow()
                .replaceAll(".*class (\\w+).*", "$1");
        Path source = tempDir.resolve("src/" + name + "/" + type + ".java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, code);
        Path classes = tempDir.resolve("classes/" + name);
        Files.createDirectories(classes);
        String classPath = System.getProperty("java.class.path")
                + (library == null ? "" : java.io.File.pathSeparator + library);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "-classpath", classPath, "-d", classes.toString(), source.toString());
        assertThat(status).isZero();
        return classes;
    }

    /** {@code <tempDir>/pimis/<id>.pimi}: the pimi's classes plus its bundled copy of the library. */
    private Path pack(String id, Path pimiClasses, Path libraryClasses) throws IOException {
        Path pimi = tempDir.resolve("pimis/" + id + ".pimi");
        Files.createDirectories(pimi.getParent());
        Set<String> directories = new HashSet<>();
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(pimi))) {
            jar.putNextEntry(new JarEntry("pimi.properties"));
            jar.write(("id=" + id + "\nname=" + id + "\nversion=1.0.0\n").getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            for (Path root : List.of(pimiClasses, libraryClasses)) {
                for (Path file : files(root)) {
                    String entry = root.relativize(file).toString().replace(java.io.File.separatorChar, '/');
                    // Directory entries, as Gradle writes them; Spring's package scan needs them.
                    addDirectories(jar, entry, directories);
                    jar.putNextEntry(new JarEntry(entry));
                    jar.write(Files.readAllBytes(file));
                    jar.closeEntry();
                }
            }
        }
        assertThat(PimiContents.classNames(pimi)).contains(GREETER.replace('/', '.'));
        return pimi;
    }

    /** Writes each parent directory of {@code entry} not yet in {@code written}. */
    private static void addDirectories(JarOutputStream jar, String entry, Set<String> written) throws IOException {
        int slash = entry.indexOf('/');
        while (slash > 0) {
            String dir = entry.substring(0, slash + 1);
            if (written.add(dir)) {
                jar.putNextEntry(new JarEntry(dir));
                jar.closeEntry();
            }
            slash = entry.indexOf('/', slash + 1);
        }
    }

    private static List<Path> files(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).sorted().toList();
        }
    }
}
