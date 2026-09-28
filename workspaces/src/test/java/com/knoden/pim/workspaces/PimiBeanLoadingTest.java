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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End to end through a real {@link SpringApplication}: a pimi's {@code @Component}, compiled into a
 * {@code .pimi} that isn't on the test class path, becomes a bean only when the package is trusted.
 * This is what proves the early context-class-loader swap still reaches Spring's scanning.
 */
class PimiBeanLoadingTest {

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

    @Test
    void trustedPimisComponent_becomesABean() throws IOException {
        Path pimi = buildHelloPimi();
        String[] args = arguments(pimi, PimiTestPackages.sha256Hex(pimi));

        try (ConfigurableApplicationContext context = application().run(args)) {
            assertThat(context.containsBean("helloPimiService")).isTrue();
        }
    }

    @Test
    void untrustedPimisComponent_isNotLoaded() throws IOException {
        Path pimi = buildHelloPimi();
        String[] args = arguments(pimi, "0".repeat(64));

        try (ConfigurableApplicationContext context = application().run(args)) {
            assertThat(context.containsBean("helloPimiService")).isFalse();
        }
    }

    private SpringApplication application() {
        SpringApplication application = new SpringApplication(PimiScanningApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        return application;
    }

    private String[] arguments(Path pimi, String trustedChecksum) throws IOException {
        Path workspaces = tempDir.resolve("workspaces");
        new WorkspaceManifest("home", List.of("hello")).writeTo(workspaces.resolve("home.properties"));
        return new String[] {
                "--pim.workspaces.dir=" + workspaces,
                "--pim.workspaces.pimis-dir=" + pimi.getParent(),
                "--pim.workspaces.trusted.hello=" + trustedChecksum,
        };
    }

    /** Compiles one {@code @Component} under {@code com.knoden.pim.pimi.hello} into {@code hello.pimi}. */
    private Path buildHelloPimi() throws IOException {
        Path sources = tempDir.resolve("src/com/knoden/pim/pimi/hello");
        Files.createDirectories(sources);
        Path source = sources.resolve("HelloPimiService.java");
        Files.writeString(source, """
                package com.knoden.pim.pimi.hello;

                @org.springframework.stereotype.Component
                public class HelloPimiService {
                }
                """);
        Path classes = tempDir.resolve("classes");
        Files.createDirectories(classes);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "-classpath", System.getProperty("java.class.path"),
                "-d", classes.toString(), source.toString());
        assertThat(status).isZero();

        Path pimi = tempDir.resolve("pimis/hello.pimi");
        Files.createDirectories(pimi.getParent());
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(pimi))) {
            jar.putNextEntry(new JarEntry("pimi.properties"));
            jar.write("id=hello\nname=Hello\nversion=1.0.0\n".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            // Directory entries, as Gradle's jar tasks write them: Spring's package scan finds a
            // package through its directory entry, so a jar without them contributes no beans.
            for (String dir : List.of("com/", "com/knoden/", "com/knoden/pim/", "com/knoden/pim/pimi/",
                    "com/knoden/pim/pimi/hello/")) {
                jar.putNextEntry(new JarEntry(dir));
                jar.closeEntry();
            }
            jar.putNextEntry(new JarEntry("com/knoden/pim/pimi/hello/HelloPimiService.class"));
            jar.write(Files.readAllBytes(classes.resolve("com/knoden/pim/pimi/hello/HelloPimiService.class")));
            jar.closeEntry();
        }
        return pimi;
    }
}
