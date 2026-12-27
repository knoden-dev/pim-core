# Moving your data: export and import (design)

Status: 2026-12-02. Built (branch `data-portability` in pim-core, pim-apps, pim-documents, PIM
Multiuser and PIM Desktop) and tried live both ways between the editions; not yet released.
Decisions marked **Owner** are open.

## Goal

A person can take everything PIM keeps for them out of one PIM and into another, and keep it safe:

- **Moving:** from the demo server to their own PIM Desktop, from Desktop to a Multiuser server, from
  one server to another.
- **Backup of one person:** a copy of everything that is theirs, which can bring it back after a
  mistake or move it to a fresh install. (Whole-installation backups already exist; see Backups.)

One file holds all of it. The same code runs in every edition.

"Everything" means:

- **Every app's data:** each row the person owns in every tenant-scoped table, child rows and tag
  lists included. As with erasing, the tables are found from the JPA metamodel, so a new app or pimi is
  covered without anyone adding it to a list.
- **Saved AI conversations** (storage's `conversations`) and **key/value storage** (`storage_data`).
- **The AI's memory:** every document in the vector store with the person's `userId`, except what is
  rebuilt from data that moves anyway (see Import).
- **Files** kept through storage (`<files>/<owner>/<app>/...`), uploaded documents included.
- **Secrets, optionally** (a checkbox, off by default; owner, 2026-12-02): the person's own tokens and
  keys (Social, IM, their own AI key; on Desktop the AI service, lookups and web search keys).

Not included: the account itself and its password (the target has its own account), the audit log
(it belongs to the server), anything belonging to others, such as a household's shared data
(**Owner**: include it when the person is the household's only member?), and app settings that are
the server's, not the person's.

## The file

One `.pim-export` file, a ZIP, always encrypted as a whole with a passphrase the person chooses when
exporting (AES-256-GCM in `BackupCipher`'s authenticated chunks, key from the passphrase by
PBKDF2-HMAC-SHA256 with 600,000 rounds: a memory-hard function such as Argon2 isn't FIPS-approved,
and pim-core's crypto must be FIPS-capable). It holds personal data,
possibly secrets, and it will sit in a Downloads folder or a backup drive. There is no recovery for a
lost passphrase: the person makes a new export while they still have their PIM (owner, 2026-12-02).

Inside (`security`'s `PortableArchive` packs and opens it; each module writes and reads only its own
folder and never sees the file or the passphrase):

```
storage/rows/tables.json        format, and each table with its row count
storage/rows/<Entity>.jsonl     one JSON object per row, in the entity's field names (not the tenant
                                or the version); element collections and @ManyToOne links (as ids) inline
storage/files/<app>/<path>      the person's files, as stored
memory/memory.json              format and count
memory/memory.jsonl             one document per line: id, type, text, time, source, conversation,
                                other metadata; never the owner, never the embedding
edition/manifest.json           the edition's: format, edition id and name, version, exported at, and
                                whether secrets are in; one folder name for every edition, so each
                                opens the others' files (a file without it isn't an export)
edition/secrets.json            only if chosen: [{kind, accountId, value}], kinds ai-key, im, social
```

The zip needs no checksums of its own: every chunk of the encrypted file is authenticated, and a file
changed, reordered or cut short doesn't open.

## Export

Runs as the person (`ProfileContext.runAs`, as erasing does), so it reads exactly what they can read.
Storage writes rows, conversations, key/value data and files; the AI writes the memory; each module
holding secrets adds its own when asked. Over the bus, like `ProfileMessage.Erase`: the edition makes
an empty folder of its own and sends `ProfileMessage.Export(correlationId, profileId, folder)`; storage
and the AI each write their subfolder and answer `Exported` with their part (`storage`, `memory`); once
every part it expects has answered without a failure, the edition adds its own folder and packs the
file. Audited on a server (who, when, size; never content).

A table can stay out of every copy: its migration puts a comment on it that begins with "Not backed up"
(`COMMENT ON TABLE shift_note IS 'Not backed up: ...'`; `NotBackedUp`). The export leaves its rows out, and
so do the editions' own backups. For what must be gone once it's deleted, not come back from an old copy.
Rows that stay may not refer to rows left out. A restore starts with such tables empty.

On a server the file is built in the background, offered as a download to the signed-in person and
deleted after a day. On Desktop it is saved in a folder the person picks.

Both editions run `security`'s `BasePersonalDataMover`, which sends the requests, waits for every
part, packs or opens the file and runs a restore; an edition's subclass only says where files go and
which secrets it has (`PersonalTokens` for Social's and IM's).

## Import

Into the signed-in person's own account, never anyone else's: the tenant comes from the session, never
from the file.

- **Two ways in, first version:**
  - **Into an empty account:** the demo case, a new Desktop, a new server account.
  - **Restore, replacing everything:** for a backup. Erases the person's current data (the same erase
    as deleting an account, `ProfileMessage.Erase`, but the account stays) and imports the file. Asks
    for confirmation, and first makes an automatic export of what is there now, so a wrong file can
    be undone.
  Merging a file into data that is already there (duplicates, conflicts) waits for a later version.
- **Every generated id is given anew**, numbers and UUIDs alike: rows are only ever inserted, never
  merged, and Hibernate won't take an assigned value for a generated id; a UUID kept from the file
  could also be one already used here. Import rewrites every reference to a new id: JPA links
  (`@ManyToOne`, `@OneToOne`) by themselves, plain fields that hold another row's id (Mail's
  `accountId`, Diary's photo `diaryEntryId`, Tasks' `planId`, ...) by a
  `@PortableReference(Target.class)` marker the app puts on the field. A field that only looks like
  one (a mail's Message-ID) gets `@NotAReference`. Each app checks in a test that
  `PortableReferences.unmarked` finds nothing in its entities. A reference may only reach a row read
  in from the same file; one that doesn't is cleared and listed.
- **File paths** kept in rows (Documents' `filePath`, an absolute path) need `@PortableFileLocation`:
  a path inside the person's storage folder is written relative to it and becomes the same file in
  their folder on the new PIM. A file PIM Desktop only refers to where it lies (not copied into
  storage) moves as a path only; the file itself does not move.
- **Timestamps** set on insert (`@CreationTimestamp`, `@UpdateTimestamp`, Spring's `@CreatedDate`...)
  get the exported values back after the insert, so an old note stays old.
- **Versions, first version:** rows are matched by entity and field name. A table or field the
  target doesn't have is left out and listed for the person; a field the file lacks keeps its
  default; a row that doesn't fit the entity (wrong type, fails validation) stops the import. A file
  in a newer format is refused ("update this PIM first"). Upgrading rows the way an app's own
  migrations would (a renamed field, say) waits until an app needs it: it would be the app's own
  hook, called before its rows go in.
- **Memory is always embedded again** on the target, with its model: Spring AI's stores can't return
  embeddings, only search, so export reads the person's memory with a search that accepts every
  score. Each document gets an id of the new owner's own. Memory rebuilt from data that moves anyway
  stays behind: app records and their markers come back through each app's catch-up once its rows
  are in, and document passages are tied to the document's id, which changes, so the documents app
  must index moved documents again (step 2). A saved conversation's summary is stored under the id
  its next save will use.
- **Encrypted diary entries** stay encrypted: their key comes from the person's passcode and the salt
  travels in their own diary rows, so the same passcode opens them on the target.
- **One transaction for the rows**, so a failed import leaves the account empty, not half full; files
  and memory after, and a failure there is reported (the edition can erase and try again). Every part
  refuses an account that already has something: rows, files, or memory that moves.

The file is untrusted input, so: size limits before and while unpacking (no ZIP bombs), every path
checked like storage's own file rules, every row validated as its entity, no table outside the
metamodel, no tenant or id from the file trusted, audited, rate-limited on a server.

## Backups

Whole-installation backups already exist: PIM Desktop's Backup page (everything Desktop keeps, one
file encrypted with a recovery key kept in the system's key store, restored at a restart, a reminder
after 30 days) and Multiuser's `pim-multiuser-backup` (the whole server, by the operator, unattended
from cron). They stay as they are. What export adds:

- **One person's backup on a server:** anyone can download a backup of their own data whenever they
  like, and restore it (the replace-everything import above) without the operator and without
  restoring everyone else.
- **Across editions:** a Desktop backup restores only into Desktop and a server backup only into a
  server; an export goes between them.

Exports use the same encryption as those backups (AES-256-GCM in authenticated chunks, pim-core's
`BackupCipher` in `security`), with the key from the person's passphrase instead of a stored recovery key.
Scheduled per-person exports are not in the first version.

## Where it shows

- **Every edition:** a "Your data" page: Export (choose a passphrase, choose whether to include
  secrets), Import (choose the file, enter its passphrase; into an empty account, or restore and
  replace everything).
- **Demo server:** "Your demo ends on <date>. Export your data to keep it in your own PIM", on the
  demo notice and in the last days. This turns the demo's 7 days into a way to start, not a dead end.
- **Paid hosting:** the way to leave, which people should know exists before they pay (and which
  GDPR's right to data portability expects).

## Order of work

1. **Built 2026-12-02** (pim-core, branch `data-portability`): `ProfileMessage.Export`/`Exported`/
   `Import`/`Imported`; `security`'s `PortableArchive`; storage's `TenantRowExporter`,
   `TenantRowImporter`, `ProfileDataPorter` and its Messenger, file export/import on `FileStorage`,
   the three markers and `PortableReferences`; ai-core's `MemoryPorter` and its Messenger. Tested
   on H2 and once against PostgreSQL 18.
2. **Built 2026-12-02** (pim-apps and pim-documents, branch `data-portability`, building against
   this branch): `@PortableReference` on Diary photos' `diaryEntryId`, Tasks' `planId` (by name:
   Plan is another pimi), Mail's, Finance's, IM's and Social's `accountId`, Social's `postId`, RSS's
   `feedId`, Author segments' `documentId`; `@NotAReference` on outside ids and business keys
   (projects are referred to by name, conversations by their own id); `@PortableFileLocation` on
   Documents' `filePath`; a `*PortabilityTest` per module; IM's thread keys
   (`<accountId>:<chat>`) rebuilt after import by a `PortableImportStep`; documents indexed right
   after an import by the same sweep as at startup. A full round trip through every app waits for
   an edition (step 4).
3. **Multiuser built 2026-12-02** (branch `data-portability`): the Your data page
   (`serverapp.yourdata`): `YourDataMover` sends Export, Erase and Import and waits for both parts,
   packs and opens the file; `PersonalSecrets` takes the person's AI key and Social and IM tokens
   along when chosen. Social's and IM's vaults name a token by profile and account id
   (`pim.im.<profile>.<accountId>`), so a moved token is staged as
   `security`'s `MovingSecrets.stagedAlias` under the account's old id, and each app's own
   `PortableImportStep` (`ImTokensAfterImport`, `SocialTokensAfterImport`) keeps it under the new id;
   whatever is still staged afterwards is dropped. Export files come in through the uploads endpoint
   (`.pim-export`, kept apart from documents, at most one per person), exports go out as a download
   and are kept a day, in `your-data/`, which server backups leave out.
   Tried live (local server, pgvector, Ollama, all three checkouts): export with secrets into another
   account (rows, links, file, memory, document passages, AI key), a wrong passphrase, a restore.
   The live test found two older bugs, fixed on these branches: erasing a person failed when a row
   names another by id and the database cascades (Mail's done-marks; `TenantRowPurger` now orders
   by `@PortableReference` too: this also broke deleting ended accounts), and the documents
   indexing sweep never indexed anything on a server (it got the names files were sent as;
   pim-documents' new `DocumentFilesQuery`).
   **Desktop built 2026-12-02** (pim-desktop, branch `data-portability`): the Your data page
   (`desktop.yourdata`), in a folder the person picks, without the server's limits; Desktop's
   secrets are its AI service's and Lookups' keys (kinds `desktop-ai-service`, `desktop-lookups`:
   any OpenAI-compatible provider, so not the server's Ollama Cloud `ai-key`, which Desktop lists
   as left out, and the other way round) and Social's and IM's tokens. A restore's automatic
   export goes next to the file restored. Only in the window, as Backup.
   The edition code moved into pim-core (`BasePersonalDataMover`, `PersonalTokens`) so both run it.
4. **Round trip done 2026-12-02**: a Multiuser export into a new Desktop, its export into another
   new Desktop (and a restore there), and that file into a Multiuser account: every row, link,
   file, the 2025 dates, memory, and the document indexed again each time (`YourDataRun` in
   pim-desktop, a local server). An edition with the AI switched off would wait for a memory part
   that doesn't come: none ships that way today.
