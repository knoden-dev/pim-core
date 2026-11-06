package com.knoden.pim.ai;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** A skill's reply may leave its follow-up questions, or one of them, out (found with a remote model, 2026-11-05). */
class SkillFollowUpsTest {

    @Test
    void missingFollowUpsAreNone() {
        assertThat(DefaultAiEventService.present(null)).isEmpty();
        assertThat(DefaultAiEventService.present(Arrays.asList("When?", null, "Where?"))).containsExactly("When?", "Where?");
    }
}
