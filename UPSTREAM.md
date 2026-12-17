# Upstream

Imported without history from our government edition at `3889be6` (2026-09-27): its
`profile`, `events-wire`, `events-core`, `security`, `storage-core` and `ai-core` modules, which
the government edition had itself taken from PIM (gitlab.com/knoden/pim) at `5579971a`, trimmed to the headless
kernel and hardened. PIM's only change to these modules since then (`80e1a80c`, the memory-recall
fix) is already included. PIM, PimSupport and aisl-framework are not modified from here.

PIM is archived as of 2026-10-02 (final merge `be91277b`) and receives no further changes, so there
is nothing left to port from it; work that PIM has and these repos lack is moved over as part of
the decomposition, not ported.

The AISL framework comes from gitlab.com/knoden/aisl-core as published artifacts
(`com.knoden.aisl:*`, the version `aislVersion` in `gradle.properties`); this repo owns only the two skills it uses (`ai-core/src/main/aisl`).

## Divergences from PIM (inherited from the government edition)

| Module | Change | Why |
| --- | --- | --- |
| `ai-core` | The two skills (`ConversationSkill`, `FactFinderSkill`) live in `ai-core/src/main/aisl` and are compiled there with the published `aisl-compiler`; `events-core` generates their DTO records from the same files | aisl-core ships no skills; the edition that uses a skill owns it |
| `events-core` | Only the kernel from upstream `events`: `EventService`, `BaseEventService`, `SlashCommandOwner`, and the AI, System, Storage, ClientSession and UI messages; `AiChatEventData`, `CredentialEventData`, `StorageEventData` | Context handlers, modules, forms, views and per-app records/messages are app support, not core |
| `events-core` | `UiMessage` keeps only the plain-text `Response`, `Notification` and `Activity` | The HTML reply types (`HtmlResponse`, `HtmlNotification`, `CardUpdate`, `ViewContent`, `FormView`, `OpenFile`) are UI-edition rendering; leaving them out removes HTML injection from the headless API |
| `events-core` | Removed two unused imports from `EventService` (`AiMessage`, `JournalMessage`) | `JournalMessage` is an app type absent from the core |
| `storage-core` | Only generic `StorageData` persistence, AI conversation records, tenant scoping and `ConversationMarkdownGenerator` | Per-app entities, usage ranking, household, and the Markdown/PDF writers are used only by apps; IPFS and cloud storage make outbound calls. (2026-11-23 audit: "used only by apps" was the wrong test for file storage and household, both basic parts of PIM's structure; file storage, the usage ranking and household are restored below) |
| `storage-core` | `DefaultStorageEventService` no longer handles `UsageMessage` (nav-bar usage ranking) | UI-edition concern. (Reversed after 0.63.0: the counts are storage's again, reached over the bus, see below) |
| `storage-core` | Dropped `ProfileDataMigrationRunner` | Migrates legacy pre-profile data; a new product has none |
| `storage-core` | Removed an unused `@EnableRetry` and the spring-retry dependency | Nothing upstream uses `@Retryable`; one less dependency to review |
| `storage-core` | Ships only the PostgreSQL driver; H2 is test-only here | Each edition picks its database: Multiuser and the government edition use PostgreSQL, Desktop brings its own embedded H2 (pim-desktop `desktop-storage`). No H2 console in any artifact |
| `ai-core` | Only orchestration, conversation store, skills, prompts and profile-scoped vector memory | App tool services and skills, archive services, MCP, web search, Ollama bootstrap (model download), quota (commercial tiers + Knoden cloud gateway), actuator (returns with server hardening), and the legacy memory migration are out |
| `ai-core` | `DefaultAiEventService` rewritten down to the six `AiMessage` handlers and `/persona`; no `PimModule`/`ContextHandler` | Upstream wires ~30 app services into one constructor; later editions contribute their own Messengers |
| `ai-core`, `events-core` | (0.10.0) New `SkillMessage` (`Invoke`/`Reply`, plus upstream's `SkillChanged` broadcast); `DefaultAiEventService.onSkillInvoke` runs any registered skill for an app | Upstream's AI module had a Diary-specific handler (`onRefineConversationRequest`, `DiaryMessage`). Here apps carry their skills in their pimis (generated into `com.knoden.aisl.generated`, which the AI module already scans) and use one app-agnostic message pair, so the engine holds no app code and apps don't depend on the AI stack |
| `ai-core`, `events-core` | (0.23.0) New `MemoryMessage` (`Remember`/`Forget`), handled by `DefaultAiEventService` through a new `AppMemoryService` worker: one `APP_RECORD` document per app record, its id a name-based UUID of profile, app and key, so remembering again replaces it | Upstream's AI module had a Diary-specific archive (`DefaultDiaryArchiveService`, `ArchiveConversationAction`, `DiaryEntriesEncryptedEvent`) that stored the raw transcript as JSON. Here any app can keep records in the assistant's memory without the engine knowing its types; deletion can only name the acting profile's documents |
| `ai-core` | (0.24.0) General chat searches the user's memories itself instead of through Spring AI's `QuestionAnswerAdvisor`: with a match the question carries the saved text as all that's known about the user; with none, a note that nothing saved matches. `GENERAL_GUIDANCE` opens by telling questions about the user's own life (only from what's saved) from questions about the world (answered fully) | Shown an empty context block and allowed general knowledge, local models invented personal details (live: "you ate fish and chips, your dog is Max"); the guidance's demand for a concrete fact in every sentence outweighed a rule placed after it |
| `ai-core` | (0.10.0) Skills name no model; `aisl.model` defaults to `spring.ai.ollama.chat.options.model` (`AislModelDefaultEnvironmentPostProcessor`) | **Bug fix.** Upstream's skills hard-code `gemma4:latest` (and `aisl.model` defaults to it), while PIM Desktop and the government edition configure `mistral-nemo` and first-run setup downloads only that: every skill call fails where gemma4 isn't installed |
| `ai-core` | `AiToolConfiguration` not imported | The core ships no domain tools; editions add `ToolCallbackProvider` beans |
| `ai-core` | Removed the ETL/document-ingestion pipeline and the PDF reader dependency | Unused upstream; PDF parsing is a common CVE source |
| `ai-core` | Upstream's H2 vector store and H2 profile beans removed; pgvector is the default backend, and since 0.5.0 an edition can supply its own (pim-desktop's embedded H2) | Server editions run on Postgres; the core ships no H2 |
| `security` | (after 0.63.0) Passwords no longer expire after 90 days | NIST SP 800-63B: verifiers SHALL NOT require periodic changes. Upstream also answered an expired password only as a wrong one, so every account would have stopped signing in 90 days after its password was set |
| `security` | (after 0.63.0) A new key store is written to an owner-only temporary file and moved into place; `CryptoService.encryptText` documents that its key must already be strong (a single SHA-256, no stretching); `DefaultKeyService` drops its `Arrays.fill` on a String's copy, which cleared nothing | Upstream wrote the new file first and restricted it after, readable by others while written |
| `workspaces`, `events-apps` | (after 0.63.0) A refused pimi copy is deleted at once instead of at exit; `FormViewRenderer` escapes field keys in `data-k` | A long-running server kept every refused copy; an ad hoc form's keys come from the AI |
| `ai-core` | (after 0.63.0) A context's own tools (`<context>ToolCallbackProvider`) are never a `GeneralChatTools`' provider | The context is the client's: pim-desktop's MCP provider bean (`mcpToolCallbackProvider`, since renamed and no longer a provider bean) was offered as an app's tools for context "mcp", outside general chat's rules and the tool budget |
| `ai-core` | (after 0.73.0) A turn that follows an app's `TurnInstructions` (a user's skill) is offered no tool that reaches outside PIM or can change things: new `GeneralChatTools#offeredWithTurnInstructions`, by default only tools that stay inside | A skill copied from someone else could have a web search or an MCP tool carry the conversation out; the guidance to ask first enforces nothing |
| `ai-core`, `storage-core` | (after 0.63.0) Saving the same conversation again replaces its stored copy and its memory: the relational row by (profile, conversation, context), the vector document by a name-based id of profile and conversation | Upstream added a row and a randomly named memory on every save, so recall returned overlapping transcripts of one chat; app records already replaced on save |
| `storage-core`, `events-core` | (after 0.63.0) File storage is back in the storage module, reached only over the bus: `StorageMessage` `StoreFile`/`ReadFile`/`DeleteFile`/`ListFiles` with typed follow-ups, answered by `DefaultStorageEventService` through the `FileStorage` Worker (`BaseFileStorage`, `DefaultFileStorage`). One folder per owner and app; the owner rule (`StorageOwner`) is the database tenant's, now shared | **Restores a PIM design idea the import lost.** PIM's storage module held every kind of storage behind interfaces, files included (`storage/file`); the government edition's import dropped it as "used only by apps", which inverted the architecture: storage exists for the apps. Upstream's `DefaultFileStorageService` had no callers or bus message, let an absolute key escape its folder and shared one folder among all profiles; this one has none of those |
| `storage-core`, `events-core` | (after 0.63.0) Kept files: `FileStorage.keep` (streamed, one copy per content, shown name, size and space limits), `describe`, `findByShownName`, and the bus queries `DescribeFiles`/`FindFile` | Documents' uploads were kept by pim-documents itself (`BaseDocumentUploads`); storage owns files, so the mechanism moved here and Documents asks over the bus |
| `storage-core`, `events-core`, `apps-runtime` | (after 0.63.0) App usage counts are the storage module's again (`storage.usage.UsageCounts`, moved from apps-runtime's `AppUsage`, same rows), reached by `StorageMessage.RecordUsage`/`RankUsage` with typed follow-ups. apps-runtime's usage Messenger still checks the app is active and answers the client, but no longer depends on storage-core | **Restores a PIM design idea.** In PIM, storage kept usage (`storage/usage/UsageService`) and the UI reached it over the bus; the port moved the counts into apps-runtime, which then called `StorageService` directly, breaking the rule that modules store data only through the storage module. `UsageMessage` stays in events-apps (the kernel doesn't take app-layer types), so storage gets its own commands |
| `storage-core`, `events-core`, `ai-core` | (after 0.63.0) `AiConversationSaveCommand` carries the conversation's extra `metadata`, stored with it; the AI chat announces only its own (`ai_chat`) saves | Lets an app archive its own AI conversation over the bus (pim-apps' Worklog review, which wrote the conversations table directly); upstream's archiver sat inside the storage module |
| `household` (new), `storage-core`, `events-core`, `profile` | (after 0.63.0) Households are back as a core module, with PIM's placement: `HouseholdMessage`, `HouseholdDirectory` and the household records in events-core; the membership tables, `HouseholdDatabaseHandler`, `HouseholdPersistenceEventService`, `DefaultHouseholdDirectory`, `HouseholdTenantScope` and `HouseholdDataPurger` in `storage.household`; the rules Worker and Messenger in the new `household` module. Differences: requests arrive as `HouseholdMessage` request records answered by `RequestAnswered`, not `/household` subcommands (people use a page, not typed commands, and the module needs nothing from the app layer); who can be invited is an edition's `ProfileRoster`, not `~/.pim/profiles.properties`; deleting a household also deletes its files (`FileStorage.deleteHouseholdFiles`, only inside a household scope); email invitations to Knoden cloud accounts (`InviteByEmailAction`, `AccountEmailDirectory`, the email tables) are left out, since pim-core has no cloud accounts. PIM's `HouseholdTenantScopeIntegrationTest` is ported (minus email cases) with two file cases | **Restores a PIM design idea the import lost.** PIM made households PIM-wide on purpose (HOUSEHOLD_DESIGN.md, decision 3: membership and consent in core so a shared calendar or list can reuse them); the government edition's import dropped them as "used only by apps". The tenant seam (`TenantScope`) had survived; the membership it guards had not |
| `ai-core` | (after 0.63.0) Removed the `rag` package (`RagService`, retriever strategies, `RagAdvisorFactory`), the `pimRagAdvisor`/`pimMemoryAdvisor` beans with `VectorStoreConfig`, `ChatClientBuilder.withRag()`/`withMemory()`, and `VectorStoreService.searchByUser` | **Security fix.** All profiles share one vector store, and each of these searched it with no profile filter (the memory advisor by the client-chosen conversation id alone); nothing called them, but one call would have recalled other people's memories. Recall goes through the profile-scoped `SavedMemoryRecall` and `AppMemoryService` |
| `ai-core` | `@EnableAislSkills` no longer scans `com.knoden.pim.pimi` | No pimis in the headless edition |
| `ai-core` | `DiaryRefinementResponse` → `ConversationResponse`, `DiaryMessage` (data) → `ConversationTurn` (new in `events-core`) | The Diary app isn't in the core |
| `ai-core` | Fixed lint: raw `ChatOptions.Builder`, record-component doc comments → `@param`; documented `this-escape` suppression in `BasePromptRegistry` | `-Xlint:all -Werror` |
| `ai-core` | `spring-boot-starter-validation` declared explicitly | Upstream got it implicitly from the root build; `AislSkillAdapter` needs a validation provider at runtime |
| `ai-core` | Conversation store and persona gate keyed by (profile, conversation id) via `ScopedConversationId` | **Security fix.** Upstream keys by the client-chosen id alone; live-verified that a second profile using the same id read the first profile's conversation |
| `ai-core` | `pim.ai.vector.initialize-schema` switch; when off, the stores validate the tables exist instead of creating them | Creating them needs database-level CREATE, which a least-privilege role shouldn't have; the server's Flyway migrations create them |
| `storage-core` | Removed `@Lob` from `ConversationRecord`'s text fields and `StorageData.data` | **Bug fix.** On Postgres `@Lob` stored the content as a large object with only its OID in the row: outside the tenant-tagged row and orphaned on delete |
| `profile` | `ProfileContextPropagatingTaskDecorator` restores the running thread's previous profile instead of clearing it | A bounded pool with caller-runs may run a task on the publishing thread, whose context must survive |
| `profile` | `CurrentProfile.boundProfileId()`; `TenantScope.UNBOUND_TENANT_ID` and `isReservedTenantId` | The server has no fallback profile; a session with nobody authenticated gets a tenant no user owns |
| `storage-core` | Tenant resolver uses the unbound tenant when no profile is bound, and refuses any reserved id | Same |
| `events-core` | `SystemMessage`/`SlashCommandOwner` removed; `SystemCommandRequest` is no longer client-sendable | Upstream lets any connected user run `/reload` and `/restart-daemons`; operator functions need an admin role first |
| `security` | Removed the per-credential "recovery key" written to the key store on create and deleted on delete | Nothing ever reads it: a write-only secret in a file protected by the non-secure mode's default password |
| `security` | Key store beans behind `pim.security.keystore.enabled` (default true; the server sets false) | Nothing in the headless edition uses a key store, so the server reads and writes no key store file |
| `security` | `CredentialService.resetPassword` (admin reset without the current password; clears lockout) | Account administration |
| `security` | One `DelegatingPasswordEncoder` for hashing and verifying, `pim.security.password-hash` (bcrypt default, pbkdf2 in the server); plain BCrypt hashes re-hashed on login | Upstream hashed and verified with two separately built BCrypt encoders; PBKDF2 is FIPS 140-3 approved |
| `events-wire` | New module: the client-facing messages (`EventMessage`, `ClientRequest`, `AiMessage`, `UiMessage`, `ClientSessionMessage`) and `EventMessageWireCodec`, moved out of `events-core` and `server-core`; `events-core` re-exports it | The desktop client needs the wire contract without `events-core`'s Spring AI, Netty and Ollama client |
| `ai-core` | A saved conversation is embedded as a plain `User:`/`Assistant:` transcript instead of the JSON history, and memory retrieval's similarity threshold is 0.55 instead of 0.70 | **Bug fix.** Saved memories were never recalled: measured with nomic-embed-text, the JSON form scored 0.57 against the question it answers (below 0.70); as a transcript 0.72, and related phrasings 0.56-0.73 vs unrelated 0.35-0.52 |
| `ai-core` | The context-less system prompt only mentions web search when a web search tool is wired (0.6.0: each general tool's guidance, only while wired) | Without the tool, the model told users "I couldn't get a search through" when no search had been tried |
| `ai-core`, `storage-core` | Fixed two javadoc defects: a link to a method that no longer exists, a raw `Map<String, String>` read as HTML | Javadoc doclint runs as errors now that these modules publish javadoc jars |

## 0.6.0: general-chat tools (breaking)

| Change | Why |
| --- | --- |
| New `ai-core` `GeneralChatTools` (a tool provider plus its own guidance, and whether it is safe inside app contexts); every such bean is wired into general chat. Replaces the `webSearchToolCallbackProvider` bean-name hook and its setter, and the web-search guidance moves out of core with the search tool | An edition's opt-in modules (web search, the user's MCP servers) plug in the same way, each carrying its own instructions. Web search stays out of core, now including its prompt text. **Breaking:** a `webSearchToolCallbackProvider` bean is no longer picked up |
| General chat always consults long-term memory, whether or not tools are wired; an app context with its own tools still doesn't. With tools wired, the memory prompt offers "your tools or your general knowledge" as the fallback | **Bug fix (upstream PIM too).** With web search on, the memory advisor was skipped in general chat, so nothing saved was ever recalled there: "What is my favorite color?" got "I don't have information about your personal preferences" after the answer had been saved (verified live in pim-desktop) |

