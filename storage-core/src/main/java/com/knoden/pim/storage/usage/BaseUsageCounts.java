package com.knoden.pim.storage.usage;

import com.knoden.pim.storage.StorageService;
import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Usage counts in the current profile's storage (StorageService, whose rows belong to the profile)
 * under {@value #KEY}: one line per app and day, {@code <app>\t<yyyy-mm-dd>\t<count>}, days older
 * than the window dropped at every write. Most used first; a tie goes to the app used more recently,
 * then to its name. At most {@value #MAX_APPS} apps are kept, so a client can't grow it without
 * bound (the sender only records apps that are active anyway).
 */
@Slf4j
public abstract class BaseUsageCounts implements UsageCounts {

    static final String KEY = "pim.app-usage";
    static final int WINDOW_DAYS = 28;
    static final int MAX_APPS = 64;

    private final Supplier<StorageService> storage;
    private final Clock clock;

    protected BaseUsageCounts(Supplier<StorageService> storage, Clock clock) {
        this.storage = storage;
        this.clock = clock;
    }

    @Override
    public synchronized void record(String moduleId) {
        StorageService store = storage.get();
        if (store == null || moduleId == null || moduleId.isBlank()) {
            return;
        }
        Map<String, Map<LocalDate, Integer>> counts = load(store);
        if (!counts.containsKey(moduleId) && counts.size() >= MAX_APPS) {
            return;
        }
        counts.computeIfAbsent(moduleId, id -> new TreeMap<>()).merge(LocalDate.now(clock), 1, Integer::sum);
        String text = format(counts);
        if (store.update(KEY, text) == 0) {
            store.store(KEY, text);
        }
    }

    @Override
    public synchronized List<String> ranking() {
        StorageService store = storage.get();
        if (store == null) {
            return List.of();
        }
        Map<String, Map<LocalDate, Integer>> counts = load(store);
        Comparator<String> mostUsed = Comparator.comparingInt((String id) -> total(counts.get(id))).reversed();
        Comparator<String> recent = Comparator.comparing((String id) -> latest(counts.get(id))).reversed();
        return counts.keySet().stream().sorted(mostUsed.thenComparing(recent).thenComparing(Comparator.naturalOrder())).toList();
    }

    /** The saved counts within the window; a damaged line is skipped, never fatal. */
    private Map<String, Map<LocalDate, Integer>> load(StorageService store) {
        LocalDate oldest = LocalDate.now(clock).minusDays(WINDOW_DAYS - 1L);
        Map<String, Map<LocalDate, Integer>> counts = new HashMap<>();
        String text;
        try {
            text = store.retrieveText(KEY).orElse("");
        } catch (RuntimeException e) {
            log.warn("Couldn't read the app usage ({})", e.getClass().getSimpleName());
            return counts;
        }
        for (String line : text.split("\n")) {
            String[] parts = line.split("\t");
            if (parts.length != 3) continue;
            try {
                LocalDate day = LocalDate.parse(parts[1]);
                int count = Integer.parseInt(parts[2]);
                if (!day.isBefore(oldest) && count > 0) {
                    counts.computeIfAbsent(parts[0], id -> new TreeMap<>()).merge(day, count, Integer::sum);
                }
            } catch (DateTimeParseException | NumberFormatException e) {
                // a damaged line: skipped
            }
        }
        return counts;
    }

    private static String format(Map<String, Map<LocalDate, Integer>> counts) {
        return counts.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .flatMap(app -> app.getValue().entrySet().stream()
                        .map(day -> app.getKey() + "\t" + day.getKey() + "\t" + day.getValue()))
                .collect(Collectors.joining("\n"));
    }

    private static int total(Map<LocalDate, Integer> days) {
        return days.values().stream().mapToInt(Integer::intValue).sum();
    }

    private static LocalDate latest(Map<LocalDate, Integer> days) {
        return days.keySet().stream().max(Comparator.naturalOrder()).orElse(LocalDate.MIN);
    }
}
