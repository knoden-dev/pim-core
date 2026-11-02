package com.knoden.pim.workspaces;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceClasspathEnvironmentPostProcessorTest {

    @TempDir
    Path tempDir;

    private Path workspacesDir;
    private Path pimisDir;
    private final MockEnvironment environment = new MockEnvironment();
    private ClassLoader originalContextClassLoader;

    @BeforeEach
    void setUp() {
        originalContextClassLoader = Thread.currentThread().getContextClassLoader();
        workspacesDir = tempDir.resolve("workspaces");
        pimisDir = tempDir.resolve("pimis");
        environment.setProperty("pim.workspaces.dir", workspacesDir.toString());
        environment.setProperty("pim.workspaces.pimis-dir", pimisDir.toString());
    }

    @AfterEach
    void restoreContextClassLoader() {
        Thread.currentThread().setContextClassLoader(originalContextClassLoader);
    }

    private void run() {
        new WorkspaceClasspathEnvironmentPostProcessor(destination -> destination.get()).postProcessEnvironment(environment, new SpringApplication());
    }

    private WorkspaceLoadResult loadResult() {
        var source = environment.getPropertySources().get(WorkspaceClasspathEnvironmentPostProcessor.LOADED_PROPERTY_SOURCE);
        return source == null ? null : (WorkspaceLoadResult) source.getProperty(WorkspaceClasspathEnvironmentPostProcessor.LOADED_KEY);
    }

    private boolean onClassPath(String pimiId) {
        return Thread.currentThread().getContextClassLoader().getResource("pimi-marker/" + pimiId + ".txt") != null;
    }

    @Test
    void trustedPimisOfTheOnlyWorkspace_goOnTheClassPath_untrustedOnesDont() throws IOException {
        new WorkspaceManifest("home", List.of("notes", "diary")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        PimiTestPackages.write(pimisDir, "diary");
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        run();

        assertThat(onClassPath("notes")).isTrue();
        assertThat(onClassPath("diary")).isFalse();
        WorkspaceLoadResult result = loadResult();
        assertThat(result.workspaceId()).isEqualTo("home");
        assertThat(result.workspaceName()).isEqualTo("Home");
        assertThat(result.descriptors()).extracting(PimiDescriptor::id).containsExactly("notes");
        assertThat(result.refusedPimiIds()).containsExactly("diary");
    }

    @Test
    void aPimiTrustedOnlyThroughTheInstalledTrustFile_loads() throws IOException {
        new WorkspaceManifest("home", List.of("notes", "diary")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        PimiTestPackages.write(pimisDir, "diary");
        Path trustFile = tempDir.resolve("installed-trust.properties");
        Files.writeString(trustFile, "notes=" + PimiTestPackages.sha256Hex(notes) + "\n");
        environment.setProperty("pim.workspaces.installed-trust-file", trustFile.toString());

        run();

        assertThat(onClassPath("notes")).isTrue();
        assertThat(loadResult().refusedPimiIds()).containsExactly("diary");
    }

    @Test
    void anUnreadableInstalledTrustFile_refusesThosePimis_withoutFailingTheStart() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        PimiTestPackages.write(pimisDir, "notes");
        Path notAFile = Files.createDirectories(tempDir.resolve("trust-is-a-folder"));
        Files.writeString(notAFile.resolve("x"), "");
        environment.setProperty("pim.workspaces.installed-trust-file", notAFile.toString());

        run();

        assertThat(onClassPath("notes")).isFalse();
    }

    @Test
    void theLoadResultCarriesTheWorkspaceName() throws IOException {
        new WorkspaceManifest("just-my-diary", "Just my diary", List.of("notes"))
                .writeTo(workspacesDir.resolve("just-my-diary.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        run();

        assertThat(loadResult().workspaceName()).isEqualTo("Just my diary");
    }

    // An application's own pimis (e.g. the ones it ships with) in an additional folder.
    @Test
    void pimiOnlyInAnAdditionalFolder_loads() throws IOException {
        Path bundled = tempDir.resolve("bundled");
        environment.setProperty("pim.workspaces.additional-pimis-dirs[0]", bundled.toString());
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(bundled, "notes");
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        run();

        assertThat(onClassPath("notes")).isTrue();
    }

    // pimis-dir is searched first: a user's own build of a pimi wins over the one an application ships.
    @Test
    void pimiInBothFolders_theOneInPimisDirIsUsed() throws IOException {
        Path bundled = tempDir.resolve("bundled");
        environment.setProperty("pim.workspaces.additional-pimis-dirs[0]", bundled.toString());
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        PimiTestPackages.write(bundled, "notes");
        Path own = PimiTestPackages.write(pimisDir, "notes");
        Files.write(own, new byte[] {1}, java.nio.file.StandardOpenOption.APPEND);
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(own));

        run();

        assertThat(onClassPath("notes")).isTrue();
        assertThat(loadResult().refusedPimiIds()).isEmpty();
    }

    // Only additional folders set, no pimis-dir: still a configured search path.
    @Test
    void onlyAdditionalFolders_isEnoughToLoad() throws IOException {
        MockEnvironment onlyBundled = new MockEnvironment();
        Path bundled = tempDir.resolve("bundled");
        onlyBundled.setProperty("pim.workspaces.dir", workspacesDir.toString());
        onlyBundled.setProperty("pim.workspaces.additional-pimis-dirs[0]", bundled.toString());
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(bundled, "notes");
        onlyBundled.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        new WorkspaceClasspathEnvironmentPostProcessor(destination -> destination.get())
                .postProcessEnvironment(onlyBundled, new SpringApplication());

        assertThat(onClassPath("notes")).isTrue();
    }

    @Test
    void foldersNotConfigured_loadsNothing() throws IOException {
        MockEnvironment unconfigured = new MockEnvironment();
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        unconfigured.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        new WorkspaceClasspathEnvironmentPostProcessor(destination -> destination.get()).postProcessEnvironment(unconfigured, new SpringApplication());

        assertThat(onClassPath("notes")).isFalse();
    }

    @Test
    void explicitWorkspaceId_winsOverTheSavedSelection() throws IOException {
        new WorkspaceManifest("work", List.of("notes")).writeTo(workspacesDir.resolve("work.properties"));
        new WorkspaceManifest("home", List.of("diary")).writeTo(workspacesDir.resolve("home.properties"));
        Path selection = tempDir.resolve("selection.properties");
        new WorkspaceSelectionPreferences("home").writeTo(selection);
        environment.setProperty("pim.workspaces.selection-file", selection.toString());
        environment.setProperty("pim.workspace.id", "work");
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        Path diary = PimiTestPackages.write(pimisDir, "diary");
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));
        environment.setProperty("pim.workspaces.trusted.diary", PimiTestPackages.sha256Hex(diary));

        run();

        assertThat(onClassPath("notes")).isTrue();
        assertThat(onClassPath("diary")).isFalse();
    }

    @Test
    void savedSelection_picksAmongSeveralWorkspaces() throws IOException {
        new WorkspaceManifest("work", List.of("notes")).writeTo(workspacesDir.resolve("work.properties"));
        new WorkspaceManifest("home", List.of("diary")).writeTo(workspacesDir.resolve("home.properties"));
        Path selection = tempDir.resolve("selection.properties");
        new WorkspaceSelectionPreferences("home").writeTo(selection);
        environment.setProperty("pim.workspaces.selection-file", selection.toString());
        Path diary = PimiTestPackages.write(pimisDir, "diary");
        environment.setProperty("pim.workspaces.trusted.diary", PimiTestPackages.sha256Hex(diary));

        run();

        assertThat(onClassPath("diary")).isTrue();
    }

    @Test
    void severalWorkspacesAndNoChoice_loadsNothing() throws IOException {
        new WorkspaceManifest("work", List.of("notes")).writeTo(workspacesDir.resolve("work.properties"));
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        run();

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult()).isNull();
    }

    // Upstream only rejected '/', '\' and ".."; ids name files, so anything but a plain name is refused.
    @Test
    void pathLikePimiId_isSkipped() throws IOException {
        new WorkspaceManifest("home", List.of("../pimis/notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        run();

        assertThat(onClassPath("notes")).isFalse();
    }

    // Regression guard: the loader runs before Spring Boot's logging is up, so it must log through
    // the DeferredLogFactory it's given - logged directly, the refusal was lost (seen live).
    @Test
    void refusal_isLoggedThroughTheDeferredLogFactory() throws IOException {
        new WorkspaceManifest("home", List.of("diary")).writeTo(workspacesDir.resolve("home.properties"));
        PimiTestPackages.write(pimisDir, "diary");
        List<String> warnings = new java.util.ArrayList<>();
        // Every level enabled; warn(...) calls recorded.
        org.apache.commons.logging.Log recorder = (org.apache.commons.logging.Log) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {org.apache.commons.logging.Log.class}, (proxy, method, args) -> {
                    if (method.getName().startsWith("is")) {
                        return true;
                    }
                    if (method.getName().equals("warn")) {
                        warnings.add(String.valueOf(args[0]));
                    }
                    return null;
                });

        new WorkspaceClasspathEnvironmentPostProcessor(destination -> recorder)
                .postProcessEnvironment(environment, new SpringApplication());

        assertThat(warnings).anyMatch(warning -> warning.contains("Refused 'diary'"));
    }

    @Test
    void pimiReplacedAfterItWasTrusted_isRefused() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));
        Files.write(notes, new byte[] {1}, java.nio.file.StandardOpenOption.APPEND);

        run();

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().refusedPimiIds()).containsExactly("notes");
    }
}
