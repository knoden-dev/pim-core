package com.knoden.pim.profile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfileSweepTest {

    @AfterEach
    void clear() {
        ProfileContext.clear();
    }

    @Test
    void runsTheWorkOncePerProfile_withThatProfileBound() {
        List<String> seen = new ArrayList<>();

        ProfileSweep.of(() -> List.of("sam", "alex")).forEachProfile(() -> seen.add(ProfileContext.get()));

        assertThat(seen).containsExactly("sam", "alex");
        assertThat(ProfileContext.get()).isNull();
    }

    @Test
    void readsTheProfilesEachTimeItRuns() {
        List<String> profiles = new ArrayList<>(List.of("sam"));
        ProfileSweep sweep = ProfileSweep.of(() -> profiles);
        profiles.add("alex");
        List<String> seen = new ArrayList<>();

        sweep.forEachProfile(() -> seen.add(ProfileContext.get()));

        assertThat(seen).containsExactly("sam", "alex");
    }

    @Test
    void oneProfilesFailure_doesNotStopTheOthers() {
        List<String> seen = new ArrayList<>();

        ProfileSweep.of(() -> List.of("sam", "alex")).forEachProfile(() -> {
            if ("sam".equals(ProfileContext.get())) {
                throw new IllegalStateException("boom");
            }
            seen.add(ProfileContext.get());
        });

        assertThat(seen).containsExactly("alex");
        assertThat(ProfileContext.get()).isNull();
    }

    @Test
    void restoresAProfileTheThreadAlreadyHad() {
        ProfileContext.set("owner");

        ProfileSweep.of(() -> List.of("sam")).forEachProfile(() -> assertThat(ProfileContext.get()).isEqualTo("sam"));

        assertThat(ProfileContext.get()).isEqualTo("owner");
    }

    @Test
    void theApplicationProfile_runsOnce_bindingNothing() {
        List<String> seen = new ArrayList<>();

        ProfileSweep.APPLICATION_PROFILE.forEachProfile(() -> seen.add(String.valueOf(ProfileContext.get())));

        assertThat(seen).containsExactly("null");
    }

    @Test
    void runAs_restoresEvenWhenTheWorkThrows() {
        assertThatThrownBy(() -> ProfileContext.runAs("sam", () -> {
            throw new IllegalArgumentException("boom");
        })).hasMessage("boom");

        assertThat(ProfileContext.get()).isNull();
    }
}
