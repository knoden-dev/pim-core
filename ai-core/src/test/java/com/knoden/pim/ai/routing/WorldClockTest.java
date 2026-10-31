package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class WorldClockTest {

    // 09:18 on a Thursday in New York, daylight saving time (UTC-4).
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 10, 29, 9, 18, 0, 0, ZoneId.of("America/New_York"));

    @Test
    void theTimeHere_always() {
        assertThat(WorldClock.note("what time is it?", NOW))
                .startsWith("The time here is 09:18 Thursday (time zone America/New_York).")
                .doesNotContain(" there now");
    }

    @Test
    void aNamedCity_getsItsTimeAndTheDifference_workedOutHere() {
        assertThat(WorldClock.note("what time is it in Tokyo?", NOW))
                .contains("Tokyo is 13 hours ahead of here: it is 22:18 Thursday there now.");
        assertThat(WorldClock.note("what time is it in los angeles?", NOW))
                .contains("Los Angeles is 3 hours behind here: it is 06:18 Thursday there now.");
    }

    @Test
    void halfHourZones_andTheNextDay() {
        assertThat(WorldClock.note("and in Kolkata?", NOW.withHour(20)))
                .contains("Kolkata is 9:30 hours ahead of here: it is 05:48 Friday there now.");
    }

    @Test
    void severalCities_onceEach_longestNameFirst() {
        String note = WorldClock.note("if it's 3pm in New York, what time is it in London and london?", NOW);
        assertThat(note).contains("New York is on the same time as here: it is 09:18 Thursday there now.")
                .contains("London is 4 hours ahead of here: it is 13:18 Thursday there now.");
        assertThat(note.split("London is", -1)).hasSize(2);
    }

    @Test
    void statesCitiesAndCountries_withoutTheirOwnEntry_areKnownByTheirOwnName() {
        assertThat(WorldClock.note("what time is it in London if it's 3pm here in Delaware?", NOW))
                .contains("Delaware is on the same time as here: it is 09:18 Thursday there now.")
                .contains("London is 4 hours ahead of here");
        assertThat(WorldClock.note("what time is it in Seattle?", NOW))
                .contains("Seattle is 3 hours behind here: it is 06:18 Thursday there now.");
        assertThat(WorldClock.note("is it night in Japan?", NOW))
                .contains("Japan is 13 hours ahead of here");
        assertThat(WorldClock.note("and in Washington, D.C.?", NOW))
                .contains("Washington, D.C. is on the same time as here");
    }

    @Test
    void theLongestNameWins_insideAnother() {
        String note = WorldClock.note("what time is it in West Virginia and Indiana?", NOW);
        assertThat(note).contains("West Virginia is on the same time as here")
                .contains("Indiana is on the same time as here")
                .doesNotContain(". India is").doesNotContain(". Virginia is");
    }

    @Test
    void everyTableEntry_namesARealZone() {
        WorldClock.ALSO.values().forEach(zone -> assertThat(java.time.ZoneId.of(zone)).isNotNull());
    }

    @Test
    void timeQuestions_areKnownByTheirWords() {
        assertThat(WorldClock.asksTheTime("what time is it where my sister lives?")).isTrue();
        assertThat(WorldClock.asksTheTime("what's the time difference with Lisbon?")).isTrue();
        assertThat(WorldClock.asksTheTime("how much time do I need to bake bread?")).isFalse();
    }

    @Test
    void dateQuestions_areTheWholeQuestion() {
        for (String asked : java.util.List.of("what year is it?", "What's the date today?", "what day is it",
                "what is today's date?", "what's today?", "today's date", "what month is it now?",
                "hey, what day of the week is it?", "is it Friday today?", "what’s the current year?")) {
            assertThat(WorldClock.asksTheDate(asked)).as(asked).isTrue();
        }
        for (String asked : java.util.List.of("what year did World War II end?", "what day is the election?",
                "what date is Easter next year?", "what is the year of the dragon?", "what time is it in Tokyo?")) {
            assertThat(WorldClock.asksTheDate(asked)).as(asked).isFalse();
        }
    }

    @Test
    void everydayWords_areNotZones() {
        assertThat(WorldClock.note("how many hours until Easter if I wake up at 7 heading west?", NOW))
                .doesNotContain(" there now");
    }
}
