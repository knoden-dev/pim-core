package com.knoden.pim.ai.routing;

/** What a {@link WorldSource} found: the text, and how a reply names it ("Wikipedia: Seaford, Delaware"). */
public record SourcePassage(String citation, String text) {
}
