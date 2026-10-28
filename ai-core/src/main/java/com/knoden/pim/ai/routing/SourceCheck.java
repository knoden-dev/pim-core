package com.knoden.pim.ai.routing;

/**
 * Whether what was looked up answers the question: the sentence that does, copied from a passage,
 * with that passage's citation; or neither, when nothing looked up answers it.
 */
public record SourceCheck(String citation, String sentence) {

    /** Nothing looked up answers the question. */
    public static final SourceCheck NOT_FOUND = new SourceCheck(null, null);

    public boolean answered() {
        return sentence != null;
    }
}
