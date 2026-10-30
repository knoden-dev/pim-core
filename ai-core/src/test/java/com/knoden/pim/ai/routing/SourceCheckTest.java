package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SourceCheckTest {

    private static final SourceCheck NIXON = new SourceCheck("Wikipedia: Apollo 11",
            "They spoke with President Richard Nixon, who was in the White House.", "President Richard Nixon");

    @Test
    void aReplyContradictingTheSource_doesNotGiveIt() {
        // Live, 2026-10-29: the model's own memory over the sentence found.
        String asked = "who was president of the United States when the Moon landing happened?";
        assertThat(NIXON.givenIn("The president when the Moon landing occurred was Lyndon B. Johnson.", asked)).isFalse();
        assertThat(NIXON.givenIn("Richard Nixon was president when Apollo 11 landed.", asked)).isTrue();
    }

    @Test
    void everyNumberMustBeThere_writtenWithOrWithoutSeparators() {
        var population = new SourceCheck("Wikidata: Seaford, Delaware", "population: 7,957 (2020)", "7,957");
        assertThat(population.givenIn("Seaford had 7957 people in 2020.", "how many people live in Seaford?")).isTrue();
        assertThat(population.givenIn("Seaford has about 8,000 people.", "how many people live in Seaford?")).isFalse();
        var founded = new SourceCheck("Wikipedia: Delaware", "Delaware ratified it on December 7, 1787.", "December 7, 1787");
        assertThat(founded.givenIn("It became a state on December 7, 1787.", "when did Delaware become a state?")).isTrue();
        assertThat(founded.givenIn("It became a state in 1787.", "when did Delaware become a state?")).isFalse();
    }

    @Test
    void withoutAnAnswer_anyReplyPasses() {
        assertThat(new SourceCheck("Wikipedia: Mars", "Mars has two moons.").givenIn("Mars has two moons.", "how many moons does Mars have?")).isTrue();
    }
}