## 0.5.0: selectable vector store backend

| Change | Why |
| --- | --- |
| The two pgvector stores moved from `VectorStoreConfig` to `PgVectorStoreConfig`, active when `pim.ai.vector.store` is `pgvector` or unset; the advisors stay in `VectorStoreConfig` and use whichever `pimVectorStore` / `pimConversationMemoryStore` beans the backend supplies | pim-desktop runs on an embedded H2 database and supplies its own stores under the same names; every existing deployment keeps pgvector with no configuration change |

## 0.4.0: the event bus without the AI stack

| Change | Why |
| --- | --- |
| The skills' generated DTO records (`ConversationResponse`) are generated in `ai-core`, the only module that uses them; `events-core` no longer depends on `aisl-runtime` or the validation API | `events-core` pulled Spring AI, the Ollama client, Netty and Reactor into everything that only needs the event bus - the desktop UI above all (114 jars, 104 MB for a thin client). Now only `ai-core` carries them |
| `apps-runtime` declares `slf4j-api`, `storage-core` the validation API | They had relied on them arriving through `events-core` |

## `events-apps` (added in 0.2.0)

Ported from PIM `e0afb800`'s `events` module: the 22 types PIM's `ui` and `client-api` need beyond
the kernel (computed as the transitive closure of their imports), plus `SlashCommandOwner`. The
app-specific types (Journal, Mail, Plan, Task, ... messages and data) stay with their apps.

