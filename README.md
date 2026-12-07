# PIM core

The shared headless engine every PIM edition builds on, published as versioned artifacts, plus the
optional app layer (`pim-events-apps`) that editions with apps and a UI add on top. It has no
UI, no apps, and no server edge (REST/STOMP, accounts, audit): those belong to the editions that
consume it, such as PIM Desktop, PIM Multiuser and our government tools.

| Artifact (`com.knoden.pim.core`) | Role |
| --- | --- |
| `pim-profile` | Who a unit of work acts for; tenant scoping, propagated across the event bus |
| `pim-events-wire` | The messages that cross the client/server boundary, the client allow-list (`ClientRequest`), their JSON codec |
| `pim-events-core` | Event-bus kernel (`BaseEventService`) and server-side messages; re-exports `pim-events-wire`. No AI dependency. Also the capability interfaces storage implements, so a module can learn about storage without depending on it: `HouseholdDirectory` (read-only membership) and `StorageAvailable` (storage answers `StorageMessage`s here; a client has none) |
| `pim-events-apps` | **Optional app layer** for editions with apps and a UI: context handlers, `PimModule`, module descriptors, form fields, form views and output-area HTML helpers, rich `AppUiMessage` replies (HTML, cards, views, forms, files), module directory / action relay / usage / color messages, local-only operator commands, and `AppWireCodec` (the wire codec plus forms). The headless edition doesn't depend on it |
| `pim-apps-runtime` | **Optional**, the engine side of the app layer: the live module directory (from `PimModule` beans), the Messengers that answer a client's module directory request and relay its module actions, and `ClientSessionBroadcaster` (a server supplies the real one, `@Primary`). The nav bar's usage ranking asks storage over the bus where a `StorageAvailable` is present, and is empty where none is (a client). Import `AppsRuntimeConfiguration` |
| `pim-workspaces` | **Optional**, the pimi loader: puts the active workspace's `.pimi` packages (apps built as plain jars) on the class path before Spring scans, and announces them. Every package must match the SHA-256 configured for its id (`pim.workspaces.trusted.<id>`), or the one recorded when it was installed from a verified catalog (`pim.workspaces.installed-trust-file`), or it is refused. A catalog (`workspaces.catalog`) is a publisher-signed list of pimis and their checksums: `PimiCatalogVerifier` accepts it only under a configured P-256 key (ECDSA/SHA-256, FIPS-capable), `PimiCatalogStore` keeps the newest and refuses an older one, and `PimiInstaller` installs a package the edition fetched only if it is the build the catalog vouches for. A catalog entry may mark the update worth telling people about (`important-since`, a version no newer than the entry's, with an optional one-line `important-note`): `Entry.isImportantFor(installed)` is true only when updating from `installed` crosses it, so an edition can announce those and just list the rest. The kernel never downloads. These beans exist only where `pim.workspaces.catalog.public-keys` holds a key (then `catalog.dir`, `pimis-dir` and `installed-trust-file` must be set). A publisher signs on their own computer with `PimiCatalogSigner` (`keygen <key file>`, then `sign <key file> <catalog>`; passphrase-encrypted PKCS#8 key, never in a repository). A pimi may say which pim-core releases it runs on (`core-min`/`core-max` in its `pimi.properties` and its catalog entry; `0.51` covers every 0.51.x, see `PimiVersions`): of the trusted builds found in the pimi folders, the newest that runs on this core loads, and if none does the startup narration says why. `PimiInstaller` refuses (`PimiInstallRefusedException`) a build for another core, one older than the build already there, or an update that changes or drops a database step (`db/pimi/<id>/V*`) that build brings; added steps run at the next start. The core's own version comes from the jar (`PimCoreVersion`); a development (`-SNAPSHOT`) core checks no ranges. Does nothing until the application sets `pim.workspaces.dir` and a pimi folder (`pim.workspaces.pimis-dir`, then any `additional-pimis-dirs` in order - e.g. the pimis an application ships with); import `WorkspaceConfiguration` for the startup narration. In an application with Flyway, each loaded pimi's own migrations (`db/pimi/<id>/` in its package, outside the application's `db/migration`, history table `pimi_<id>_schema_history`) run before JPA starts, with the application's Flyway configuration (its migration role); where that defines `${appRole}`, the pimi's grants for that role (`db/pimi-grants/<id>/`) run too, and a pimi with tables but none is refused |
| `pim-security` | Credentials (PBKDF2/BCrypt, lockout), crypto, optional key store (no built-in password: an edition sets `pim.security.keystore.password`); the backup file format every edition writes (`backup`: recovery key, chunked AES-256-GCM) Moving a person's data travels in one `.pim-export` file (`backup.PortableArchive`): a folder zipped and encrypted with a passphrase the person chooses (PBKDF2-HMAC-SHA256, 600,000 rounds, then `BackupCipher`'s authenticated chunks); a lost passphrase means a new export. Opening it treats the file as hostile even after it decrypts: plain relative names only, sizes counted as bytes arrive, totals bounded by the edition's `Limits`, and the folder emptied again on any failure. |
| `pim-storage-core` | Tenant-scoped persistence: key/value data, AI conversation records, and files. Other modules store data by sending `StorageMessage` commands over the bus; only storage touches the database or the disk for them. Files: `StoreFile`, `ReadFile`, `DeleteFile`, `ListFiles`, each answered by its own follow-up (`FileStored` or `FileStoreFailed`, and so on), the failure carrying a reason for the user. For uploads from a server edge, `FileStorage.keep` streams a file in and keeps it once per content (`<sha256>.<ext>`, with the name it is shown under, numbered if taken), within a per-file and per-folder limit; apps ask about kept files over the bus (`DescribeFiles`, `FindFile`). `FileStored` also says where the file is on this machine, for an app's `OpenFile` or `ShowFile` (opened, or shown in its folder, locally, or offered as a download by a server, which finds a profile's folder with `StorageOwner.folderName`); nothing but storage writes there. A file belongs to the profile owning the work in flight (or the household acting) and to the app naming itself as `context`: `<pim.storage.files.dir>/<owner>/<context>/<path>`, owner-only folders and files, written whole or not at all. Paths are relative; names that could leave the app's folder, pass through a link or misbehave on Windows or macOS are refused. No default folder: until an edition sets `pim.storage.files.dir` (absolute), every file request is refused. One file is at most `pim.storage.files.max-bytes` (default 50 MB). Erasing a person whose account is being deleted: an edition with accounts sends `ProfileMessage.Erase` for a disabled account; storage deletes, as that person, every row they own in every tenant-scoped table (found from the JPA metamodel, so every app's are covered), their files, and their place in a household (the household goes too if they were its last member), and the AI deletes their whole vector memory. Each answers `ProfileMessage.Erased` for its part (`storage`, `memory`); erasing is safe to repeat, and the edition deletes the account only once both parts are done Moving a person's data (`ProfileMessage.Export`/`Import`, every edition, the desktop too): storage writes, as that person, every row they own in every tenant-scoped table as JSON lines (found from the JPA metamodel, element collections and `@ManyToOne` links included) and their files, into `storage/` of the edition's folder, and reads them back only into an empty account, in one transaction. Generated ids are given anew and links are pointed at them: a plain field holding another row's id needs `@PortableReference(Target.class)` (an outside id `@NotAReference`), and every app checks with `PortableReferences.unmarked` in a test; a file path inside the person's storage folder needs `@PortableFileLocation`. Timestamps set on insert get the exported values back. An app with a value built from ids (IM's thread key) adds a `PortableImportStep` bean, run last in the import's transaction with where each old id went. Nothing in the file decides the tenant, an existing row, or what a reference may reach; a table or field this PIM lacks is left out and listed. A household's shared data stays with the household. Shared spaces (`storage.space`, docs/SHARED_SPACES.md): like a household's tenant, but many per person, each with its own members and managers, and screens that keep a named person off whatever else is true (an edition's `SpacePolicy` says who may set them). `SpaceTenantScope` is the only way in: no open transaction, and the current profile must be on the space, not screened and the space not being deleted, read from the tables at each entry. Changes are `SpaceMessage` commands, applied with the space row locked and answered by `SpaceChanged`; `SpaceDirectory` answers who is on what, only to the people on it. Editions create the tables from `docs/spaces-migration.sql`. |
| `pim-ai-core` | Conversation orchestration, the two core AISL skills and their generated DTOs, prompts, RAG retrieval, pgvector memory; the only module that carries Spring AI. Each turn stays under the tool prompt budget (`ToolPromptBudget`, `pim.ai.tool-prompt-budget-chars`, default 15,200 characters of system prompt and tool definitions, where local models stop calling tools): an app's own tools always go, general tools (web search, MCP, document search) are added cheapest first while they fit, and the rest are left out of that turn with a WARN. Agents (`ai.agent`, for PIM's own apps, not pimis yet): an `Agent` (instructions, its tools, the tools it may run without asking, at most 6 tool calls and 3 minutes by default; it must fit the same budget) runs on `AgentRunner` for the signed-in profile only. Any tool not listed as free pauses the run (`NEEDS_APPROVAL`, with the pending call to show) until `resume` with the user's yes or no, which covers only that call. A run ends in a plain `Stop` value, never an exception's details; a finished run that asked for approval offers an `AgentMessage.RunFinished` record (no content) for the app's Messenger to publish for auditing. Built on Spring AI's own tool loop, so it can move onto Spring AI's agent support when that is released. Memory: what the user saves is what PIM learns them from. Apps keep each record they save through `MemoryMessage.Remember` and drop deleted ones with `Forget`; records saved before an app did that are caught up once per person (`CatchUpCheck` when the person opens the app, `CatchUpWanted` only if their memory lacks that app's records at that version, then `CatchUp`). General chat recalls up to 4 saved memories per question. An app's skill gets them too when its `.aisl` action declares `param(saved)`: the AI module fills it with up to 3 of the person's memories closest to their last line (`SavedMemoryRecall`, each cut to 300 characters), unless the app passed its own; with nothing close, the skill's own default stays. Daily AI limits: every request to the chat model, whatever answers it (the local model, a shared remote key or a person's own key), counts against `pim.ai.limit.per-person-per-day` and `pim.ai.limit.total-per-day` (0, no limit, by default; an edition's `AiUsageLimits` bean sets them while it runs). Over a limit, the request is refused before it reaches the model, with a message for the person. Counts are in memory, per calendar day Moving a person's data: the AI writes their memory into `memory/` (texts and metadata, never the owner or embeddings) and embeds it again on import under ids of the new owner's own, only into a memory with nothing that moves. Shared spaces (docs/SHARED_SPACES.md): what an app remembers for a space comes wrapped in `MemoryMessage.InSpace` and is kept under the space, never in the person's memory; `SpaceMemoryScope` checks `SpaceDirectory.mayEnter` at each message, `SkillMessage.InvokeInSpace` gives a skill the space's memories only, and a deleted space's memory is dropped on `SpaceMessage.Deleted`. Memory rebuilt from data that moves anyway stays behind: app records and their markers (the apps' catch-up brings them back) and document passages (the documents app indexes the moved documents again). |
| `pim-household` | **Optional**, households as in PIM: a few people on one installation who share some things, each keeping the rest to themselves. Takes `HouseholdMessage` requests (create, invite, accept, decline, leave, remove; from a page, never typed commands), checks them against the `HouseholdDirectory` storage implements, and sends storage the change, answering only once storage has applied it. Who can be invited is the edition's `ProfileRoster` (a server's accounts); pending invitations and removals are told when someone's session starts. Storage keeps the membership tables (`household`, `household_member`, `household_invite`, `household_removal_notice`; each edition's migration creates them), re-checks every rule in one transaction, enters a household's tenant only for a member (`HouseholdTenantScope`), and deleting a household (its last member leaving, confirmed) purges its rows in every tenant-scoped table and its files |

