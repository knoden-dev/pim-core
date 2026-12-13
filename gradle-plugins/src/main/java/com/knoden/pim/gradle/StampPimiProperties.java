package com.knoden.pim.gradle;

import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.provider.Provider;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;

/**
 * Appends the pimi's ranges to the processed pimi.properties, and refuses one written by hand: the
 * build states them, so they always match what the pimi was built on.
 */
final class StampPimiProperties implements Action<Task> {

    private final File properties;
    private final Provider<Map<String, String>> stamped;

    StampPimiProperties(File properties, Provider<Map<String, String>> ranges) {
        this.properties = properties;
        this.stamped = ranges;
    }

    @Override
    public void execute(Task task) {
        if (!properties.isFile()) {
            throw new IllegalStateException("A pimi needs src/main/resources/pimi.properties (id, name, version=@version@)");
        }
        Map<String, String> ranges = stamped.get();
        try {
            List<String> typed = Files.readAllLines(properties.toPath()).stream()
                    .filter(line -> ranges.keySet().stream().anyMatch(key -> line.strip().startsWith(key + "=")
                            || line.strip().startsWith(key.replace("-min", "-max") + "=")))
                    .toList();
            if (!typed.isEmpty()) {
                throw new IllegalStateException("pimi.properties sets " + typed + " by hand: the build stamps the ranges");
            }
            ranges.forEach((key, value) -> {
                if (!PimiRules.BOUND.matcher(value).matches()) {
                    throw new IllegalStateException(key + " '" + value + "' isn't a release version");
                }
            });
            StringBuilder stamp = new StringBuilder();
            ranges.entrySet()
                    .forEach(range -> stamp.append(range.getKey()).append('=').append(range.getValue()).append('\n'));
            Files.writeString(properties.toPath(), stamp.toString(), StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
