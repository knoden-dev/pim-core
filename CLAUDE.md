# Project Rules: PIM core (shared engine library)

> **Note for AI agents:** read this before every task. Every PIM edition builds on this library,
> including the government edition, so its rules apply here in full.

## What this repo is
- The **shared headless engine**: `profile`, `events-wire`, `events-core`, `security`,
  `storage-core`, `ai-core`, plus the optional app layer `events-apps`, published as `com.knoden.pim.core:pim-<module>`. Editions (the government edition,
  later PIM itself and client builds) consume released versions; they never copy this code.
- **Kernel plus one optional app layer.** No UI, no apps or pimis themselves, no server edge
  (REST, STOMP, accounts, audit, TLS): those live in the editions. The kernel modules hold only
  what every edition needs. `events-apps` holds only the contracts that apps and a UI share
  (context handlers, forms, views, rich replies), `apps-runtime` the engine side that serves them
  (module directory, action relay), and `workspaces` the pimi loader; the headless edition never
  depends on any of them, and nothing in the kernel may depend on them. None may depend on JavaFX
  or any UI toolkit.
- **Pimis load only when trusted.** The loader refuses any `.pimi` whose SHA-256 isn't the one
  configured for its id, and loads the verified private copy, never the original file. Never add
  a default folder, a "trust everything" switch, or a path that skips the check.
- **Pimis bring their own schema.** A pimi's tables come from its own Flyway scripts
  (`db/pimi/<id>/`, run by `PimiMigrations` with a per-pimi history table), never from Hibernate;
  the same "never edit an applied migration" rule applies to them. Keep them out of
  `db/migration`: an application's own Flyway scans that recursively and would run them too.
  They run with the application's Flyway configuration (on a server, the migration owner, never the
  role the application connects as); where that defines `${appRole}`, each pimi also brings that
  role's grants, DML only, at `db/pimi-grants/<id>/`, or it refuses to start.
- **The kernel stays HTML-free by type.** HTML, form and view replies are `AppUiMessage`s in
  `events-apps`; never add an HTML-carrying type to `events-wire`/`events-core`'s `UiMessage`, and
  never admit the `events.form` package in the kernel codec (`AppWireCodec` does that).
- PIM, PimSupport and aisl-framework are never modified from here. Changes from PIM are ported
  deliberately and logged in `UPSTREAM.md`. The AISL framework comes from `aisl-core` releases.
- Development is local: build, test, merge to main freely; push main only in batches. A pipeline
  runs only for a release tag (`v<major>.<minor>.<patch>`; CI publishes it), and a release is only
  for a major update, the kind users get an update notice for: batch everything else into it.
  Never republish a version.
- **No release ever breaks a consumer** (owner, 2026-12-13). Editions and pimi built against an
  older release must keep compiling and linking against every newer one: every pimi shares one
  class loader with these libraries. So changes are additions only:
  - Never remove or rename a public or protected type, method, field or constructor, nor change
    its parameters, return type or throws. Add the new one beside it and `@Deprecated` the old,
    which keeps working.
  - An interface gains only `default` methods; a public class never becomes final or abstract; a
    record gains a component only with its old canonical constructor kept as an overload.
  - A sealed type may gain permitted subtypes, so code switching over another module's sealed type
    has a `default` branch.
  - The other contracts are additions-only too: message and wire formats (new optional fields
    only), configuration properties, `pimi.properties` and catalog keys, and migrations (never
    edit an applied one).
  - `checkApiCompatibility` (part of `check`, so of every build and CI) enforces the API part with
    japicmp against `apiBaselineVersion` in `gradle.properties`: binary and source compatibility
    of every published module. Set `apiBaselineVersion` to each release once it is published;
    never lower it, never skip the check, never add exclusions to pass it.
  - The check and the pimi packaging rules are this repo's build plugins (`gradle-plugins/`:
    `com.knoden.pim.api-compatibility`, `com.knoden.pim.pimi`), released with pim-core as
    `com.knoden.pim.core:pim-gradle-plugins`. Every PIM build applies them, every library its gate
    and every pimi its packaging; a rule changes there, never in a copy in some build.
  - Versions: patch for fixes, minor for new features; a breaking release doesn't exist.

