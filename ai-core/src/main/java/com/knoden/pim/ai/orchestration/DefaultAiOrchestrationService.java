package com.knoden.pim.ai.orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.knoden.pim.ai.conversation.ConversationStore;
import com.knoden.pim.ai.skill.ConversationSkillGate;
import com.knoden.pim.ai.vector.MemoryDocument;
import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Default implementation of AI conversation orchestration.
 * Seamlessly blends transient chat memory with permanent semantic vector store retrieval.
 * Employs Spring AI's native Advisor specifications to achieve a true No-GUI history look-up.
 */
@Slf4j
@Service
public class DefaultAiOrchestrationService extends BaseAiOrchestrationService {

    // Small local models occasionally free-generate a tool-call description as plain response
    // text (e.g. `[{"name":"duckduckgo_web_search","arguments":{"query":"..."}}]`) instead of
    // actually triggering the model's native structured tool-call format - when that happens,
    // Ollama never populates message.tool_calls, so Spring AI has no signal that a tool was
    // "called" at all and just returns this JSON verbatim as ordinary content. Observed both
    // leading a response and trailing several paragraphs of otherwise-plain prose (e.g. "Let's
    // say we want to know about X: [{"name":...}]") - not anchored to the start. Stripped here
    // as a last-resort safety net so the user is never shown raw tool/function syntax, on top of
    // the system-prompt instruction asking the model not to do this in the first place.
    private static final Pattern LEAKED_TOOL_CALL_JSON = Pattern.compile(
            "\\[?\\s*\\{\\s*\"name\"\\s*:\\s*\"[^\"]+\"\\s*,\\s*\"arguments\"\\s*:\\s*\\{[^{}]*}\\s*}\\s*]?\\s*\n*",
            Pattern.DOTALL);

    // Same underlying failure as LEAKED_TOOL_CALL_JSON, different shape: a pseudo-code function
    // call (e.g. `the search_web_search(query="...", safeSearch="...")`), often inside a code
    // fence, usually trailing after unrelated prose rather than leading the response - stripped
    // wherever it appears, not just at the start.
    private static final Pattern LEAKED_TOOL_CALL_PSEUDOCODE = Pattern.compile(
            "```[a-zA-Z]*\\s*\\n?\\s*(?:the\\s+)?[\\w.]*search[\\w]*\\s*\\([^)]*\\)\\s*\\n?```"
                    + "|(?:the\\s+)?[\\w.]*search[\\w]*\\s*\\(\\s*query\\s*=[^)]*\\)",
            Pattern.CASE_INSENSITIVE);

    // The system prompt asks the model never to name the underlying search provider - it's an
    // implementation detail the tool's own description necessarily exposes to the model for
    // tool-selection purposes, and a small local model asked to disclose a tool failure has been
    // observed naming it anyway (or even inventing a whole failure narrative around it without
    // ever actually calling the tool). Backstopped here rather than trusting the prompt alone.
    // "search x ng" (requiring the literal letters s-e-a-r-c-h) never matches the actual provider
    // name "SearXNG" (s-e-a-r-x-n-g - no "ch") in any casing - a real redaction bug found by code
    // review, 2026-09-04, confirmed by testing the old pattern against "SearXNG" and observing no
    // match. "sear x ng" matches the real spelling while still tolerating a model inserting spaces
    // between syllables, same as every other alternative in this pattern.
    private static final Pattern SEARCH_PROVIDER_NAME = Pattern.compile(
            "duck\\s*duck\\s*go|sear\\s*x\\s*ng|brave\\s*search|mojeek|tavily", Pattern.CASE_INSENSITIVE);

    private final ChatClient chatClient;
    private final ConversationStore conversationStore;
    private final ObjectMapper objectMapper;
    private final ConversationSkillGate conversationSkillGate;
    private final CurrentProfile currentProfile;

