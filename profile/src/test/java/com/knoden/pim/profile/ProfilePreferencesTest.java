package com.knoden.pim.profile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ProfilePreferencesTest {

    @TempDir
    Path tempDir;

    @Test
    void readFrom_missingFile_returnsEmpty() {
        assertThat(ProfilePreferences.readFrom(tempDir.resolve("nope.properties"))).isEmpty();
    }

    @Test
    void readFrom_wrongVersion_returnsEmpty() throws IOException {
        Path path = tempDir.resolve("profiles.properties");
        Files.writeString(path, "pim.profile.version=99\n");

        assertThat(ProfilePreferences.readFrom(path)).isEmpty();
    }

    @Test
    void readFrom_corruptedCount_returnsEmptyRatherThanThrowing() throws IOException {
        // Regression: a hand-edited or corrupted pim.profile.count used to throw
        // NumberFormatException uncaught, crashing the profile picker (which runs before Spring
        // even starts) instead of degrading the same way a missing/unreadable file already does.
        Path path = tempDir.resolve("profiles.properties");
        Files.writeString(path, "pim.profile.version=1\npim.profile.count=not-a-number\n");

        assertThat(ProfilePreferences.readFrom(path)).isEmpty();
    }

    @Test
    void writeThenReadFrom_roundTripsProfilesAndActiveId() throws IOException {
        Path path = tempDir.resolve("profiles.properties");
        ProfilePreferences prefs = ProfilePreferences.empty()
                .withActiveProfile(new Profile("sam", "Sam"))
                .withActiveProfile(new Profile("alex", "Alex"));

        prefs.writeTo(path);
        Optional<ProfilePreferences> read = ProfilePreferences.readFrom(path);

        assertThat(read).isPresent();
        assertThat(read.get().activeProfileId()).isEqualTo("alex");
        assertThat(read.get().profiles()).containsExactly(new Profile("sam", "Sam"), new Profile("alex", "Alex"));
    }

    @Test
    void withActiveProfile_reAddingAnExistingId_movesItToActiveWithoutDuplicating() {
        ProfilePreferences prefs = ProfilePreferences.empty()
                .withActiveProfile(new Profile("sam", "Sam"))
                .withActiveProfile(new Profile("alex", "Alex"))
                .withActiveProfile(new Profile("sam", "Sam"));

        assertThat(prefs.profiles()).containsExactly(new Profile("alex", "Alex"), new Profile("sam", "Sam"));
        assertThat(prefs.activeProfileId()).isEqualTo("sam");
    }
}