It carries the hardening from our government work and its fixes for bugs still open in PIM: conversations keyed by
(profile, id) so one user can't reach another's by reusing an id, no `@Lob` content outside the
tenant row, no fallback identity, no client-sendable operator commands. See `UPSTREAM.md`.

Licensed AGPL-3.0 (`LICENSE`, `NOTICE`). To use pim-core in a closed-source application, ask Knoden
for a commercial license: hello@pim.knoden.com.

## Where it comes from

The shared engine in this repository is part of the successor to the original **Knoden PIM** (<https://gitlab.com/knoden/pim>), which was
archived in October 2026. That repository is kept exactly as it is, as the historical version: its
code, releases and downloads stay available and still run, but it gets no more changes.
Development continues here and in the other `knoden/pim-*` repositories.

## Using it

The artifacts are in this project's public GitLab package registry, and depend on
`com.knoden.aisl:aisl-runtime` from `knoden/aisl-core`'s. Resolve each Knoden group only from its
own registry, and everything else only from Maven Central:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri("https://gitlab.com/api/v4/projects/86961681/packages/maven") } }
            filter { includeGroup("com.knoden.pim.core") }
        }
        exclusiveContent {
            forRepository { maven { url = uri("https://gitlab.com/api/v4/projects/86960067/packages/maven") } }
            filter { includeGroup("com.knoden.aisl") }
        }
        mavenCentral()
    }
}
```

```kotlin
// build.gradle.kts: take only the modules you need, all at the same version
dependencies {
    implementation("com.knoden.pim.core:pim-ai-core:0.63.0")
}
```

Both registries are public, so no token is needed (pim-desktop's `settings.gradle.kts` has the full
block). An air-gapped mirror must proxy both registries.

## Build and release

Requires JDK 25 installed locally.

```bash
./gradlew build cyclonedxBom
```

A release is a tag: push a tag such as `v0.64.0` and CI builds, runs every gate, then publishes version `0.64.0`
of every module. A `SNAPSHOT` build refuses to publish; jars are reproducible.

Supply-chain controls from our government work: dependency locking, SHA-256 verification of every artifact,
CycloneDX SBOM, `-Xlint:all -Werror`, javadoc doclint as errors, `--warning-mode fail`, gitleaks,
OSV-Scanner, and OWASP dependency-check once `NVD_API_KEY` is set.
