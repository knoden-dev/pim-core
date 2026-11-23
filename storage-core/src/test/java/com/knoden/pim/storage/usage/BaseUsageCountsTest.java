package com.knoden.pim.storage.usage;

import com.knoden.pim.storage.StorageService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class BaseUsageCountsTest {

    /** One profile's storage, in memory. */
    private static final class Store implements StorageService {
        final Map<String, byte[]> data = new HashMap<>();

        @Override
        public int store(String key, byte[] bytes) {
            data.put(key, bytes);
            return 1;
        }

        @Override
        public int update(String key, byte[] bytes) {
            if (!data.containsKey(key)) return 0;
            data.put(key, bytes);
            return 1;
        }

        @Override
        public Optional<byte[]> retrieveData(String key) {
            return Optional.ofNullable(data.get(key));
        }
    }

    private static final class MovableClock extends Clock {
        Instant now = Instant.parse("2026-11-01T12:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final Store store = new Store();
    private final MovableClock clock = new MovableClock();
    private final UsageCounts usage = new BaseUsageCounts(() -> store, clock) {};

    @Test
    void theMostUsedComeFirst_aTieGoesToTheMoreRecent() {
        usage.record("notes");
        usage.record("diary");
        usage.record("diary");
        usage.record("mail");
        clock.now = clock.now.plusSeconds(86_400);
        usage.record("notes");
        usage.record("calendar");
        usage.record("calendar");

        // diary 2 (yesterday), calendar 2 (today), notes 2 (both days, today latest), mail 1
        assertThat(usage.ranking()).containsExactly("calendar", "notes", "diary", "mail");
    }

    @Test
    void onlyTheLastFourWeeksCount() {
        for (int i = 0; i < 5; i++) usage.record("finance");
        clock.now = clock.now.plusSeconds(86_400L * BaseUsageCounts.WINDOW_DAYS);
        usage.record("notes");

        assertThat(usage.ranking()).containsExactly("notes");
        assertThat(new String(store.data.get(BaseUsageCounts.KEY), StandardCharsets.UTF_8)).doesNotContain("finance");
    }

    @Test
    void nothingUsed_orNoStorage_isAnEmptyRanking() {
        assertThat(usage.ranking()).isEmpty();
        UsageCounts noStorage = new BaseUsageCounts(() -> null, clock) {};
        noStorage.record("notes");
        assertThat(noStorage.ranking()).isEmpty();
    }

    @Test
    void aDamagedLineIsSkipped_theRestStillCounts() {
        store.store(BaseUsageCounts.KEY, "notes\t2026-11-01\t3\ngarbage\nmail\tnot-a-day\t2\ndiary\t2026-11-01\tx");

        assertThat(usage.ranking()).containsExactly("notes");
    }

    @Test
    void noMoreThanTheCapOfApps() {
        for (int i = 0; i < BaseUsageCounts.MAX_APPS + 5; i++) usage.record("app" + i);

        assertThat(usage.ranking()).hasSize(BaseUsageCounts.MAX_APPS);
    }
}
