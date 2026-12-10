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

        assertThat(DefaultAiOrchestrationService.newestFirst(List.of(september, undated, today, november), 3))
                .extracting(Document::getId).containsExactly("t", "n", "s");
    }

    @Test
    void theRecordsAboutThem_areGivenWithTheirDays_cutShort_andNamed() {
        String prompt = DefaultAiOrchestrationService.withPeople("What do I email Marta about?", List.of("marta", "about"),
                List.of(record("t", "Email I sent on 2026-12-10 to Marta Lindstrom - subject: Re: Extension " + "x".repeat(500),
                        LocalDate.of(2026, 12, 10), List.of("marta", "lindstrom"))));

        assertThat(prompt)
                .contains("The newest of what the user's apps saved about Marta (1 record, newest first, each cut short)")
                .contains("[2026-12-10 (Thursday)] Email I sent on 2026-12-10 to Marta Lindstrom - subject: Re: Extension")
                .contains("...")
                .doesNotContain("x".repeat(400))
                .contains("say which one each answer is about");
    }
}