| Change | Why |
| --- | --- |
| The rich replies `HtmlResponse`, `HtmlNotification`, `CardUpdate`, `ViewContent`, `FormView`, `OpenFile` are `AppUiMessage` records (`AppUiMessage extends UiMessage`), not members of `UiMessage` | The kernel's `UiMessage` stays plain-text only, so the headless API can't carry HTML by type |
| `SystemMessage.SystemCommandRequest` is not a `ClientRequest` | **Security fix** (upstream bug below): operator commands travel only inside one process (Local mode), never from a remote client |
| The form support of upstream's `client-api` codec is `AppWireCodec`, built on the kernel codec through a new `EventMessageWireCodec.builder(base, additionalPackages...)` | One definition of the type allow-list; the kernel codec still refuses the `events.form` package (tested) |
| `AppWireCodecTest`: the Task/Plan sample payloads are replaced with this layer's own types, plus a test that the kernel codec refuses form fields | The Task and Plan apps aren't here |

## `apps-runtime` (added in 0.3.0)

Moved from pim-ui 0.1.0 (itself from PIM `e0afb800`'s `ui`), so a server can serve the app layer
without the desktop UI: `ModuleDirectoryRequestHandler`, `ActionRelayHandler`,
`LiveModuleDirectory`, `ClientContextHandler`, `ClientSessionBroadcaster` (+ Base, NoOp), with
PIM's `ActionRelayHandlerTest` and `ModuleDirectoryRequestHandlerTest`.

| Change | Why |
| --- | --- |
| Package `com.knoden.pim.apps` (was `com.knoden.pim.ui` / `.ui.client`); `AppsRuntimeConfiguration` scans it | Not UI code. Note: the two Messengers' module id (last package segment) is now `apps`, so their switch is `pim.apps.active` (default on) |
| Javadoc links to pim-ui's `ModuleRegistry` became `{@code}` mentions | That class stays in pim-ui |
| (after 0.63.0) `ActionRelayHandler` and `AdHocFormHandler` relay only to a module shown to the profile asking (`LiveModuleDirectory.findShown`, the rule `all()` uses); anything else is dropped and broadcast as `RequestRefused` | A client can name any module id, including an administration page it was never shown. Those pages re-check the role themselves, so nothing leaked; this refuses at the relay too, and the server audits it. PIM had no hidden pages |

## `workspaces` (added in 0.7.0)

The pimi loader, ported from PIM `e0afb800`'s `workspaces` module: `WorkspaceClasspathEnvironmentPostProcessor`
(registered in `META-INF/spring.factories`), `PimiPackageReader`, `PimiDescriptor`,
`WorkspaceManifest`, `WorkspaceSelectionPreferences`, `WorkspaceProperties`, `WorkspaceLoadResult`,
`WorkspaceStartupNarrator` and `WorkspaceConfiguration`, with PIM's `PimiPackageReaderTest`,
`WorkspaceManifestTest` and `WorkspaceStartupNarratorTest`. PIM's `plugin` module (a pf4j
`PluginManager` nothing uses) is not ported.

