# Shared spaces - design

> **Status: phases 1-3 done, released in pim-core 0.71.0 (2026-12-07)** (tenant seam, membership, screens, purge; memory kept per space; audit and read-only closed spaces). First user: Knoden's law-firm product
> (pim-law, private), where a space is a **matter** and the walls between matters are an ethical
> requirement. PIM Multiuser can use the same thing for team spaces later.

## Why households aren't enough

A household (`pim-household`, `storage.household`) is already a shared tenant: its rows live in
the ordinary tenant-scoped tables under `household:<uuid>`, Hibernate filters every query to it,
only a member gets in (`HouseholdTenantScope`), and deleting it purges every table and its files.
That is exactly the isolation a matter needs.

What doesn't fit is the shape. A person is in **one** household ("you're already in a household or
team"), and a household is a group of equals who invite each other. A lawyer is on dozens of
matters at once, and a firm must be able to keep a named person **off** a matter (a screen),
whatever anyone else does.

So: a second kind of shared tenant, **space**, built on the same seam, with its own membership.
Households are left exactly as they are.

## Decisions (owner, 2026-12-07)

1. Shared spaces are an engine feature in **open pim-core**, so the code that keeps matters apart
   is public. Everything law-specific (matters, parties, conflict check, time) is in pim-law.

## Proposed rules

1. **A space is its own tenant: `space:<uuid>`.** Same tables, same code as personal data; a
   space's rows can't appear in a personal query or another space's, because Hibernate won't let
   them. `space:` is a reserved prefix like `household:` (storage refuses a profile id starting
   with it).
2. **Many spaces per person.** Membership is `space_member (space_id, profile_id, role,
   added_by, added_at)`. Roles: `MEMBER` (reads and writes the space's data) and `MANAGER`
   (also adds and removes members). The one who opens a space is its first manager.
3. **Screens beat membership.** `space_screen (space_id, profile_id, reason, set_by, set_at)`:
   a screened person can't be added, and setting a screen on a member removes them in the same
   transaction. Who may set or lift a screen is the edition's decision (`SpacePolicy`, below);
   by default nobody can, so an edition without the idea never gets one by accident.
4. **The check is next to the data, every time.** `SpaceTenantScope` (storage) is the only entry:
   no open transaction (Hibernate fixes the tenant when the session opens), and the current
   profile must be a member and not screened, read from the tables at that moment. A space id on
   an event is a claim, never trusted. Leaving, removal and screening take effect on the next
   entry; nothing caches membership.
5. **Not propagated.** Like households, the scope covers one explicit piece of work on one
   thread. Messages that act on a space carry its `spaceId`; storage (and the AI, rule 6) enter
   the scope themselves after the check.
6. **Memory never crosses the wall.** Today the vector store keys memory by person
   (`MemoryDocument.FIELD_USER_ID = profileId`). Anything remembered while acting in a space is
   stored under the **space's** tenant id instead, and recalled only inside that space. A person's
   own memory never receives a space's content, so removing or screening them leaves nothing of the
   matter behind in their memory. General chat outside a space never searches any space. Memory
   messages gain an optional `spaceId`; the AI module checks it with the same `SpaceDirectory`
   before using it.
7. **Files follow the tenant.** `BaseFileStorage` already writes under `TenantScope.active()`, so a
   space's files go to `<files.dir>/space:<uuid>/<app>/...` (folder name sanitised as for
   households) with no new code beyond accepting the new kind.
8. **Closing and deleting are different.** *Closing* a space (a matter ends) makes it read-only and
   keeps everything: firms must keep files for years. *Deleting* purges rows, files and memory, as
   for a household, and only a manager may do it, with confirmation. A retention period is the
   edition's setting, never a default deletion.
9. **Every change is announced for audit.** Opening, closing, deleting, adding and removing
   members, setting and lifting screens, and every **refused** entry produce a `SpaceMessage`
   follow-up an edition's audit listener records (pim-server's `AuditService`). Contents never go
   into those events, only ids, who and what.
10. **Who sees what exists.** A person sees only the spaces they're in. A space's name may say
    who the client is, so even the list of spaces is filtered by membership. A manager-level
    "all spaces" view, needed for a conflict check, is the edition's (pim-law asks storage with
    a firm-admin role the edition defines), not a general engine feature.

## Placement (same as households)

- `TenantScope` (`profile`): a second entry, `callAsSpace(UUID)`, prefix `space:`; entering a
  different shared tenant from inside one still throws.
