package com.knoden.pim.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Today's AI requests, for each person and in all, against {@link AiUsageLimits}. A day is the
 * server's own calendar day. The counts are kept in memory, and handed to the edition after each
 * request so it can keep them over a restart ({@link AiUsageLimits#keptCounts}); they're keyed by
 * signed-in profiles only, so there are never more entries than accounts.
 */
public class AiUsageCounter {

    private static final Logger log = LoggerFactory.getLogger(AiUsageCounter.class);

    private final AiUsageLimits limits;
    private final Clock clock;
    private LocalDate day;
    private int total;
    private final Map<String, Integer> byPerson = new HashMap<>();
    private final Set<String> reported = new HashSet<>();

    public AiUsageCounter(AiUsageLimits limits, Clock clock) {
        this.limits = limits;
        this.clock = clock;
        this.day = LocalDate.now(clock);
        restore();
    }

    /** Takes up the day's counts where the edition kept them; a broken store starts the day again. */
    private void restore() {
        try {
            limits.keptCounts(day).forEach((profileId, count) -> {
                if (profileId == null || count == null || count < 0) return;
                if (AiUsageLimits.TOTAL.equals(profileId)) {
                    total = count;
                } else {
                    byPerson.put(profileId, count);
                }
            });
        } catch (RuntimeException e) {
            log.warn("Couldn't read the kept AI counts ({}); counting today from zero", e.getClass().getSimpleName());
        }
    }

    /**
     * Counts one request for {@code profileId}, or refuses it with a message written for them.
     *
     * @param profileId the signed-in person, or null: work no one signed in for counts in the total only
     * @throws UserAiServiceProblem when today's limit for this person or the server is reached
     */
    void take(String profileId) {
        boolean server;
        boolean first;
        synchronized (this) {
            rollOver();
            int perPerson = limits.perPersonPerDay();
            int all = limits.totalPerDay();
            int mine = profileId == null ? 0 : byPerson.getOrDefault(profileId, 0);
            server = all > 0 && total >= all;
            boolean personal = !server && profileId != null && perPerson > 0 && mine >= perPerson;
            if (!server && !personal) {
                total++;
                if (profileId != null) {
                    byPerson.put(profileId, mine + 1);
                }
                keep();
                return;
            }
            first = reported.add((server ? "total:" : "person:") + profileId);
        }
        if (first) {
            log.warn(server ? "Today's AI limit for the server is reached (first refused for {})"
                    : "Today's AI limit is reached for profile {}", profileId);
            limits.refused(profileId, server);
        }
        throw new UserAiServiceProblem(server
                ? "This server has reached today's AI limit. Try again tomorrow."
                : "You've used today's AI requests on this server. They're available again tomorrow.", null);
    }

    /** @return the AI requests answered today, in all */
    public synchronized int usedToday() {
        rollOver();
        return total;
    }

    /** @return the AI requests answered today for {@code profileId} */
    public synchronized int usedToday(String profileId) {
        rollOver();
        return byPerson.getOrDefault(profileId, 0);
    }

    /** Hands the counts to the edition to keep; a failure there never refuses the request. */
    private void keep() {
        Map<String, Integer> counts = new HashMap<>(byPerson);
        counts.put(AiUsageLimits.TOTAL, total);
        try {
            limits.countsChanged(day, Map.copyOf(counts));
        } catch (RuntimeException e) {
            log.warn("Couldn't keep the AI counts ({})", e.getClass().getSimpleName());
        }
    }

    private void rollOver() {
        LocalDate today = LocalDate.now(clock);
        if (!today.equals(day)) {
            day = today;
            total = 0;
            byPerson.clear();
            reported.clear();
            restore();
        }
    }
}
