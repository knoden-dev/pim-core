package com.knoden.pim.events.messages;

import java.util.List;
import java.util.UUID;

/**
 * The nav bar's usage ranking: which apps a person uses most get the bar's few buttons (the rest are
 * under its More menu). A client reports every switch into an app ({@link Recorded}) and asks for
 * the ranking once, at sign-in ({@link RankingRequested}), so the bar is ranked then and never
 * reshuffles while the person works. Counted per profile by the storage module (StorageMessage.RecordUsage,
 * RankUsage), which apps-runtime's usage Messenger asks.
 */
public sealed interface UsageMessage extends EventMessage
        permits UsageMessage.Recorded, UsageMessage.RankingRequested, UsageMessage.RankedModules {

    /** Client -&gt; engine, fire-and-forget: the person just switched into this app. */
    record Recorded(String moduleId) implements UsageMessage, ClientRequest {}

    /** Client -&gt; engine, at sign-in: the person's ranking, please; answered by {@link RankedModules}. */
    record RankingRequested(UUID correlationId) implements UsageMessage, ClientRequest {}

    /**
     * Engine -&gt; the asking client: the person's apps, most used first (only those used lately).
     * It reaches every session of the person; only the one that asked ({@code correlationId})
     * applies it.
     */
    record RankedModules(UUID correlationId, List<String> moduleIds) implements UsageMessage {}
}
