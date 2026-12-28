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
import java.util.Map;
import java.util.Optional;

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

    private void runOnCore(String coreVersion) {
        new WorkspaceClasspathEnvironmentPostProcessor(destination -> destination.get(), Optional.ofNullable(coreVersion))
                .postProcessEnvironment(environment, new SpringApplication());
    }

    private void runOn(String coreVersion, PimAppsVersion appsVersion) {
        new WorkspaceClasspathEnvironmentPostProcessor(destination -> destination.get(), Optional.ofNullable(coreVersion),
                appsVersion).postProcessEnvironment(environment, new SpringApplication());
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
    void aWorkspaceListingMoreThanItHolds_opensTheFirstThatLoad_andNamesTheRest() throws IOException {
        List<String> ids = List.of("untrusted", "a", "b", "c", "d", "e", "f", "g", "h", "i");
        new WorkspaceManifest("home", ids).writeTo(workspacesDir.resolve("home.properties"));
        for (String id : ids) {
            Path pimi = PimiTestPackages.write(pimisDir, id);
            if (!id.equals("untrusted")) {
                environment.setProperty("pim.workspaces.trusted." + id, PimiTestPackages.sha256Hex(pimi));
            }
        }

        run();

        WorkspaceLoadResult result = loadResult();
        // A refused pimi takes no place: seven open, the first seven that load.
        assertThat(result.descriptors()).extracting(PimiDescriptor::id).containsExactly("a", "b", "c", "d", "e", "f", "g");
        assertThat(result.refusedPimiIds()).containsExactly("untrusted");
        assertThat(result.leftOutPimiIds()).containsExactly("h", "i");
        assertThat(onClassPath("h")).isFalse();
    }

    private WorkspaceLoadResult loadNineWith(String maxPimis) throws IOException {
        List<String> ids = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i");
        new WorkspaceManifest("home", ids).writeTo(workspacesDir.resolve("home.properties"));
        for (String id : ids) {
            environment.setProperty("pim.workspaces.trusted." + id, PimiTestPackages.sha256Hex(PimiTestPackages.write(pimisDir, id)));
        }
        environment.setProperty("pim.workspaces.max-pimis", maxPimis);
        run();
        return loadResult();
    }

    /** A server that shows each person only some of its apps holds more than one nav bar does. */
    @Test
    void anApplicationThatSetsMore_opensThatMany() throws IOException {
        WorkspaceLoadResult result = loadNineWith("8");

        assertThat(result.descriptors()).hasSize(8);
        assertThat(result.leftOutPimiIds()).containsExactly("i");
    }

    @Test
    void settingFewer_stillOpensSeven() throws IOException {
        assertThat(loadNineWith("2").descriptors()).hasSize(7);
    }

    @Test
    void aWorkspaceWithinTheLimit_leavesNothingOut() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes");
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        run();

        assertThat(loadResult().leftOutPimiIds()).isEmpty();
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

    // An update installed into pimis-dir beside the build an application ships: the newer one loads.
    @Test
    void theNewestTrustedBuild_loads_whicheverFolderItIsIn() throws IOException {
        Path bundled = tempDir.resolve("bundled");
        environment.setProperty("pim.workspaces.additional-pimis-dirs[0]", bundled.toString());
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path shipped = PimiTestPackages.write(bundled, "notes", "1.2.0", Map.of(), Map.of());
        Path update = PimiTestPackages.write(pimisDir, "notes", "1.10.0", Map.of(), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(shipped));
        Path trustFile = tempDir.resolve("installed.properties");
        Files.writeString(trustFile, "notes=" + PimiTestPackages.sha256Hex(update) + "\n");
        environment.setProperty("pim.workspaces.installed-trust-file", trustFile.toString());

        runOnCore("0.51.0");

        assertThat(loadResult().descriptors()).extracting(PimiDescriptor::version).containsExactly("1.10.0");
        assertThat(marker("notes")).isEqualTo("notes 1.10.0");
        // The update can be set aside for the shipped build if its tables don't migrate (PimiMigrations).
        assertThat(loadResult().installedUpdates()).containsExactly(
                new WorkspaceLoadResult.InstalledUpdate("notes", "notes", "1.10.0", update, "1.2.0"));
    }

    // Nothing to fall back on: a pimi installed only in pimis-dir, or a shipped build newer than the
    // one installed, is no installed update.
    @Test
    void withoutAnOlderBuildBesideIt_noInstalledUpdateIsRecorded() throws IOException {
        Path bundled = tempDir.resolve("bundled");
        environment.setProperty("pim.workspaces.additional-pimis-dirs[0]", bundled.toString());
        new WorkspaceManifest("home", List.of("notes", "diary")).writeTo(workspacesDir.resolve("home.properties"));
        Path installedOnly = PimiTestPackages.write(pimisDir, "notes", "1.0.0", Map.of(), Map.of());
        Path shipped = PimiTestPackages.write(bundled, "diary", "2.0.0", Map.of(), Map.of());
        Path older = PimiTestPackages.write(pimisDir, "diary", "1.0.0", Map.of(), Map.of());
        environment.setProperty("pim.workspaces.trusted.diary", PimiTestPackages.sha256Hex(shipped));
        Path trustFile = tempDir.resolve("installed.properties");
        Files.writeString(trustFile, "notes=" + PimiTestPackages.sha256Hex(installedOnly) + "\ndiary="
                + PimiTestPackages.sha256Hex(older) + "\n");
        environment.setProperty("pim.workspaces.installed-trust-file", trustFile.toString());

        runOnCore("0.51.0");

        assertThat(loadResult().descriptors()).extracting(PimiDescriptor::id).containsExactlyInAnyOrder("notes", "diary");
        assertThat(loadResult().installedUpdates()).isEmpty();
    }

    // A newer build in pimis-dir that isn't trusted doesn't hide the trusted one shipped beside it.
    @Test
    void anUntrustedNewerBuild_doesntHideTheTrustedOne() throws IOException {
        Path bundled = tempDir.resolve("bundled");
        environment.setProperty("pim.workspaces.additional-pimis-dirs[0]", bundled.toString());
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path shipped = PimiTestPackages.write(bundled, "notes", "1.0.0", Map.of(), Map.of());
        PimiTestPackages.write(pimisDir, "notes", "2.0.0", Map.of(), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(shipped));

        runOnCore("0.51.0");

        assertThat(marker("notes")).isEqualTo("notes 1.0.0");
        assertThat(loadResult().refusedPimiIds()).isEmpty();
    }

    @Test
    void aBuildThatNeedsANewerCore_isNotLoaded_andTheResultSaysWhy() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes", "2.0.0", Map.of("core-min", "0.52"), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        runOnCore("0.51.9");

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().descriptors()).isEmpty();
        assertThat(loadResult().incompatiblePimis()).containsExactly(
                new WorkspaceLoadResult.IncompatiblePimi("notes", "notes", "2.0.0", "it needs a newer PIM"));
    }

    @Test
    void aBuildForAnOlderCore_isNotLoaded() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes", "1.0.0", Map.of("core-max", "0.50"), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        runOnCore("0.51.0");

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().incompatiblePimis()).extracting(WorkspaceLoadResult.IncompatiblePimi::reason)
                .containsExactly("it was made for an older PIM and needs an update");
    }

    // core-max=0.51 covers every 0.51.x.
    @Test
    void aBuildWithinItsRange_loads() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes", "1.0.0",
                Map.of("core-min", "0.50", "core-max", "0.51"), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        runOnCore("0.51.7");

        assertThat(onClassPath("notes")).isTrue();
    }

    // The newest build needs a newer core; the older trusted one still runs, so it loads instead.
    @Test
    void whenTheNewestDoesntRunHere_theNewestThatDoes_loads() throws IOException {
        Path bundled = tempDir.resolve("bundled");
        environment.setProperty("pim.workspaces.additional-pimis-dirs[0]", bundled.toString());
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path shipped = PimiTestPackages.write(bundled, "notes", "1.0.0", Map.of(), Map.of());
        Path update = PimiTestPackages.write(pimisDir, "notes", "2.0.0", Map.of("core-min", "0.60"), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(shipped));
        Path trustFile = tempDir.resolve("installed.properties");
        Files.writeString(trustFile, "notes=" + PimiTestPackages.sha256Hex(update) + "\n");
        environment.setProperty("pim.workspaces.installed-trust-file", trustFile.toString());

        runOnCore("0.51.0");

        assertThat(marker("notes")).isEqualTo("notes 1.0.0");
        assertThat(loadResult().incompatiblePimis()).isEmpty();
    }

    @Test
    void anUnreadableRange_isNotLoaded() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes", "1.0.0", Map.of("core-min", "soon"), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        runOnCore("0.51.0");

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().incompatiblePimis()).extracting(WorkspaceLoadResult.IncompatiblePimi::reason)
                .containsExactly("the PIM versions it runs on can't be read");
    }

    // A development core (-SNAPSHOT) has no release to check against.
    @Test
    void onADevelopmentCore_theRangeIsntChecked() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes", "1.0.0", Map.of("core-min", "9.0"), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));

        runOnCore(null);

        assertThat(onClassPath("notes")).isTrue();
    }

    // apps-max=0.43 covers every 0.43.x.
    @Test
    void aBuildWithinItsAppsRange_loads() throws IOException {
        trustedNotes("1.0.0", Map.of("apps-min", "0.43", "apps-max", "0.43"));

        runOn("0.72.1", PimAppsVersion.of("0.43.2"));

        assertThat(onClassPath("notes")).isTrue();
    }

    @Test
    void aBuildThatNeedsNewerApps_isNotLoaded_andTheResultSaysWhy() throws IOException {
        trustedNotes("2.0.0", Map.of("apps-min", "0.44"));

        runOn("0.72.1", PimAppsVersion.of("0.43.0"));

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().incompatiblePimis()).containsExactly(
                new WorkspaceLoadResult.IncompatiblePimi("notes", "notes", "2.0.0", "it needs a newer PIM"));
    }

    // The case the check exists for: a pimi built against an older apps release whose API has since changed.
    @Test
    void aBuildForOlderApps_isNotLoaded() throws IOException {
        trustedNotes("1.0.0", Map.of("apps-min", "0.38", "apps-max", "0.38"));

        runOn("0.72.1", PimAppsVersion.of("0.43.0"));

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().incompatiblePimis()).extracting(WorkspaceLoadResult.IncompatiblePimi::reason)
                .containsExactly("it was made for an older PIM and needs an update");
    }

    // An edition without the apps layer (the government edition) can't run a pimi built on it.
    @Test
    void aBuildWithAnAppsRange_isNotLoaded_whereNoAppsAreShipped() throws IOException {
        trustedNotes("1.0.0", Map.of("apps-min", "0.43"));

        runOn("0.72.1", PimAppsVersion.NONE);

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().incompatiblePimis()).extracting(WorkspaceLoadResult.IncompatiblePimi::reason)
                .containsExactly("it needs apps this edition of PIM doesn't include");
    }

    // A pimi that declares no apps range runs anywhere, as every pimi did before the apps check.
    @Test
    void aBuildWithoutAnAppsRange_loads_withOrWithoutApps() throws IOException {
        trustedNotes("1.0.0", Map.of("core-min", "0.72"));

        runOn("0.72.1", PimAppsVersion.NONE);

        assertThat(onClassPath("notes")).isTrue();
    }

    // A development apps build (-SNAPSHOT) has no release to check against.
    @Test
    void onDevelopmentApps_theAppsRangeIsntChecked() throws IOException {
        trustedNotes("1.0.0", Map.of("apps-min", "9.0"));

        runOn("0.72.1", PimAppsVersion.of("0.44.0-SNAPSHOT"));

        assertThat(onClassPath("notes")).isTrue();
    }

    @Test
    void anUnreadableAppsRange_isNotLoaded() throws IOException {
        trustedNotes("1.0.0", Map.of("apps-max", "later"));

        runOn("0.72.1", PimAppsVersion.of("0.43.0"));

        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().incompatiblePimis()).extracting(WorkspaceLoadResult.IncompatiblePimi::reason)
                .containsExactly("the PIM versions it runs on can't be read");
    }

    // The core check comes first: a build that fails both is reported for its core.
    @Test
    void aBuildThatFailsBothRanges_isReportedForItsCore() throws IOException {
        trustedNotes("1.0.0", Map.of("core-min", "0.80", "apps-min", "0.50"));

        runOn("0.72.1", PimAppsVersion.of("0.43.0"));

        assertThat(loadResult().incompatiblePimis()).extracting(WorkspaceLoadResult.IncompatiblePimi::reason)
                .containsExactly("it needs a newer PIM");
    }

    // The newest build needs newer apps; the older trusted one still runs, so it loads instead.
    @Test
    void whenTheNewestNeedsNewerApps_theNewestThatRuns_loads() throws IOException {
        Path bundled = tempDir.resolve("bundled");
        environment.setProperty("pim.workspaces.additional-pimis-dirs[0]", bundled.toString());
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path shipped = PimiTestPackages.write(bundled, "notes", "1.0.0", Map.of("apps-min", "0.43"), Map.of());
        Path update = PimiTestPackages.write(pimisDir, "notes", "2.0.0", Map.of("apps-min", "0.45"), Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(shipped));
        Path trustFile = tempDir.resolve("installed.properties");
        Files.writeString(trustFile, "notes=" + PimiTestPackages.sha256Hex(update) + "\n");
        environment.setProperty("pim.workspaces.installed-trust-file", trustFile.toString());

        runOn("0.72.1", PimAppsVersion.of("0.43.0"));

        assertThat(marker("notes")).isEqualTo("notes 1.0.0");
        assertThat(loadResult().incompatiblePimis()).isEmpty();
    }

    private void trustedNotes(String version, Map<String, String> properties) throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        Path notes = PimiTestPackages.write(pimisDir, "notes", version, properties, Map.of());
        environment.setProperty("pim.workspaces.trusted.notes", PimiTestPackages.sha256Hex(notes));
    }

    private Path trustedPimi(String id, Map<String, String> entries) throws IOException {
        Path pimi = PimiTestPackages.write(pimisDir, id, "1.0.0", Map.of(), entries);
        environment.setProperty("pim.workspaces.trusted." + id, PimiTestPackages.sha256Hex(pimi));
        return pimi;
    }

    @Test
    void aPimiWithOnlyItsOwnAndGeneratedSkillClasses_loads() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        trustedPimi("notes", Map.of(
                "com/knoden/pim/pimi/notes/NotesService.class", "",
                "com/knoden/pim/pimi/notes/web/NotesView.class", "",
                "com/knoden/aisl/generated/NotesSkill.class", "",
                "META-INF/versions/21/com/knoden/pim/pimi/notes/NotesService.class", ""));

        run();

        assertThat(onClassPath("notes")).isTrue();
        assertThat(loadResult().incompatiblePimis()).isEmpty();
    }

    // A pimi is compiled against the libraries the application provides; a bundled copy could only
    // lose to the application's (or another pimi's) on the shared class loader and fail later.
    @Test
    void aPimiThatBundlesALibrary_isNotLoaded_andTheResultNamesTheClass() throws IOException {
        new WorkspaceManifest("home", List.of("notes", "diary")).writeTo(workspacesDir.resolve("home.properties"));
        trustedPimi("notes", Map.of(
                "com/knoden/pim/pimi/notes/NotesService.class", "",
                "org/example/greeting/Greeter.class", ""));
        trustedPimi("diary", Map.of("com/knoden/pim/pimi/diary/DiaryService.class", ""));

        run();

        assertThat(onClassPath("notes")).isFalse();
        assertThat(onClassPath("diary")).isTrue();
        assertThat(loadResult().descriptors()).extracting(PimiDescriptor::id).containsExactly("diary");
        assertThat(loadResult().incompatiblePimis()).containsExactly(new WorkspaceLoadResult.IncompatiblePimi(
                "notes", "notes", "1.0.0",
                "it brings its own copy of code PIM provides (org.example.greeting.Greeter) and needs an update"));
    }

    @Test
    void aPimiCarryingAnotherPimisPackage_isNotLoaded() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        trustedPimi("notes", Map.of("com/knoden/pim/pimi/diary/DiaryService.class", ""));

        run();

        assertThat(onClassPath("notes")).isFalse();
    }

    // "notes" must not reach into "notesextra"'s package by sharing its prefix.
    @Test
    void aPackageThatOnlySharesThePimisIdAsPrefix_isForeign() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        trustedPimi("notes", Map.of("com/knoden/pim/pimi/notesextra/Extra.class", ""));

        run();

        assertThat(onClassPath("notes")).isFalse();
    }

    @Test
    void aPimiWithAModuleDescriptor_isNotLoaded() throws IOException {
        new WorkspaceManifest("home", List.of("notes")).writeTo(workspacesDir.resolve("home.properties"));
        trustedPimi("notes", Map.of("META-INF/versions/11/module-info.class", ""));

        run();

        assertThat(onClassPath("notes")).isFalse();
    }

    // The generated-skills package is shared, so the first pimi in the manifest keeps its class and
    // the later one is refused, rather than one copy silently shadowing the other.
    @Test
    void twoPimisWithTheSameGeneratedSkillClass_theFirstListedLoads_theOtherIsRefused() throws IOException {
        new WorkspaceManifest("home", List.of("diary", "notes")).writeTo(workspacesDir.resolve("home.properties"));
        trustedPimi("notes", Map.of("com/knoden/aisl/generated/JournalSkill.class", ""));
        trustedPimi("diary", Map.of("com/knoden/aisl/generated/JournalSkill.class", ""));

        run();

        assertThat(onClassPath("diary")).isTrue();
        assertThat(onClassPath("notes")).isFalse();
        assertThat(loadResult().incompatiblePimis()).extracting(WorkspaceLoadResult.IncompatiblePimi::reason)
                .containsExactly("it has code with the same name as diary (com.knoden.aisl.generated.JournalSkill)");
    }

    // A refused pimi's classes don't count as taken: the next pimi with the same class still loads.
    @Test
    void aRefusedPimisClasses_dontBlockALaterPimi() throws IOException {
        new WorkspaceManifest("home", List.of("diary", "notes")).writeTo(workspacesDir.resolve("home.properties"));
        trustedPimi("diary", Map.of(
                "com/knoden/aisl/generated/JournalSkill.class", "",
                "org/example/greeting/Greeter.class", ""));
        trustedPimi("notes", Map.of("com/knoden/aisl/generated/JournalSkill.class", ""));

        run();

        assertThat(onClassPath("diary")).isFalse();
        assertThat(onClassPath("notes")).isTrue();
    }

    private String marker(String pimiId) throws IOException {
        try (var in = Thread.currentThread().getContextClassLoader().getResourceAsStream("pimi-marker/" + pimiId + ".txt")) {
            return in == null ? null : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }
}