- `SpaceDirectory` (capability interface), `Space`, `SpaceMember`, `SpaceMessage` (`events-core`).
- Tables (each edition's migration creates them, as for households), `SpaceDatabaseHandler`,
  `DefaultSpaceDirectory`, `SpaceTenantScope`, `SpaceDataPurger` (`storage-core`,
  `storage.space`).
- A space's files over the bus: `StorageMessage.InSpace` wraps a file request (read, delete,
  list, describe, find) for the space's files, and `StorageMessage.CopyIntoSpace` copies one of the
  person's kept files (an upload) into the space; storage enters the space for each with its own
  checks, and a refusal is the request's failure, saying nothing about the space.
  `TenantScope.activeSpace()` tells a sender which space it is acting in.
- A closed space's files are read-only as its rows are: `DefaultFileStorage` asks
  `ClosedSpaceWriteGuard` before every store, keep and delete, and a refused file write is audited
  (`WRITE_CLOSED`) like a refused row write.
- `SpaceEntry` (`events-core`, capability interface): storage work inside a space from a module
  without storage (pim-documents' catalog), with storage's own checks and audit; storage's
  `SpaceTenantScope` implements it. `TenantScope.dataOwner(person)`: who owns data kept outside
  the tenant columns (memories, indexed passages, caches) - the space inside one, else the person.
- `SpacePolicy` (`events-core`, interface): `mayOpen`, `mayScreen`, with a default that allows
  opening and refuses screening. pim-law supplies its own.
- The memory change (rule 6) in `ai-core`.
- No new optional module for v1: spaces have no typed commands or narration of their own. The
  edition's app (pim-law's matters) sends `SpaceMessage` requests from its pages.

## Phases

1. **DONE (2026-12-07) - Tenant seam + membership + tests.** `TenantScope` space entry, the tables, directory,
   handler, `SpaceTenantScope`, purge. Proven with real Hibernate + H2 like
   `HouseholdTenantScopeIntegrationTest`: both isolation directions, two spaces apart, a
   non-member and a screened member refused, removal effective on the next entry, a screen
   removing a member in the same transaction, purge removing only the space's rows and files,
   a profile id `space:...` refused, no entry mid-transaction. Each guard mutation-checked
   (remove it, watch its test fail).
   Built as designed, plus:
   - **Every change locks the space row first** (`SpaceRepository.lockById`), so two managers
     removing each other at once can't both pass the "last manager" check. A space never loses
     its last manager: leaving, removal, demotion and a screen are all refused for them.
   - **Not on it and doesn't exist get the same answer** ("you're not on that space"), so trying
     ids reveals nothing. Someone the policy lets screen is told more, since screening doesn't need
     membership.
   - **Who can be added** is the edition's `ProfileRoster`; without one (Desktop) nobody else can.
   - **Erasing an account** (`ProfileDataEraser`) takes the person off every space first, so an
     account given the same id later can't inherit a matter; their screens stay for the same
     reason, and what they wrote stays with the space.
   - **Tables:** each edition adds `docs/spaces-migration.sql` as its next migration when it takes
     this release (checked on PostgreSQL 18: applies, row lock works, app role DML only).
   - Not yet: closed spaces are recorded and shown, but storage doesn't refuse writes in them
     (open question below); spaces have no memory of their own until phase 2.
   Proven by `SpaceTenantScopeIntegrationTest` (24 cases, real Hibernate + H2 + production
   `TenantConfiguration`), `ProfileErasureIntegrationTest` (a case for spaces), `TenantScopeTest`
   (3 for spaces). Eleven guards mutation-checked, each caught: the screen, membership and
   deleting checks in `mayEnter`, the entry check, the no-transaction check, the reserved `space:`
   prefix, a screen removing the member, last-manager on leave, erasure forgetting spaces, and the
   purge entry's sealed and manager checks.
