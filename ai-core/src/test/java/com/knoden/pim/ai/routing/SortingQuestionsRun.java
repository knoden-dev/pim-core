package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sorts the hand-labeled questions in routing/sorting-questions.tsv with {@link ModelQuestionSorter}
 * on a real model and prints every miss: the measurement behind its prompt. Needs Ollama, so a
 * normal build skips it; {@code ./gradlew :ai-core:sortingQuestions} runs it (-PaiModel picks the
 * model, gemma4:latest by default; -PaiOllama another server). PIM Desktop's context size, so the
 * model the desktop has loaded is reused rather than loaded again.
 */
@Tag("live")
class SortingQuestionsRun {

    /** gemma4:latest sorts 152 of 154 (2026-10-29); a prompt change that loses more needs a look. */
    private static final int AT_LEAST = Integer.getInteger("pim.sorting.at-least", 152);

    @Test
    void sortsTheLabeledQuestions() throws IOException {
        String model = System.getProperty("pim.sorting.model", "gemma4:latest");
        OllamaChatModel chatModel = OllamaChatModel.builder()
                .ollamaApi(OllamaApi.builder().baseUrl(System.getProperty("pim.sorting.ollama", "http://localhost:11434")).build())
                .options(OllamaChatOptions.builder().model(model).numCtx(16384).build())
                .build();
        ModelQuestionSorter sorter = new ModelQuestionSorter(chatModel);

        List<String[]> questions = questions();
        List<String> misses = new ArrayList<>();
        for (String[] row : questions) {
            String label = row[0];
            String previous = row[1].isEmpty() ? null : row[1];
            String sorted = sorter.sort(row[2], previous)
                    .map(question -> question.kind().name().toLowerCase(Locale.ROOT)).orElse("(unsorted)");
            if (!sorted.equals(label)) {
                misses.add("  " + label + " sorted as " + sorted + ": "
                        + (previous == null ? "" : "(after \"" + previous + "\") ") + row[2]);
            }
        }
        int right = questions.size() - misses.size();
        System.out.println("[sorting] " + model + ": " + right + " of " + questions.size() + " right");
        misses.forEach(System.out::println);
        assertThat(right).as("questions sorted right").isGreaterThanOrEqualTo(AT_LEAST);
    }

    /** label, previous question (may be empty), question. */
    private static List<String[]> questions() throws IOException {
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                SortingQuestionsRun.class.getResourceAsStream("/routing/sorting-questions.tsv")), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank() && !line.startsWith("#")) {
                    rows.add(line.split("\t", -1));
                }
            }
        }
        return rows;
    }
}
