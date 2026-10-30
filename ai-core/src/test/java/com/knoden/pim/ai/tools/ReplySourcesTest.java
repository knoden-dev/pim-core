package com.knoden.pim.ai.tools;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReplySourcesTest {

    private static final String HARBOR = "Harbor Lane lease\nHarbor Lane lease\nTenant: Dana Reyes. Landlord: Harbor Lane "
            + "Properties.\nMonthly rent: $1,240, due on the 1st of each month.\nTerm: 1 November 2026 to 31 October 2027.";
    private static final String MILL = "Mill Road lease\nMill Road lease\nTenant: Sam Rivera.\nMonthly rent: $980, due on "
            + "the 5th of each month.";

    @Test
    void appendTo_listsEachRecordedSourceOnceInOrder() {
        ReplySources sources = new ReplySources();
        ToolContext context = new ToolContext(Map.of(ReplySources.TOOL_CONTEXT_KEY, sources));

        ReplySources.record(context, "Access Control Policy, page 3");
        ReplySources.record(context, "Access Control Policy, page 2");
        ReplySources.record(context, "Access Control Policy, page 3");

        assertThat(sources.appendTo("Remote access needs a hardware key.\n", "What does remote access need?"))
                .isEqualTo("Remote access needs a hardware key.\n\n"
                        + "Sources: Access Control Policy, page 3; Access Control Policy, page 2");
    }

    @Test
    void appendTo_withNothingRecordedOrABlankReply_leavesTheReplyAlone() {
        ReplySources sources = new ReplySources();
        assertThat(sources.appendTo("Hello.", "Hi")).isEqualTo("Hello.");

        sources.add("A, page 1");
        assertThat(sources.appendTo("  ", "Hi")).isEqualTo("  ");
    }

    @Test
    void record_withoutACollectorOrWithABlankSource_isANoOp() {
        ReplySources.record(null, "A, page 1");
        ReplySources.record(new ToolContext(Map.of()), "A, page 1");

        ReplySources sources = new ReplySources();
        ReplySources.record(new ToolContext(Map.of(ReplySources.TOOL_CONTEXT_KEY, sources)), " ");
        assertThat(sources.list()).isEmpty();
    }

    // Found live (gpt-oss:20b, 2026-10-24): the search returned the user's only lease for a
    // question about another one, and the "I don't have that" answer named it as its source.
    @Test
    void appendTo_anAnswerThatFoundNothing_namesNoSource() {
        ReplySources sources = new ReplySources();
        sources.add("Harbor Lane lease, lines 1-4", HARBOR);

        assertThat(sources.appendTo("I don't have any information about a Mill Road lease in your saved documents.",
                "What is the monthly rent on the Mill Road lease?"))
                .doesNotContain("Sources:");
        assertThat(sources.appendTo("I don't have that information saved.", "What is the annual premium on my car insurance?"))
                .doesNotContain("Sources:");
    }

    @Test
    void appendTo_namesOnlyTheSourcesTheAnswerDrawsOn() {
        ReplySources sources = new ReplySources();
        sources.add("Harbor Lane lease, lines 1-4", HARBOR);
        sources.add("Mill Road lease, lines 1-3", MILL);

        assertThat(sources.appendTo("The monthly rent on your lease is **$1,240**.", "How much is the monthly rent on my lease?"))
                .endsWith("\n\nSources: Harbor Lane lease, lines 1-4");
        assertThat(sources.appendTo("The rent for your lease at Harbor Lane is due on the 1st of every month.", "When is my rent due?"))
                .endsWith("\n\nSources: Harbor Lane lease, lines 1-4");
        assertThat(sources.appendTo("Your lease ends on October 31, 2027.", "When does my lease end?"))
                .endsWith("\n\nSources: Harbor Lane lease, lines 1-4");
    }

    // A catalog lookup also returns passages; an answer about the catalog itself draws on none.
    @Test
    void appendTo_anAnswerAboutTheCatalogNotTheText_namesNoSource() {
        ReplySources sources = new ReplySources();
        sources.add("Car insurance, lines 1-4", "Car insurance\nInsurer: Meridian Mutual\nAnnual premium: $918");

        assertThat(sources.appendTo("The label renewal has been added to your Car insurance document.",
                "Add the label renewal to my car insurance."))
                .doesNotContain("Sources:");
    }

    // Found 2026-10-29: every looked-up article was named, the Puerto Rico Trench beside the Mariana.
    @Test
    void appendTo_withSeveralSources_anArticleSharingAWordByChance_isNotNamed() {
        ReplySources sources = new ReplySources();
        sources.add("Wikipedia: Mariana Trench", "The Mariana Trench is in the western Pacific Ocean, east of the Mariana "
                + "Islands. It is crescent-shaped, 2,550 km long and 69 km wide. Its deepest point is the Challenger Deep, "
                + "where the Pacific plate is subducted beneath the Mariana plate.");
        sources.add("Wikipedia: Puerto Rico Trench", "The Puerto Rico Trench lies on the boundary between the Caribbean "
                + "plate and the North American plate, a zone of subduction.");
        sources.add("Wikidata: Mariana Trench", "deepest point: 10,994 metre");

        // As the real answer did: most of its words from the Mariana article, two the other shares by chance.
        assertThat(sources.appendTo("The Mariana Trench, in the western Pacific Ocean east of the Mariana Islands, is the "
                + "deepest: 10,994 metres at the Challenger Deep. It is crescent-shaped, 2,550 km long and 69 km wide, "
                + "where the Pacific plate's subduction meets the Mariana plate.", "what is the deepest ocean trench?"))
                .endsWith("\n\nSources: Wikipedia: Mariana Trench; Wikidata: Mariana Trench");
    }

    @Test
    void appendTo_aShortAnswer_namesTheSourceSharingMost_andATwoDigitNumberProvesNothing() {
        ReplySources sources = new ReplySources();
        sources.add("Wikidata: France", "official name: French Republic (France); capital: Paris");
        sources.add("Wikipedia: Eiffel Tower (Paris, Tennessee)", "A replica located in Paris, Tennessee, 60 feet tall.");
        sources.add("National Weather Service: Dover, Delaware", "Tonight: clear, low around 52, southwest wind 5 mph.");
        sources.add("Wikipedia: February 2026 North American blizzard", "Temperatures fell to 52 below normal.");

        assertThat(sources.appendTo("The capital of France is Paris.", "what is the capital of the country where the Eiffel Tower is?"))
                .endsWith("\n\nSources: Wikidata: France");
        assertThat(sources.appendTo("Tonight will be clear, with a low around 52 and a southwest wind.", "how cold will it get tonight?"))
                .endsWith("\n\nSources: National Weather Service: Dover, Delaware");
    }

    @Test
    void aSourceRecordedOnceWithoutText_isAlwaysNamed() {
        ReplySources sources = new ReplySources();
        sources.add("Policy, page 2", "At least 14 characters.");
        sources.add("Policy, page 2");

        assertThat(sources.appendTo("Ask your administrator.", "How long must passwords be?"))
                .endsWith("Sources: Policy, page 2");
    }

    @Test
    void supports_comparesNumbersWithoutThousandsSeparators() {
        assertThat(ReplySources.supports("Monthly rent: $1,240", "It is 1240 dollars.", "What's the rent?")).isTrue();
        assertThat(ReplySources.supports("Monthly rent: $1,240", "It is 1,250 dollars.", "What's the rent?")).isFalse();
    }
}