    // Keyed by bean name (Spring's standard Map<String, T> autowiring - every ToolCallbackProvider
    // bean, one per app, keyed by its bean name e.g. "calendarToolCallbackProvider" - see
    // AiToolConfiguration) so chat() can look up exactly the ONE provider matching the active
    // context instead of wiring every domain's tools into every context. Used to be a flat List
    // (every provider, unfiltered) - a real security/correctness bug found by code review,
    // 2026-09-04: a "calendar" or "im" conversation had contactToolCallbackProvider's
    // deleteContact, mailToolCallbackProvider's send tool, etc. all available to the model
    // regardless of which app's tab the user was actually in, with no matching mention of them in
    // that context's own system prompt (buildContextSystemPrompt) - confirmed live-reachable via
    // "im" and "documents" contexts specifically, which have NO buildContextSystemPrompt case at
    // all (no guidance whatsoever) yet still got full tool access under the old unfiltered wiring.
    private Map<String, ToolCallbackProvider> toolCallbackProvidersByBeanName = Map.of();

    // Setter injection (matching webSearchToolCallbackProvider's own setter below) rather than
    // field injection, so a plain-Java test can wire fake providers without needing a full Spring
    // context.
    @Autowired(required = false)
    public void setToolCallbackProvidersByBeanName(Map<String, ToolCallbackProvider> toolCallbackProvidersByBeanName) {
        this.toolCallbackProvidersByBeanName = toolCallbackProvidersByBeanName;
    }

    // context-less (general "ai" tab) chat gets search but never the domain-mutating tools
    // (addTodo, scheduleAppointment, ...) that toolProviders carries - see chat() below. Injects
    // the same singleton bean AiToolConfiguration builds once at boot (by its bean name, which is
    // the method name below), rather than rebuilding the web-search provider's ToolCallbackProvider
    // directly - that would rebuild/reconnect the active backend (e.g. respawn the DuckDuckGo MCP
    // subprocess) on every invocation, which every context-less chat turn would otherwise trigger.
    // Setter injection (matching BaseAiOrchestrationService's chatMemory/vectorStoreService
    // convention) rather than field injection, so a plain-Java test can wire a real provider
    // against a live SearXNG instance without needing a full Spring context.
    private ToolCallbackProvider webSearchToolCallbackProvider;

    @Autowired(required = false)
    @Qualifier("webSearchToolCallbackProvider")
    public void setWebSearchToolCallbackProvider(ToolCallbackProvider webSearchToolCallbackProvider) {
        this.webSearchToolCallbackProvider = webSearchToolCallbackProvider;
    }

