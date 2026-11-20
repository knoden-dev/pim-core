package com.knoden.pim.ai.vector;

/**
 * Worker: what the acting profile saved in PIM that comes closest to some words, as a few short
 * lines for an app's skill to read (see {@code SkillMessage}: a skill that declares the
 * {@value #SKILL_PARAM} param gets them). Unaware of the event bus.
 */
public interface SavedMemoryRecall {

    /** The name of the skill param the AI module fills with {@link #closestTo}. */
    String SKILL_PARAM = "saved";

    /**
     * Up to a few of the profile's saved memories closest to {@code words}, one per line starting
     * "- ", each cut short; empty when nothing matches, there are no words, or there is no store.
     */
    String closestTo(String words);
}
