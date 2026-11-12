package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SourceCheckTest {

    private static final SourceCheck NIXON = new SourceCheck("Wikipedia: Apollo 11",
            "They spoke with President Richard Nixon, who was in the White House.", "President Richard Nixon");

    // Dry run, 2026-11-11: "most recent Nobel Literature" was answered from Wikipedia's 2024 article.
    @Test
    void anAnswerNamingOnlyOlderYears_isOutdated_forAQuestionAskingTheLatest() {
        var nobel = new SourceCheck("Wikipedia: 2024 Nobel Prize in Literature",
                "The 2024 Nobel Prize in Literature was awarded to Han Kang.", "Han Kang");
        String latest = "who won the most recent Nobel Prize in Literature?";

        assertThat(nobel.outdatedFor(latest, 2026)).isTrue();
        assertThat(nobel.outdatedFor("who won the latest Nobel prize for literature", 2026)).isTrue();
        assertThat(nobel.outdatedFor(latest, 2025)).isFalse(); // last year's is still recent
        assertThat(nobel.outdatedFor("who won the 2024 Nobel Prize in Literature?", 2026)).isFalse();
        assertThat(new SourceCheck("Wikipedia: Java (programming language)", "The latest version is Java 25.", "Java 25")
                .outdatedFor("what is the latest version of Java?", 2026)).isFalse(); // no year to judge by
        assertThat(SourceCheck.NOT_FOUND.outdatedFor(latest, 2026)).isFalse();
    }

    @Test
    void aReplyContradictingTheSource_doesNotGiveIt() {
        // Live, 2026-10-29: the model's own memory over the sentence found.
        String asked = "who was president of the United States when the Moon landing happened?";
        assertThat(NIXON.givenIn("The president when the Moon landing occurred was Lyndon B. Johnson.", asked)).isFalse();
        assertThat(NIXON.givenIn("Richard Nixon was president when Apollo 11 landed.", asked)).isTrue();
    }

    // Live, 2026-10-29: checking figures made three good answers worse (a newer population,
    // "meters" for "metre", another day's forecast), so only names are compared.
    @Test
    void figures_andAnswersWithoutANewName_areNotCompared() {
        var population = new SourceCheck("Wikipedia: Rehoboth Beach, Delaware",
                "As of the 2020 census, Rehoboth Beach had a population of 1,108.", "1,108");
        assertThat(population.givenIn("As of 2024, the population was 1,370.", "how many people live in Rehoboth Beach?")).isTrue();
        var height = new SourceCheck("Wikidata: Mount Everest", "elevation: 8,848.86 metre", "8,848.86 metre");
        assertThat(height.givenIn("Mount Everest is 8,848.86 meters high.", "how tall is Mount Everest?")).isTrue();
        var seat = new SourceCheck("Wikipedia: Sussex County, Delaware", "Its county seat is Georgetown.", "Georgetown");
        assertThat(seat.givenIn("The county seat is Georgetown.", "what is the county seat of Sussex County?")).isTrue();
        assertThat(seat.givenIn("The county seat is Lewes.", "what is the county seat of Sussex County?")).isFalse();
        var forecast = new SourceCheck("National Weather Service: Seaford, Delaware",
                "Thursday (Thursday, November 5): A chance of rain showers.", "Thursday, November 5");
        assertThat(forecast.givenIn("Tomorrow, Friday, the chance of rain is 2%.", "will it rain there tomorrow?")).isTrue();
    }

    @Test
    void withoutAnAnswer_anyReplyPasses() {
        assertThat(new SourceCheck("Wikipedia: Mars", "Mars has two moons.").givenIn("Mars has two moons.", "how many moons does Mars have?")).isTrue();
    }
}