2. **DONE (2026-12-07) - Memory (rule 6).**
   - **One owner rule** (`ai.vector.MemoryOwner`): inside a space scope every store, recall and
     delete is the space's (`space:<uuid>` as the memory's owner, ids derived from it); otherwise
     the person's, as before. A household scope doesn't change it.
   - **Apps wrap messages** in `MemoryMessage.InSpace(spaceId, Remember | Forget | CatchUpCheck |
     CatchUp)`; the AI module enters `SpaceMemoryScope` (the same `SpaceDirectory.mayEnter` check,
     read at each message) and drops the message if refused, never falling back to the person's own
     memory. A catch-up check is answered `InSpace(spaceId, CatchUpWanted)`.
   - **Skills:** `SkillMessage.InvokeInSpace(spaceId, invoke)` runs the whole skill as the space, so
     its `saved` memories are the space's only; refused with a reply saying so.
   - **Deleting:** storage broadcasts `SpaceMessage.Deleted` after a delete; the AI module forgets
     that space's memory, only once `SpaceDirectory.isGone` says it no longer exists.
   - **Moving a person's memory** (`MemoryPorter`) is refused inside any space or household scope.
   - **A write in flight when the space is deleted** (embedding takes about a second on a local
     model) could reach the store after the deletion's forget, under a space nobody can enter. After
     every write into a space's memory the AI module checks whether the space is gone and, if so,
     forgets again (found 2026-12-07 by the law app's check on a running server with Ollama).
   - Not yet: general chat (`AiMessage.Submit`) has no space form; outside a space it never searches
     one. A matter's own chat comes with pim-law.
   Proven by `SpaceMemoryIsolationTest` (12 cases on Spring AI's `SimpleVectorStore`, which really
   filters, with the real memory services and Messenger): kept apart from the person's own memory
   and from other spaces, shared by everyone on the space, refused to someone not on it, nothing
   reachable or left behind after a removal, forget and catch-up kept per space, a space skill given
   the space's memories and not the person's, a deleted space's memory gone and a live one's kept.
   Seven guards mutation-checked, each caught. Storage: a delete announces `Deleted` and `isGone`
   turns true only then.
3. **DONE (2026-12-07) - Audit (rule 9) and read-only closed spaces (rule 8).**
   - **`SpaceAuditObserver`** (events-core), called the way `ConversationSaveObserver` is: every
     change from `SpaceDatabaseHandler` inside the transaction applying it (an observer that throws
     undoes the change), and every refusal: a change refused, an entry refused (`SpaceTenantScope`,
     `SpaceMemoryScope`), a write into a closed space, an account erased off its spaces. Entries
     carry action, actor, space id, subject, applied and a short detail; never the space's name or a
     screen's reason. A refused change commits its entry (the transaction commits with nothing
     changed). pim-server's `AuditingSpaceAuditObserver` writes them to the hash-chained log as
     `space.<action>` (`space.add_member`, `space.entry`, ...), DENIED for refusals.
   - **Closed spaces are read-only in storage:** `ClosedSpaceWriteGuard`, the session factory's
     interceptor (registered by `TenantConfiguration`, which refuses to start if an edition set its
     own), refuses every insert, update, delete and collection change flushed while acting in a
     closed space, and in a space it can't find. A space being deleted can still be purged. Bulk
     JPQL/SQL updates don't pass an interceptor; nothing in a space uses them.
   Proven by `SpaceTenantScopeIntegrationTest` (8 more cases: changes and refusals audited with ids
   only, a change whose entry can't be stored doesn't happen, refused entry audited, open and
   delete audited, erasure audited, a closed space readable but every kind of write refused and
   audited, reopening allows writes, a closed space can still be deleted), `SpaceMemoryIsolationTest`
   (memory refusals audited) and pim-server's `AuditingSpaceAuditObserverTest` (4). Eight guards
   mutation-checked, each caught.
   **Checked on a running server (2026-12-07):** PIM Multiuser built with
   `-PpimDevCheckouts=../pim-core,../pim-server`, its database made by its own `database.sql` on
   PostgreSQL 18 (owner and app roles), the tables from `V5__spaces.sql` (branch `spaces` there).
   A temporary runner (not committed) played a matter through the real bus and beans: open, add,
   a member refused adding, rows shared in the matter and absent from both people's own data, an
   outsider refused data and memory, memory recalled in the matter and in nobody's own, a screen
   shutting a member out of data and memory and blocking re-adding, close, a write refused, reads
   kept, delete. 20 of 20 checks passed; the audit chain verified intact; the 12 `space.*` entries
   carried the right outcome and reason and no matter name or screen reason; nothing of the matter
   was left in the rows or the vector store; the app role could insert but not truncate space
   tables, nor change or delete audit entries. pim-core's space and erasure tests also passed
   against PostgreSQL 18.6 (43 cases).
4. **Release** pim-core (minor version: new API) and pim-server, then pim-law builds matters on it.

## Open questions

- ~~**Closing**~~: decided 2026-12-07, enforced in storage (phase 3).
- **Moving a person's data** (`.pim-export`): a space's data stays with the space, like a
  household's. Exporting a whole space (a matter handed to another firm) is a later feature.
- **Documents per matter**: pim-documents keeps documents per person; it needs to accept a
  `spaceId` the same way. Separate change in pim-documents after phase 2.