## Where new code goes (owner, 2026-12-12)
The layers, each extending the one below: **pim-core** (this repo, stable) → **pim-apps** (open:
shared app code, the free personal apps) → a private layer for paid pimi → the **pimi**
themselves, which hold little code (AISL skills, customizations not worth sharing) and bring no
libraries of their own.
- **pim-core is stable and almost never changes**: library updates, security and bug fixes.
  Anything else needs the owner's OK each time, and only for what every edition needs and can't
  live in pim-apps (the government edition doesn't use pim-apps, so what it needs stays here).
- **No new app-driven code here.** New message and data types, storage (entities, repositories,
  migrations) and libraries that an app or pimi needs go in pim-apps (or the private layer for
  paid pimi), extending pim-core's contracts in the Interface → Base → Default → Specialized
  pattern. When an app needs the engine to behave differently for it (AI routing, recall), add a
  generic hook here once (owner's OK) and let the app contribute its part from pim-apps; never
  write one app's case into pim-core.
- **Applies to new work.** What is already here stays; core keeps its useful events.

## Government security rules
Each rule names its government source (NIST SP 800-53 control, SP 800-218 SSDF practice, FIPS);
rules marked *our practice* are ours, not the government's.
- **No outbound network by default.** *(NIST SP 800-53 CM-7)* No feature may call the internet unless an operator
  configures it. Local Ollama on the same host or network is the only default AI backend. Web
  search, MCP, cloud AI, cloud storage and model auto-download stay out of core.
- **Every artifact comes from one place.** *(SP 800-218 PW.4; SP 800-53 SR-11)* Maven Central / Plugin Portal by default, or the
  internal mirror named by `PIM_MAVEN_MIRROR`. Knoden's own libraries (`com.knoden.aisl`) come
  only from their GitLab package registry, scoped with `exclusiveContent` so nothing else can
  resolve from there; use released versions only, and bump `aislVersion` deliberately. Never add `mavenLocal()`, jitpack, snapshot or
  milestone repositories, SNAPSHOT dependencies, `includeBuild` of a sibling checkout, or a
  toolchain auto-download resolver. The one exception is the development-only
  `-PpimDevCheckouts=../pim-core,...` switch in the consuming repos' `settings.gradle.kts`: it
  builds against sibling checkouts on a workstation so a change can be tried across repos before
  release, refuses to run in CI, and never feeds a release. It stays strictly verified: if it
  needs an artifact only a sibling's own build uses, copy that sibling's pinned entry into the
  consumer's `gradle/verification-metadata.xml`.
- **Every dependency change updates the pins.** *(SP 800-218 PW.4; SP 800-53 SR-11)* After adding or bumping a dependency or plugin,
  regenerate `gradle.lockfile`s (`--write-locks`) and `gradle/verification-metadata.xml`
  (`--write-verification-metadata sha256`) from an **empty** `GRADLE_USER_HOME`; a warm cache
  silently omits entries. Include `:ui:resolveJavafxPlatforms` in that run so every desktop
  platform's JavaFX jars are pinned, not just the build host's. Prove it with a second build on another empty cache.
- **The build stays clean.** *(our practice)* `-Xlint:all -Werror` for Java and `--warning-mode fail` for Gradle.
  Fix warnings; don't suppress them without a comment explaining why.
- **No IDE dependency.** *(our practice)* Everything builds, tests and runs from a plain command line. No IDE files
  in the repo.
- **Secure defaults.** *(SP 800-53 CM-7, SC-8, SI-11)* Bind to loopback unless configured; never leak stack traces, exception
  names or server identity in responses; TLS on any non-loopback listener.
- **Least exposure at the edge.** *(SP 800-53 AC-3, AC-6, CM-7)* A client may only send message types explicitly marked as
  client-sendable (the `ClientRequest` allow-list pattern); REST endpoints get the same treatment.
- **No fallback identity, no shared buckets.** *(SP 800-53 AC-3, IA-2)* Work with no authenticated profile must fail, never
  act as a default user. Any in-memory state keyed by a client-supplied id (conversation ids in
  particular) must also be keyed by the profile (`ScopedConversationId`), or one user can reach
  another's data by reusing the id.
- **Schema changes only through migrations.** *(SP 800-53 CM-3)* Add a new `db/migration/V<n>__*.sql`; never edit an
  applied one, never let Hibernate change the schema (`ddl-auto: validate`). Grant the application
  role only what it needs, in the migration.
- **Verify on a real server.** *(our practice)* Web-layer test slices (MockMvc) don't run the servlet error dispatch
  or real TLS; security behavior must also be checked against a running server.
- **Security-relevant actions are audited.** *(SP 800-53 AU-2, AU-3, AU-12)* Logins, account and permission changes, refused
  requests and administrative actions go through `AuditService`, in the same transaction as the
  change where there is one. A denial is audited even though the request fails. Never write
  secrets or conversation content into an audit entry.
- **Crypto must be FIPS-capable.** *(SP 800-53 SC-13; FIPS 140-3)* Don't add a new crypto primitive or provider without checking
  it can run on a FIPS 140-3 validated provider.
- **No secrets in the repo** *(SP 800-53 IA-5(7))*, including test fixtures. CI runs gitleaks on every pipeline.
- **Every CI job is a gate.** *(our practice)* Never mark a security job `allow_failure`.

## Architecture rules (carried over from PIM)
- **Modularity:** no direct dependencies between peer domain modules; cross-domain communication
  goes through the Spring `ApplicationEvent` bus. `events`, `security` and `profile` are the shared
  kernel below the domain tier. The composition roots (`server-core` and the launchers) may depend on everything.
- **Worker vs. Messenger:** each app has exactly one `Default[App]EventService` that owns its
  `@EventListener`s and calls the bus-unaware Worker services that hold the business logic.
- **Interface → Base → Default** for services and event services. Prefer polymorphism over enums,
  flags and switch statements.
- **Events are immutable `record`s** in the events module. Commands get a follow-up event;
  broadcasts don't. No generic ACK/NACK.
- **AI:** exclusively Spring AI, local Ollama by default. Domain modules never depend on Spring AI
  and never use `@Tool`; AI tools are contributed as `ToolCallbackProvider` beans from outside the
  AI core. An app's (or pimi's) tools are one `<context>ToolCallbackProvider` bean, offered only
  in that app's own context, never in general chat or another app's; that is what keeps many pimis
  from growing any one turn's prompt. The one exception (owner, 2026-12-14): a skill a user wrote,
  run from general chat by a `ChatTurnTaker` as an agent (`UserSkillAgents`), gets the tools the
  user granted it, for that run only. Tools offered to such skills carry a `ToolKind`; a send tool
  never runs without asking, and after a tool read someone else's text, changes ask too. Every turn stays within `ToolPromptBudget` (past ~3,000 tokens
  of prompt and tools, local models answer empty): never bypass it, and keep an app's own system
  prompt and tools well under it, since those are never trimmed.
