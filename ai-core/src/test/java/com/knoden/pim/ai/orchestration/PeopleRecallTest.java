package com.knoden.pim.ai.orchestration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

/** A question naming someone gets the records about them (see AskedPeople), newest first, cut short. */
class PeopleRecallTest {

    private static Document record(String id, String text, LocalDate day, List<String> people) {
        return Document.builder().id(id).text(text).metadata(day == null
                ? Map.of("people", people)
                : Map.of("people", people, "firstDay", day.toEpochDay(), "lastDay", day.toEpochDay())).build();
    }

    @Test
    void theNewestComeFirst_andThoseWithoutADayLast() {
        Document september = record("s", "Email from Marta in September", LocalDate.of(2026, 9, 3), List.of("marta"));
        Document today = record("t", "Email I sent to Marta today", LocalDate.of(2026, 12, 10), List.of("marta"));
        Document undated = record("u", "Contact: Marta Lindstrom", null, List.of("marta"));
        Document november = record("n", "Email I sent to Marta in November", LocalDate.of(2026, 11, 20), List.of("marta"));

        assertThat(DefaultAiOrchestrationService.newestFirst(List.of(september, undated, today, november), LocalDate.of(2026, 12, 10), 3))
                .extracting(Document::getId).containsExactly("t", "n", "s");
    }

    @Test
    void theRecordsAboutThem_areGivenWithTheirDays_cutShort_andNamed() {
        String prompt = DefaultAiOrchestrationService.withPeople("What do I email Marta about?", List.of("marta", "about"),
                List.of(record("t", "Email I sent on 2026-12-10 to Marta Lindstrom - subject: Re: Extension " + "x".repeat(500),
                        LocalDate.of(2026, 12, 10), List.of("marta", "lindstrom"))), LocalDate.of(2026, 12, 10));

        assertThat(prompt)
                .contains("The newest of what the user's apps saved about Marta (1 record, each cut short; today is 2026-12-10 (Thursday))")
                .contains("[2026-12-10 (Thursday)] Email I sent on 2026-12-10 to Marta Lindstrom - subject: Re: Extension")
                .contains("...")
                .doesNotContain("x".repeat(400))
                .contains("say which one each answer is about");
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    @Test
    void whatIsComingUp_isGivenApart_neverAsTheLastContact() {
        Document lunch = record("l", "Appointment: Lunch with Victor Hale", LocalDate.of(2027, 1, 6), List.of("victor", "hale"));
        Document coffee = record("c", "Appointment: Coffee with Mr. Hale", LocalDate.of(2026, 12, 17), List.of("hale"));

        String prompt = DefaultAiOrchestrationService.withPeople("When did I last talk with Mr. Hale?", List.of("hale"),
                List.of(coffee, lunch), TODAY);

        assertThat(prompt).containsSubsequence("Up to today, newest first:", "Coffee with Mr. Hale", "Still to come", "Lunch with Victor Hale");
        assertThat(DefaultAiOrchestrationService.withPeople("q", List.of("hale"), List.of(lunch), TODAY))
                .contains("Up to today, newest first:\n(nothing)");
    }

    @Test
    void aFullCalendarAhead_leavesRoomForThePast_andTheSoonestComeFirst() {
        List<Document> records = new java.util.ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            records.add(record("f" + i, "Meeting", TODAY.plusDays(i), List.of("ana")));
            records.add(record("p" + i, "Email", TODAY.minusDays(i - 1), List.of("ana")));
        }
        assertThat(DefaultAiOrchestrationService.newestFirst(records, TODAY, 4)).extracting(Document::getId)
                .containsExactly("p1", "p2", "f1", "f2");
        assertThat(DefaultAiOrchestrationService.newestFirst(records.stream().filter(r -> r.getId().startsWith("f")).toList(), TODAY, 4))
                .extracting(Document::getId).containsExactly("f1", "f2", "f3", "f4");
    }
}