| Change | Why |
| --- | --- |
| New `TrustedPimiStager`: each `.pimi` is copied into an owner-only temp folder, and the copy is hashed and must match `pim.workspaces.trusted.<id>` (SHA-256) before it goes on the class path | **Security.** Upstream loads every jar in the folder, unchecked, with the application's full privileges. Loading the checked copy closes the window between the check and the load. A checksum is bound to its id |
| Refused pimis are logged, listed in `WorkspaceLoadResult.refusedPimiIds` and narrated at startup | A refusal must be visible, not a silent absence |
| No default folders: `pim.workspaces.dir` and `pim.workspaces.pimis-dir` must be set, or nothing loads; the selection file is `pim.workspaces.selection-file` (optional) | Upstream defaults to `~/.pim/...`: a server would read code from its service account's home folder |
| `pim.workspaces.additional-pimis-dirs` (0.9.0): further pimi folders searched after `pimis-dir`, first match wins | An application can ship pimis in a folder it manages while a user's own build in `pimis-dir` still wins; every package still passes the trust check |
| Workspace and pimi ids must match `[A-Za-z0-9][A-Za-z0-9_-]{0,63}` | Upstream rejected only `/`, `\` and `..`; ids name files |
| The loader, `TrustedPimiStager` and `PimiPackageReader` log through Spring Boot's `DeferredLogFactory` (`PimiLog`), since 0.7.1 | They run before Spring Boot's logging starts; logged directly, their lines (a refusal included) were lost, seen live in pim-desktop. Upstream has the same loss |
| New `PimiMigrations` (0.8.1): each loaded pimi's Flyway scripts at `db/pimi/<id>/` (`db/migration/pimi/<id>/` until 0.11.0) run with their own history table, after the application's own migrations (0.8.2) and before JPA's `EntityManagerFactory`; only where Flyway is on the class path | Upstream lets Hibernate create app tables (`ddl-auto: update`); here schema changes go only through migrations and Hibernate only validates, so a pimi must bring its own. The scripts moved out of `db/migration` in 0.11.0: an application on Flyway's default location scans it recursively and ran them too, failing on the duplicate V1 |
| `WorkspaceProperties` has explicit accessors instead of Lombok | Its Javadoc links them, and javadoc doclint runs as errors |
| Doc references to PIM's `CLAUDE.md`, `ContextColors` and the engine's workspace picker name their repos | They aren't in this library |

## Upstream bugs fixed here

Present in PIM at `5579971a`. The last column is where the government edition fixed it: entries in these six modules ship in this library; `server`/`not ported` entries are the government edition's server edge and stay there. PIM has since fixed three of them: the "save to memory" JSON entry (`80e1a80c`) and, in its final security patch before being archived on 2026-10-02, the per-profile conversation state (`257353be`, ported from here) and the remote operator commands (`4dbd9c4a`: it refuses `/reload`, `/restart-daemons` and `/status` at the STOMP bridge, keeping app slash commands client-sendable). The rest stay open in PIM for good.

| Severity | Where upstream | Bug | Fixed here in |
| --- | --- | --- | --- |
| High | `ai` `BaseConversationStore`, `ConversationSkillGate` | In-memory conversation state keyed by client-chosen id only. In Remote mode a second user who knows or reuses a conversation id reads its history (verified live), can save a copy into their own tenant, or clear it | `ai-core` `ScopedConversationId` |
| High | `engine` `DefaultSystemOperationsService` via `SystemCommandRequest` | Any connected Remote user can run `/reload` and `/restart-daemons` | not ported (see above) |
| Medium | `storage` `ConversationRecord`, `StorageData`, and any other `@Lob` field on Postgres | Content stored as Postgres large objects: outside the tenant-tagged row, never deleted with the row | `storage-core` entities |
| Medium | `profile` `DefaultCurrentProfile` + server mode's required `PIM_PROFILE_ID` | Work with no bound profile silently runs as the configured fallback profile | `server` `ServerCurrentProfile` |
| Medium | `security` `SecurityConfiguration` key store default `${user.home}/.pim/keystore.p12` | A server process reads (and on credential creation writes) the running user's desktop key store, protected by the non-secure mode's default password; the "recovery key" stored there is never read | `security` switch + removal |
| Low | `storage` `StorageData` | Primary key is the storage key alone although rows are tenant-scoped: two profiles using the same key collide (an error, and a way to learn another profile uses a key) | `storage-core` 0.39.0 (`StorageDataId`: profile and key) |
| Medium | `security` `BaseCredentialService.verifyCredential` | Sign-in tells which usernames exist by its time: for an unknown name the "fake" check compares the password with itself, which isn't a hash and returns at once (measured with PBKDF2 at 310,000 iterations: about 85 ms for a real user, 0.3 ms for an unknown one). A locked account or expired password also answered without a check, and a database fault was logged as "Credential not found" | `security` (after 0.63.0): one real check on every path, an unknown name against a hash made once in the configured algorithm |
| Medium | `ai` `VectorStoreService` (`search`, `searchByConversation`, `searchByUser`, `deleteByConversation`, `hasMemory`, `size`), `pimRagAdvisor`, `pimMemoryAdvisor`, `DefaultRagService`, `DefaultAdvisorChainFactory` | Search or delete across every profile's memories in the shared store; `deleteByConversation` by a client-chosen id | `ai-core` (after 0.63.0): every remaining search and delete filters by the current profile; the rest removed |
| Medium | `ai` `DefaultAiOrchestrationService.save` + the `QuestionAnswerAdvisor` in `chat` | "Save to memory" stores the conversation as JSON (roles, per-message timestamps), whose embedding scores below the advisor's 0.70 threshold even for the question it answers, so saved memories are never recalled in a later conversation (verified live) | `ai-core` transcript text + 0.55 threshold (also ported to PIM, `80e1a80c`) |
| Medium | `ai` `DefaultAiOrchestrationService.chat` | With web search configured (PIM's default), the memory advisor is skipped in general chat, so saved memories are never recalled there (verified live) | `ai-core` 0.6.0 |
| Medium | `security` `DefaultKeyService.storeSecret`/`getSecret` | A secret survives only until the key store is read back from its file: the file kept the ciphertext without its salt, and `getSecret` then returned the ciphertext as the secret (a reload test with real encryption shows it; nothing stored secrets yet) | `security` 0.21.0 (the stored form carries the salt) |

## Port log

Upstream fixes are ported deliberately, never merged wholesale.

| Date | Upstream commit | What was ported | Notes |
| --- | --- | --- | --- |
| 2026-11-02 | `ToolPromptBudgetTest` (PIM `ai`, 82e9459e) | The measured tool-prompt ceiling (15,200 characters of system prompt and tool definitions, ~3,000 tokens for mistral-nemo) as `ai-core`'s `ToolPromptBudget`, enforced per turn | Upstream only tested its fixed contexts; here every turn is measured and general tools that don't fit are left out, since editions add MCP servers of any size |