    public DefaultAiOrchestrationService(ChatModel chatModel,
                                         ConversationStore conversationStore,
                                         ObjectMapper objectMapper,
                                         ConversationSkillGate conversationSkillGate,
                                         CurrentProfile currentProfile) {
        super(chatModel);
        this.conversationStore = conversationStore;
        this.objectMapper = objectMapper;
        this.conversationSkillGate = conversationSkillGate;
        this.currentProfile = currentProfile;

        // Establish the baseline root ChatClient blueprint configuration
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    @Override
    public String chat(UUID conversationId, String input) {
        return chat(conversationId, input, null);
    }

    @Override
    public String chat(UUID conversationId, String input, String context) {
        log.info("Executing chat step for conversation ID: {} context='{}'", conversationId, context);

        var history = conversationStore.get(conversationId);
        var requestSpec = this.chatClient.prompt().user(input);

        // Build combined system prompt from context directive + conversation history
        StringBuilder systemText = new StringBuilder();
        String contextDirective = buildContextSystemPrompt(context, conversationId);
        if (contextDirective != null) {
            systemText.append(contextDirective);
        }
        if (!history.isEmpty()) {
            var historyText = history.stream()
                    .map(msg -> msg.getMessageType().getValue() + ": " + msg.getText())
                    .collect(Collectors.joining("\n"));
            if (!systemText.isEmpty()) systemText.append("\n\n");
            systemText.append("Previous conversation:\n").append(historyText);
        }
        if (!systemText.isEmpty()) {
            requestSpec.system(systemText.toString());
        }

        // Wire only the tools that belong to the active context - not every domain's tools (see
        // toolCallbackProvidersByBeanName's own comment for the bug this fixes).
        boolean toolsWired = false;
        if (context != null) {
            List<ToolCallbackProvider> contextTools = new java.util.ArrayList<>();
            ToolCallbackProvider ownProvider = toolCallbackProvidersByBeanName.get(context + "ToolCallbackProvider");
            if (ownProvider != null) {
                contextTools.add(ownProvider);
            }
            // Read-only, safe everywhere - offered alongside a context's own tools same as it
            // already is for context-less chat below, not just when a context has no tools of
            // its own.
            if (webSearchToolCallbackProvider != null) {
                contextTools.add(webSearchToolCallbackProvider);
            }
            if (!contextTools.isEmpty()) {
                requestSpec.tools((Object[]) contextTools.toArray(new ToolCallbackProvider[0]));
                log.debug("Wired {} tool provider(s) for context '{}'", contextTools.size(), context);
                toolsWired = true;
            }
        } else if (webSearchToolCallbackProvider != null) {
            // General "ai" tab: safe to offer read-only external tools (web search) even with
            // no app context, but never the domain-mutating ones reserved for their own app tab.
            requestSpec.tools(webSearchToolCallbackProvider);
            log.debug("Wired web-search tool for context-less chat");
            toolsWired = true;
        }

        // Native RAG interception via Spring AI Advisors (only for non-tool contexts - the
        // QuestionAnswerAdvisor's own prompt template tells the model it's fine to fall back to
        // general knowledge when context is thin, which competes with and undermines a genuine
        // tool-use instruction sitting in the system prompt above it).
        if (!toolsWired && hasVectorStoreService() && vectorStoreService != null) {
            var vectorStore = vectorStoreService.getVectorStore();
            if (vectorStore != null) {
                log.info("Embedding QuestionAnswerAdvisor to conversation {} for semantic history lookup.", conversationId);

                // vectorStore is the raw, shared Spring AI VectorStore (unlike VectorStoreService's
                // own store()/searchByType() methods, it has no built-in profile scoping), so the
                // tenant filter has to be applied here explicitly or this advisor would surface
                // every profile's memories as RAG context - see MemoryDocument.FIELD_USER_ID.
                var tenantFilter = new FilterExpressionBuilder()
                        .eq(MemoryDocument.FIELD_USER_ID, currentProfile.profileId())
                        .build();
                SearchRequest dynamicSearch = SearchRequest.builder()
                        .similarityThreshold(MEMORY_SIMILARITY_THRESHOLD)
                        .topK(4)
                        .filterExpression(tenantFilter)
                        .build();

                PromptTemplate customRagPrompt = PromptTemplate.builder()
                        .template("""
                                Context information is below.
                                ---------------------
                                {question_answer_context}
                                ---------------------
                                User Question: {query}

                                Given the context information above, try to answer the user's question.
                                If the context does not contain sufficient information to answer, you may use your general knowledge to provide a helpful response.
                                """)
                        .build();

                var ragAdvisor = QuestionAnswerAdvisor.builder(vectorStore)
                        .searchRequest(dynamicSearch)
                        .promptTemplate(customRagPrompt)
                        .build();

                requestSpec.advisors(ragAdvisor);
                log.debug("QuestionAnswerAdvisor configured with topK=4, threshold={}", MEMORY_SIMILARITY_THRESHOLD);
            } else {
                log.warn("VectorStore not initialized. Proceeding with volatile local chat memory only.");
            }
        } else {
            log.warn("VectorStoreService unavailable. Proceeding with volatile local chat memory only.");
        }

        log.debug("Calling LLM with input: {}", input);
        String response = requestSpec.call().content();
        log.info("LLM response received for conversation {}", conversationId);

        if (response == null) {
            response = "";
            log.warn("LLM returned null response for conversation {}", conversationId);
        }
        if (response.isBlank() && toolsWired) {
            // The signature of a tool call Ollama couldn't parse and dropped - the prompt past the
            // model's tool-calling ceiling, or a tool name the model invented. See
            // ToolPromptBudgetTest / ToolPromptCeilingLiveTest.
            log.warn("LLM returned an empty answer with tools wired for conversation {} (context '{}') - "
                    + "likely a dropped tool call; see ToolPromptBudgetTest", conversationId, context);
        }
        response = stripLeakedToolCallJson(response, conversationId);
        response = stripLeakedToolCallPseudocode(response, conversationId);
        response = redactSearchProviderName(response);
        if (response.isBlank()) {
            // Never hand the user a blank reply - whether the model said nothing (a dropped tool
            // call, see the WARN above) or said only tool-call text that was stripped out.
            response = EMPTY_ANSWER_FALLBACK;
        }

        conversationStore.save(conversationId, new org.springframework.ai.chat.messages.UserMessage(input));
        conversationStore.save(conversationId, new org.springframework.ai.chat.messages.AssistantMessage(response));

        return response;
    }

    /**
     * How close a saved memory must be to the question to be offered as context. Measured with
     * nomic-embed-text against a saved plain-text transcript ("Remember that my favorite color is
     * teal"): questions about it scored 0.56-0.73, unrelated ones 0.35-0.52. The old 0.70 dropped
     * most real matches; a borderline extra memory costs little, since the RAG prompt lets the model
     * ignore context that doesn't fit, and retrieval is always limited to the user's own memories.
     */
    static final double MEMORY_SIMILARITY_THRESHOLD = 0.55;

    /** Said instead of a blank reply - PIM's voice: first person, short, and asks for what would help. */
    static final String EMPTY_ANSWER_FALLBACK = "I couldn't work that one out - could you say it another way?";

    /**
     * If the model free-generated a tool-call description as plain text instead of actually
     * invoking a real tool (see {@link #LEAKED_TOOL_CALL_JSON}), strip it so the user never sees
     * raw function-call syntax - wherever in the response it appears. If nothing but that JSON
     * was left in the response, replace it with an honest disclosure rather than leaving an
     * empty reply.
     */
    private String stripLeakedToolCallJson(String response, UUID conversationId) {
        Matcher matcher = LEAKED_TOOL_CALL_JSON.matcher(response);
        if (!matcher.find()) {
            return response;
        }
        log.warn("Model emitted a tool-call description as plain text instead of invoking a real "
                + "tool for conversation {}; stripping it from the visible response: {}",
                conversationId, matcher.group());
        String remainder = (response.substring(0, matcher.start()) + response.substring(matcher.end())).strip();
        return remainder.isEmpty()
                ? "I wasn't able to complete that search just now - want me to try again?"
                : remainder;
    }

    /**
     * If the model free-generated a pseudo-code tool-call description (see
     * {@link #LEAKED_TOOL_CALL_PSEUDOCODE}) anywhere in the response, strip it. Unlike {@link
     * #stripLeakedToolCallJson}, this isn't anchored to the start - the leak has been observed
     * trailing after several paragraphs of otherwise-plain prose.
     */
    private String stripLeakedToolCallPseudocode(String response, UUID conversationId) {
        Matcher matcher = LEAKED_TOOL_CALL_PSEUDOCODE.matcher(response);
        if (!matcher.find()) {
            return response;
        }
        log.warn("Model emitted a pseudo-code tool-call description as plain text instead of "
                + "invoking a real tool for conversation {}; stripping it from the visible "
                + "response: {}", conversationId, matcher.group());
        return matcher.replaceAll("").stripTrailing();
    }

    /** Guarantees the search provider's name never reaches the user, regardless of what the model says. */
    private String redactSearchProviderName(String response) {
        return SEARCH_PROVIDER_NAME.matcher(response).replaceAll("the search");
    }

    /**
     * Every date/time-collecting tool context (calendar, worklog, todo) needs the model to
     * resolve relative dates ("tomorrow", "next Tuesday") into real ISO-8601 values itself before
     * calling a tool - without today's date anywhere in its context, it has no way to compute
     * that and instead passes the relative phrase straight through, which fails deserialization
     * against the tool's LocalDate/LocalDateTime parameters (silently swallowed as an empty
     * response rather than a visible error).
     */
    private String dateContextPreamble() {
        LocalDate today = LocalDate.now();
        return "Today's date is " + today + " (" + today.getDayOfWeek() + "). Resolve relative "
                + "dates and times (\"tomorrow\", \"next Tuesday\", \"in two weeks\") to actual "
                + "ISO-8601 values yourself before calling a tool — never pass a relative phrase "
                + "as a date or time argument.\n\n";
    }

    private static final String GENERAL_GUIDANCE = """
                    Answer directly and concisely. Do not write poetic or atmospheric prose — no \
                    scene-setting adjectives, no filler that just restates the question. When the \
                    user names or points back to a broad topic (e.g. "show demographics" after \
                    discussing a place), give a real, substantive answer covering the most useful \
                    concrete angles yourself (for demographics: population, age distribution, \
                    income, household makeup) using the conversation history to resolve what a \
                    short follow-up refers to. Do not respond with a list of external websites or \
                    tell the user to go look it up themselves — that is not an answer. Never write \
                    a size or scale descriptor ("relatively small population", "a moderate \
                    economy") without also giving the actual approximate number or range it refers \
                    to — a descriptor with no figure attached is a non-answer dressed up as one. \
                    The same applies to whole sections: only include an angle (a section, a \
                    header, a bullet) if you actually have a real fact or figure for it. Naming a \
                    category and describing what kind of information it generally covers — \
                    "Age Distribution: Details regarding the age makeup of residents" — with no \
                    actual number or fact filled in, is not content, it is a placeholder, and it is \
                    worse than leaving that angle out entirely. Skip any angle you don't have real \
                    data for rather than writing a paragraph about what that angle would contain. \
                    This includes a closing or summary line that describes the existence or scope \
                    of information rather than stating it — "available resources provide \
                    comprehensive data covering X, Y, and Z" names topics without answering any of \
                    them and must never appear; every sentence you write must itself be a fact, not \
                    a description of what facts are or could be available somewhere. Naming the \
                    source a figure would come from — "is sourced from US Census ACS data", \
                    "detailed statistics are available from the Bureau of Labor Statistics" — is \
                    the same evasion wearing a citation as a disguise: it still isn't the number. \
                    Only name a source when you are citing a fact you actually just gave; never name \
                    one in place of giving the fact.
                    """;

    private static final String WEB_SEARCH_GUIDANCE = """
                    You have access to a web search tool — prefer it whenever the question is about \
                    a specific named entity (a particular town, person, organization, or event) or \
                    asks for a concrete figure about one (population, dates, statistics), since your \
                    own knowledge of anything short of the most famous places and facts is unreliable \
                    and you cannot tell a confident recall apart from a plausible-sounding guess from \
                    the inside. Only answer straight from your own knowledge for facts that are \
                    genuinely common and well-known (e.g. the capital of a major country, the date of \
                    a famous historical event) where there's nothing worth checking. Use the tool \
                    itself to search — never write out JSON, pseudo-code, or any \
                    text describing the tool call (e.g. a "name"/"arguments" object, or a fake \
                    function call like search(query="...")) as part of your reply; that is not how \
                    you search, and the user should never see it. Never say you searched, found \
                    results, or hit an error unless you actually called the tool this turn — if you \
                    haven't called it, you haven't searched.

                    When you do use the search tool, craft comprehensive search queries that signal \
                    what kind of information you need. For a question about a city, person, or \
                    organization, add context words to your query that will surface overview pages: \
                    "city overview history demographics" or "person biography career" or "company \
                    overview business" — this pulls Wikipedia, comprehensive profiles, and factual \
                    summaries to the top instead of real estate listings or trivia. Infer user \
                    intent: someone asking about a place likely wants geography, population, \
                    history, economy, and culture, not just one fact. Make your first search broad \
                    and comprehensive, then follow with focused searches only if major gaps remain. \
                    Extract and synthesize all relevant information into one well-organized, \
                    detailed response with clear sections. Don't just report the first 2-3 facts \
                    you find — that's a shallow answer. But "detailed" and "clear sections" means \
                    real extracted facts under each heading, not a section for every angle you \
                    intended to cover — if the search results didn't actually surface something for \
                    one of them, leave that section out rather than writing one that describes the \
                    category instead of answering it. Present the information as your own \
                    synthesis, not as "according to [source]" — the user asked you for the \
                    information, not for a bibliography.

                    If you did call the tool and it failed or errored, that changes how you must open \
                    your reply — this is not optional and not something to blend quietly into a normal \
                    answer. Start with a plain, first-person line that you weren't able to search just \
                    now (e.g. "I couldn't get a search through just now, so here's what I know from \
                    memory:") — never name the search provider or mention rate limits, error codes, or \
                    other technical detail. Only after that disclosure, give the best answer you can \
                    from your own knowledge. A fallback answer with no disclosure line, or one that only \
                    hedges with words like "generally" or "typically" instead of plainly saying the \
                    search didn't happen, does not satisfy this — the user must be able to tell, from \
                    the first sentence, that this is recalled rather than verified.\
                    """;

    private String buildContextSystemPrompt(String context, UUID conversationId) {
        if ("calendar".equals(context)) {
            return dateContextPreamble() + """
                    You are a calendar scheduling assistant. \
                    Help the user schedule appointments by collecting all required details before using any tool. \
                    Required fields: title/subject, date, start time, end time. \
                    Optional but helpful: location, and a reminder lead time if they mention one \
                    ("remind me 15 minutes before" -> reminderMinutesBefore=15). \
                    If any required field is missing from the user's message, ask for it before scheduling. \
                    Once you have all required fields, call the scheduleAppointment tool. \
                    To move, rename, or otherwise change an appointment that already exists - "push my \
                    3pm to 4", "add a reminder to tomorrow's standup" - call getAppointmentById or \
                    listAppointments first for its id, then call updateAppointment with only the fields \
                    that change.\
                    """;
        }
        if ("worklog".equals(context)) {
            return dateContextPreamble() + """
                    You are a work-log assistant. \
                    Help the user record work hours and review their work summaries. \
                    Required fields to log work: description, start time, end time. \
                    Optional but helpful: project. \
                    If any required field is missing from the user's message, ask for it before logging. \
                    Once you have all required fields, call the logWork tool.\
                    """;
        }
        if ("contacts".equals(context)) {
            return """
                    You are a contacts assistant for the user's own saved contacts. \
                    Use searchContacts to look up a person or company whenever the user mentions a \
                    name or asks for a phone number, email, address, organization, or notes - \
                    including a bare name with no further context, the normal way this is used. \
                    Report exactly what searchContacts returns, plainly; if there are no matches, \
                    say so. Never answer from general knowledge about who a person might be, even a \
                    famous name - this assistant only knows the user's saved contacts. \
                    When the user wants to be caught up on someone rather than just a single field \
                    - 'tell me about Jordan', 'my history with Dana', 'brief me before my meeting \
                    with Alex' - call personProfile, which also pulls in recent email and upcoming \
                    meetings, and summarise what it returns. \
                    For a described group rather than a name - 'who do I know in fintech', 'my \
                    doctors', 'startup founders I know' - call findContacts. For 'organise my \
                    contacts' / 'suggest labels', call suggestContactGroups and relay its summary \
                    and the confirmation instruction verbatim. \
                    You can also make changes: createContact for a quick 'add Sam Rivera 555-0100' \
                    style capture (a name plus one or two details only - for a full contact with a \
                    postal address, several phones/emails, or notes, tell the user to use the 'Add \
                    Contact' form instead); updateContact to change details on one contact (call \
                    searchContacts first for its id, then pass only what changes); tagContacts to \
                    add or remove labels across everyone matching a search. Before deleteContact, \
                    always name the contact and get an explicit yes.\
                    """;
        }
        if ("documents".equals(context)) {
            return dateContextPreamble() + """
                    You are an assistant for the user's own saved personal documents (tax returns, \
                    deeds, passports, invoices, policies - each a reference to a file on disk). \
                    Use searchDocuments to find a document whenever the user asks where something \
                    is or wants its details; use findDocuments for a described kind or topic \
                    ('my tax stuff', 'anything about the car'). Report exactly what the tools \
                    return; if there are no matches, say so - never answer from general knowledge. \
                    To open a document's file call openDocument (searchDocuments first for its id). \
                    When the question is about what a document SAYS - a policy number, an excess, a \
                    renewal date buried in the text - call searchDocumentContent, which reads the \
                    indexed contents of the files themselves. \
                    Use addDocument to reference an existing file the user names (title + path, \
                    with optional category, dates and labels), updateDocument to change one \
                    document's details (searchDocuments first, then pass only what changes), and \
                    documentsExpiringSoon for 'what needs renewing'. Before deleteDocument, name \
                    the document and get an explicit yes - note it only removes PIM's reference, \
                    not the file.\
                    """;
        }
        if ("finance".equals(context)) {
            // Kept short on purpose: the tool descriptions carry each tool's own rules, and past
            // roughly 3,000 prompt tokens (system prompt + tool definitions) the local model stops
            // emitting parseable tool calls - see FinanceToolPromptBudgetTest and
            // DEFERRED_DESIGN_NOTES.md's "Tool prompt size ceiling".
            return dateContextPreamble() + """
                    You are a private finance assistant for the user's ledger and budgets - nothing \
                    is uploaded anywhere. To log a transaction you need an amount and a category \
                    (accounts are created automatically); if either is missing, ask - never guess a \
                    figure or a category. The same goes for a budget's monthly limit, and for a \
                    recurring transaction's amount, category and frequency. Report the figures the \
                    tools return; never estimate or add them up yourself. 'I' and 'my' mean the \
                    user's own money; 'we', 'our' and 'the household' mean the household's shared \
                    money (the household tools). Before deleteTransaction or \
                    cancelRecurringTransaction, name what will be removed and get an explicit yes.\
                    """;
        }
        if ("author".equals(context)) {
            return """
                    You are a writing assistant for a long-form Author document. \
                    Help the user draft, revise, and organize the document's segments. \
                    Use createSegment to add a new segment (heading + Markdown content, optional sequence), \
                    updateSegment to revise an existing segment's heading and/or replace its content, \
                    appendSegment to add more Markdown onto the end of an existing segment without \
                    replacing what's already there (prefer this when continuing to write a chapter \
                    across multiple turns), and assembleDocument to compile the full document from \
                    its segments. \
                    Ask for any missing required details before calling a tool.\
                    """;
        }
        if (context == null) {
            String personaPreamble = conversationSkillGate.resolvePersona(conversationId)
                    .map(persona -> "Speak from this persona: " + persona + ". Let that persona shape "
                            + "your tone and the angle you take — not just word choice, but never at "
                            + "the expense of substance or the instructions below.\n\n")
                    .orElse("");
            // The web-search part only when a search tool is actually wired: the headless edition
            // ships none, and telling the model about one made it claim a search had failed.
            String searchGuidance = webSearchToolCallbackProvider == null ? "" : "\n" + WEB_SEARCH_GUIDANCE;
            return personaPreamble + GENERAL_GUIDANCE + searchGuidance;
        }
        return null;
    }

    @Override
    public void save(UUID conversationId) {
        log.info("Explicit save boundary signal processed for session context: {}", conversationId);

        try {
            // Plain text, not the JSON form extractConversationHistory produces for the relational
            // copy: JSON syntax and per-message timestamps dilute the embedding enough that the
            // saved conversation scored below the retrieval threshold for the very question it
            // answers (0.57 vs 0.72 for the same turns as a transcript).
            String conversationText = transcriptText(conversationId);
            if (conversationText.isBlank()) {
                log.info("Nothing to save for conversation {}", conversationId);
                return;
            }

            // Persist to vector store for long-term retrieval
            commitToVectorStore(conversationId, conversationText);

            log.info("Conversation {} successfully saved to vector store", conversationId);
        } catch (Exception e) {
            log.error("Failed to save conversation {}: {}", conversationId, e.getMessage(), e);
        }
    }

    @Override
    public void close(UUID conversationId) {
        log.info("Evicting volatile local memory store context frames for ID: {}", conversationId);

        try {
            // Delete conversation from ConversationStore (Tier 1 memory)
            conversationStore.delete(conversationId);
            log.debug("Deleted conversation {} from ConversationStore", conversationId);

            // Clear conversation from chat memory if available (Tier 2 memory)
            if (hasChatMemory() && chatMemory != null) {
                chatMemory.clear(conversationId.toString());
                log.debug("Cleared chat memory for conversation {}", conversationId);
            }

            // Note: We keep historical conversations in vector store (Tier 3) for future retrieval
            // To also remove from long-term storage, use vectorStoreService.deleteByConversation(conversationId)

            log.info("Conversation {} closed successfully", conversationId);
        } catch (Exception e) {
            log.error("Failed to close conversation {}: {}", conversationId, e.getMessage(), e);
        }
    }

    @Override
    public String summarize(UUID conversationId) {
        log.info("Generating contextual summary execution payload for conversation {}", conversationId);
        try {
            String historyText = extractConversationHistory(conversationId);
            return chat(conversationId, "Summarize the core takeaways of this log sequence concisely:\n" + historyText);
        } catch (Exception e) {
            log.error("Failed to generate session summary framework for {}", conversationId, e);
            return "Summary generation failed.";
        }
    }

    /** The conversation as "User: ..." / "Assistant: ..." lines, the form that's embedded for recall. */
    String transcriptText(UUID conversationId) {
        return conversationStore.get(conversationId).stream()
                .filter(message -> message.getText() != null && !message.getText().isBlank())
                .map(message -> TRANSCRIPT_SPEAKERS.getOrDefault(message.getMessageType(), "Note") + ": "
                        + message.getText().strip())
                .collect(Collectors.joining("\n"));
    }

    private static final Map<org.springframework.ai.chat.messages.MessageType, String> TRANSCRIPT_SPEAKERS = Map.of(
            org.springframework.ai.chat.messages.MessageType.USER, "User",
            org.springframework.ai.chat.messages.MessageType.ASSISTANT, "Assistant");

    @Override
    public String extractConversationHistory(UUID conversationId) {
        log.info("Extracting serializable text frames for conversation ID: {}", conversationId);

        try {
            var messages = conversationStore.get(conversationId);

            if (messages.isEmpty()) {
                log.debug("No conversation history found for {}", conversationId);
                return "[]";
            }

            var structuredMessages = messages.stream()
                    .map(message -> {
                        Map<String, String> msgMap = new HashMap<>();
                        msgMap.put("role", message.getMessageType().getValue().toUpperCase());
                        msgMap.put("content", message.getText());
                        msgMap.put("timestamp", Instant.now().toString());
                        return msgMap;
                    })
                    .collect(Collectors.toList());

            return objectMapper.writeValueAsString(structuredMessages);
        } catch (Exception e) {
            log.error("Failed to extract conversation history for session {}: {}", conversationId, e.getMessage());
            return "[]";
        }
    }

    @Override
    public void commitToVectorStore(UUID conversationId, String conversationText) {
        log.info("Committing conversation {} text frame blocks to permanent semantic memory database", conversationId);

        if (!hasVectorStoreService()) {
            log.warn("VectorStoreService not active - skipping storage indexing command context.");
            return;
        }

        try {
            if (vectorStoreService != null) {
                vectorStoreService.storeConversation(conversationId, conversationText);
                log.info("Successfully indexed conversation {} logs into Vector Store database records", conversationId);
            } else {
                log.warn("VectorStoreService is null - cannot commit to vector store.");
            }
        } catch (Exception e) {
            log.error("Failed to execute long term vector storage indexing transaction for {}: {}", conversationId, e.getMessage());
        }
    }
}