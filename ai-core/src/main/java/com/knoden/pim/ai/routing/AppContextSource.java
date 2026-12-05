package com.knoden.pim.ai.routing;

import java.util.List;

/**
 * An app's own saved material, searched by PIM itself for every question asked in that app, rather
 * than only when the model calls the app's search tool; what it finds is given with the question,
 * each passage with its citation, and the app's tools stay offered. Editions provide them; pim-core
 * declares none. The app-context counterpart of {@link SavedSource}.
 * <p>
 * Asked "what should I pack for Lisbon?" in Documents, with a packing list for that trip indexed,
 * the model called no tool and gave general packing advice; "what does my packing list say?" it
 * searched for (demo walk-through, 2026-12-05).
 */
public interface AppContextSource {

    /** The app (its module id, e.g. "documents") whose questions this source is searched for. */
    String context();

    /**
     * The passages that best answer any of {@code wordings} (the user's question; with the previous
     * question), best first. Empty when nothing is close enough or the search failed: a source never
     * fails the turn.
     */
    List<SourcePassage> lookUp(List<String> wordings);
}
