package com.knoden.pim.storage.usage;

import java.util.List;

/**
 * How much the current profile has used each app lately, for the nav bar's ranking: every switch
 * into an app counts for that day, and the ranking adds up the last
 * {@value BaseUsageCounts#WINDOW_DAYS} days. Per profile, in that profile's own storage. A Worker:
 * no event bus - other modules reach it through {@code StorageMessage.RecordUsage} and
 * {@code RankUsage}, answered by the storage Messenger (as in PIM, where storage kept usage).
 */
public interface UsageCounts {

    /** The current profile just switched into {@code moduleId}. */
    void record(String moduleId);

    /** The current profile's apps, most used lately first; only apps used in the window. */
    List<String> ranking();
}
