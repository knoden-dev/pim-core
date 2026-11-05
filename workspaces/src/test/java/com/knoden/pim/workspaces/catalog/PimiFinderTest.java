package com.knoden.pim.workspaces.catalog;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PimiFinderTest {

    private static final CatalogKeys PUBLISHER = CatalogKeys.p256();
    private static final String SHA = "a".repeat(64);

    /** Part of Knoden's catalog, with its real descriptions and the keywords a publisher would give. */
    private static final PimiCatalog CATALOG = catalog(
            pimi("finance", "Finance", "Records", "Finance",
                    "A private, local-only ledger with budgets and repeating entries - never uploaded anywhere.",
                    "money, spending, budget, expenses, bills, bank, savings"),
            pimi("documents", "Documents", "Records", "Document Management",
                    "Keep track of your documents and ask questions about what they say, with citations.",
                    "paperwork, pdf, contract, manual, scan"),
            pimi("project", "Project", "Plan", "Productivity",
                    "Tracks projects end-to-end - status, milestones, related tasks, and progress.",
                    "milestone, deadline, client work"),
            pimi("contacts", "Contacts", "Records", "Contacts",
                    "Your address book - names, phones, emails, addresses, birthdays - with search and import.",
                    "address book, phone number, birthday"),
            pimi("im", "IM", "Communication", "Messaging",
                    "Read your Telegram bot's and Matrix account's messages, with PIM's take on each conversation.",
                    "telegram, matrix, chat messages"),
            pimi("notes", "Notes", "Journal", "Reference & Notes",
                    "Quick, freeform notes for anything you want to remember.",
                    "jot down, write down, list"),
            pimi("plan", "Plan", "Plan", "Productivity",
                    "Turns a goal into a concrete task plan with AI assistance.",
                    "goal, steps"));

    @Test
    void aNeedInItsOwnWords_findsThePimiByKeyword() {
        assertThat(PimiFinder.suggestion(CATALOG, "I want to keep track of my spending", Set.of()))
                .map(PimiCatalog.Entry::id).contains("finance");
        assertThat(PimiFinder.suggestion(CATALOG, "how do I set up a monthly budget?", Set.of()))
                .map(PimiCatalog.Entry::id).contains("finance");
    }

    @Test
    void wordsOnlyADescriptionShares_suggestNothing() {
        // "track" is in Documents' and Project's descriptions; neither is what spending needs.
        assertThat(PimiFinder.suggestion(CATALOG, "how can I track things better", Set.of())).isEmpty();
    }

    @Test
    void ImIsTwoWords_neverTheImApp() {
        assertThat(PimiFinder.suggestion(CATALOG, "I'm tired today", Set.of())).isEmpty();
    }

    @Test
    void aPimiAlreadyThere_isNotSuggested() {
        assertThat(PimiFinder.suggestion(CATALOG, "my monthly budget", Set.of("finance"))).isEmpty();
    }

    @Test
    void twoPimisFittingEquallyWell_suggestNeither() {
        assertThat(PimiFinder.suggestion(CATALOG, "notes on my budget", Set.of())).isEmpty();
    }

    @Test
    void wordsAboutTheAnswersShape_pickNoPimi() {
        // "steps" is Plan's keyword and "list" Notes', but here they say how to answer, not what
        // the person needs: the spending question is Finance's, the groceries one nobody's.
        assertThat(PimiFinder.suggestion(CATALOG, "How can I keep track of my monthly spending? Give me five numbered steps.", Set.of()))
                .map(PimiCatalog.Entry::id).contains("finance");
        assertThat(PimiFinder.suggestion(CATALOG, "Name four ways to save on groceries as a numbered list", Set.of())).isEmpty();
        assertThat(PimiFinder.suggestion(CATALOG, "Explain it in bullet points, in a table or an outline", Set.of())).isEmpty();
    }

    @Test
    void search_stillTakesThoseWords() {
        assertThat(PimiFinder.search(CATALOG, "steps to a goal")).extracting(PimiCatalog.Entry::id).first().isEqualTo("plan");
        assertThat(PimiFinder.search(CATALOG, "list")).extracting(PimiCatalog.Entry::id).contains("notes");
    }

    @Test
    void multiWordKeywords_matchInOrder() {
        assertThat(PimiFinder.suggestion(CATALOG, "what's in my address book", Set.of()))
                .map(PimiCatalog.Entry::id).contains("contacts");
        assertThat(PimiFinder.suggestion(CATALOG, "the book had my address in it", Set.of())).isEmpty();
    }

    @Test
    void plurals_andVerbForms_meetTheirStem() {
        assertThat(PimiFinder.suggestion(CATALOG, "what are my expenses", Set.of()))
                .map(PimiCatalog.Entry::id).contains("finance");
        assertThat(PimiFinder.suggestion(CATALOG, "I'm planning my goals for next year", Set.of()))
                .map(PimiCatalog.Entry::id).contains("plan");
        assertThat(PimiFinder.suggestion(CATALOG, "where are my birthdays", Set.of()))
                .map(PimiCatalog.Entry::id).contains("contacts");
    }

    @Test
    void search_takesDescriptionWordsToo_bestFirst() {
        List<String> ids = PimiFinder.search(CATALOG, "milestones").stream().map(PimiCatalog.Entry::id).toList();
        assertThat(ids).containsExactly("project");

        List<String> tracked = PimiFinder.search(CATALOG, "track documents").stream().map(PimiCatalog.Entry::id).toList();
        assertThat(tracked).first().isEqualTo("documents");
    }

    @Test
    void search_byType() {
        assertThat(PimiFinder.search(CATALOG, "messaging").stream().map(PimiCatalog.Entry::id))
                .containsExactly("im");
    }

    @Test
    void nothingMeaningful_findsNothing() {
        assertThat(PimiFinder.search(CATALOG, "what is the")).isEmpty();
        assertThat(PimiFinder.search(CATALOG, "")).isEmpty();
        assertThat(PimiFinder.search(CATALOG, null)).isEmpty();
    }

    @Test
    void stems() {
        assertThat(List.of("budgets", "diaries", "notes", "addresses", "address", "planning", "planned",
                "calling", "status", "news", "boxes", "expenses", "savings", "saving", "meetings", "things"))
                .map(PimiFinder::stem)
                .containsExactly("budget", "diary", "note", "address", "address", "plan", "plan",
                        "call", "status", "new", "box", "expense", "sav", "sav", "meet", "thing");
    }

    private static String pimi(String id, String name, String type, String subtype, String description,
                               String keywords) {
        return "pimi." + id + ".name=" + name + "\n"
                + "pimi." + id + ".version=1.0.0\n"
                + "pimi." + id + ".sha256=" + SHA + "\n"
                + "pimi." + id + ".file=" + id + ".pimi\n"
                + "pimi." + id + ".type=" + type + "\n"
                + "pimi." + id + ".subtype=" + subtype + "\n"
                + "pimi." + id + ".description=" + description + "\n"
                + "pimi." + id + ".keywords=" + keywords;
    }

    private static PimiCatalog catalog(String... entries) {
        byte[] bytes = CatalogKeys.catalog(1, entries);
        return new PimiCatalogVerifier(List.of(PUBLISHER.publicKey())).verify(bytes, PUBLISHER.sign(bytes));
    }
}
