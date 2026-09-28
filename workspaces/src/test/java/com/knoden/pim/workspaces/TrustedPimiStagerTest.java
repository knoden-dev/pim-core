package com.knoden.pim.workspaces;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TrustedPimiStagerTest {

    @TempDir
    Path tempDir;

    @Test
    void matchingChecksum_returnsAPrivateCopy() throws IOException {
        Path pimi = PimiTestPackages.write(tempDir, "notes");
        TrustedPimiStager stager = new TrustedPimiStager(Map.of("notes", PimiTestPackages.sha256Hex(pimi)));

        Optional<Path> staged = stager.stage("notes", pimi);

        assertThat(staged).isPresent();
        assertThat(staged.get()).isNotEqualTo(pimi);
        assertThat(Files.readAllBytes(staged.get())).isEqualTo(Files.readAllBytes(pimi));
    }

    @Test
    void uppercaseChecksum_isAccepted() throws IOException {
        Path pimi = PimiTestPackages.write(tempDir, "notes");
        TrustedPimiStager stager = new TrustedPimiStager(Map.of("notes", PimiTestPackages.sha256Hex(pimi).toUpperCase()));

        assertThat(stager.stage("notes", pimi)).isPresent();
    }

    @Test
    void noConfiguredChecksum_isRefused() throws IOException {
        Path pimi = PimiTestPackages.write(tempDir, "notes");
        TrustedPimiStager stager = new TrustedPimiStager(Map.of());

        assertThat(stager.stage("notes", pimi)).isEmpty();
    }

    @Test
    void differentFile_isRefused() throws IOException {
        Path trusted = PimiTestPackages.write(tempDir.resolve("a"), "notes");
        String checksum = PimiTestPackages.sha256Hex(trusted);
        Path tampered = PimiTestPackages.write(tempDir.resolve("b"), "notes");
        Files.write(tampered, new byte[] {1}, java.nio.file.StandardOpenOption.APPEND);
        TrustedPimiStager stager = new TrustedPimiStager(Map.of("notes", checksum));

        assertThat(stager.stage("notes", tampered)).isEmpty();
    }

    // A checksum is bound to its id: one trusted pimi can't be installed under another's name.
    @Test
    void checksumOfAnotherPimi_isRefused() throws IOException {
        Path notes = PimiTestPackages.write(tempDir, "notes");
        TrustedPimiStager stager = new TrustedPimiStager(Map.of("diary", PimiTestPackages.sha256Hex(notes)));

        assertThat(stager.stage("notes", notes)).isEmpty();
    }

    @Test
    void malformedConfiguredChecksum_isRefused() throws IOException {
        Path pimi = PimiTestPackages.write(tempDir, "notes");
        TrustedPimiStager stager = new TrustedPimiStager(Map.of("notes", "not-a-checksum"));

        assertThat(stager.stage("notes", pimi)).isEmpty();
    }
}
