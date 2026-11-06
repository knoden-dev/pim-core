package com.knoden.pim.workspaces;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceManifestTest {

    @Test
    void writeThenRead_roundTripsIdAndPimiIds(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("work.properties");
        new WorkspaceManifest("work", List.of("task", "worklog", "plan")).writeTo(path);

        assertThat(WorkspaceManifest.readFrom(path, "fallback"))
                .contains(new WorkspaceManifest("work", List.of("task", "worklog", "plan")));
    }

    @Test
    void writeThenRead_keepsTheNameTheUserTyped(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("just-my-diary.properties");
        new WorkspaceManifest("just-my-diary", "Just my diary", List.of("diary")).writeTo(path);

        assertThat(WorkspaceManifest.readFrom(path, "fallback")).get()
                .extracting(WorkspaceManifest::name).isEqualTo("Just my diary");
    }

    // Manifests written before the name was stored (pim-desktop #5).
    @Test
    void readFrom_noName_isNamedAfterItsIdMadeReadable(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("just-my-diary.properties");
        java.nio.file.Files.writeString(path,
                "pim.workspace.version=1\npim.workspace.id=just-my-diary\npim.workspace.pimiIds=diary\n");

        assertThat(WorkspaceManifest.readFrom(path, "fallback")).get()
                .extracting(WorkspaceManifest::name).isEqualTo("Just my diary");
    }

    // PIM Desktop 0.20 to 0.22 rewrote such a manifest (adding a newly bundled app) with its id as
    // its name.
    @Test
    void readFrom_nameThatIsJustTheId_isNamedAfterItsIdMadeReadable(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("home.properties");
        java.nio.file.Files.writeString(path, "pim.workspace.version=1\npim.workspace.id=home\n"
                + "pim.workspace.name=home\npim.workspace.pimiIds=diary,notes\n");

        assertThat(WorkspaceManifest.readFrom(path, "fallback")).get()
                .extracting(WorkspaceManifest::name).isEqualTo("Home");
    }

    @Test
    void nameFromId_spacesTheWordsAndCapitalizesTheFirst() {
        assertThat(WorkspaceManifest.nameFromId("just-my-diary")).isEqualTo("Just my diary");
        assertThat(WorkspaceManifest.nameFromId("my-week-2")).isEqualTo("My week 2");
        assertThat(WorkspaceManifest.nameFromId("work")).isEqualTo("Work");
        assertThat(new WorkspaceManifest("work", List.of()).name()).isEqualTo("Work");
    }

    @Test
    void withPimiIds_keepsIdAndName() {
        assertThat(new WorkspaceManifest("work", "Work stuff", List.of("notes")).withPimiIds(List.of("notes", "plan")))
                .isEqualTo(new WorkspaceManifest("work", "Work stuff", List.of("notes", "plan")));
    }

    @Test
    void readFrom_missingFile_returnsEmpty(@TempDir Path tempDir) {
        assertThat(WorkspaceManifest.readFrom(tempDir.resolve("nope.properties"), "fallback")).isEmpty();
    }

    @Test
    void readFrom_unversionedOrCorruptFile_returnsEmpty(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("bad.properties");
        java.nio.file.Files.writeString(path, "pim.workspace.pimiIds=task,plan\n");

        assertThat(WorkspaceManifest.readFrom(path, "fallback")).isEmpty();
    }

    @Test
    void readFrom_missingIdInContent_fallsBackToGivenId(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("personal.properties");
        java.nio.file.Files.writeString(path,
                "pim.workspace.version=1\npim.workspace.pimiIds=diary,notes\n");

        assertThat(WorkspaceManifest.readFrom(path, "personal"))
                .contains(new WorkspaceManifest("personal", List.of("diary", "notes")));
    }

    @Test
    void writeThenRead_emptyPimiIds_roundTripsToEmptyList(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("empty.properties");
        new WorkspaceManifest("empty", List.of()).writeTo(path);

        assertThat(WorkspaceManifest.readFrom(path, "fallback"))
                .contains(new WorkspaceManifest("empty", List.of()));
    }

    @Test
    void sevenPimisFillAWorkspace_eightAreOverTheLimit() {
        WorkspaceManifest seven = new WorkspaceManifest("home", List.of("a", "b", "c", "d", "e", "f", "g"));
        assertThat(seven.full()).isTrue();
        assertThat(seven.overLimit()).isFalse();
        WorkspaceManifest eight = seven.withPimiIds(List.of("a", "b", "c", "d", "e", "f", "g", "h"));
        assertThat(eight.overLimit()).isTrue();
        assertThat(new WorkspaceManifest("home", List.of("a")).full()).isFalse();
    }
}
