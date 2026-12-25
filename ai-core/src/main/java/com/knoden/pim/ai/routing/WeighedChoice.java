package com.knoden.pim.ai.routing;

/**
 * What the user's own records say for and against a choice (see {@link ChoiceWeigher}): either words
 * that rule it out, or a wish and a worry that make it a close call. The quotes are the user's saved
 * words; what isn't there is null.
 *
 * @param ruledOutBy the words that settle it against the change ("no hiking until 15 January")
 * @param wish       what they want or miss that the change would give them
 * @param worry      what scares or worries them about it
 * @param change     what to do if the wish matters most ("take the Harbor Books job")
 * @param stay       what to do if the worry matters most ("stay at Northwind")
 */
public record WeighedChoice(String ruledOutBy, String wish, String worry, String change, String stay) {

    /** Whether the records pull both ways and nothing in them settles it. */
    public boolean close() {
        return ruledOutBy == null;
    }
}
