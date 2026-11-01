package com.knoden.pim.ai.routing;

import java.util.List;

/**
 * Somewhere inside PIM the user's own saved material is searched (their documents, say) for a
 * question kept inside PIM, by PIM itself rather than by a tool the model may or may not call, and
 * what it finds is given with the recalled memories, each passage with its citation. Editions
 * provide them; pim-core declares none.
 * <p>
 * Asked "is our account review process enough for AC-2?" in PIM Assessor, gemma4 never called the
 * document search it was offered (0 of 3 runs), memory recall found nothing above its threshold in
 * the page-sized passage, and the reply said it had no policy to compare (2026-11-01).
 */
public interface SavedSource {

    /**
     * The passages that best answer any of {@code wordings} (the user's question; with the previous
     * question; with what a reference passage names), best first. Empty when nothing is close enough
     * or the search failed: a source never fails the turn.
     */
    List<SourcePassage> lookUp(List<String> wordings);
}
