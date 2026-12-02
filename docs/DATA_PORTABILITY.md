# Moving your data: export and import (design)

Status: draft, 2026-12-02. Not built yet. Decisions marked **Owner** are open.

## Goal

A person can take everything PIM keeps for them out of one PIM and into another: from the demo server
to their own PIM Desktop, from Desktop to a Multiuser server, from one server to another, or into a
fresh install as a backup. One file holds all of it. The same code runs in every edition.

"Everything" means:

- **Every app's data:** each row the person owns in every tenant-scoped table, child rows and tag
  lists included. As with erasing, the tables are found from the JPA metamodel, so a new app or pimi is
  covered without anyone adding it to a list.
- **Saved AI conversations** (storage's `conversations`) and **key/value storage** (`storage_data`).
- **The AI's memory:** every document in the vector store with the person's `userId`.
- **Files** kept through storage (`<files>/<owner>/<app>/...`), uploaded documents included.
- **Secrets, optionally:** the person's own tokens and keys (Social, IM, their own AI key; on Desktop
  the AI service, lookups and web search keys).

Not included: the account itself and its password (the target has its own account), the audit log
(it belongs to the server), anything belonging to others, such as a household's shared data
(**Owner**: include it when the person is the household's only member?), and app settings that are
the server's, not the person's.

## The file

One `.pim-export` file, a ZIP, encrypted as a whole with a passphrase the person chooses when
exporting (AES-256-GCM, key from the passphrase by a memory-hard KDF; **Owner**: always encrypted, or
optional). It holds personal data, possibly secrets, and it will sit in a Downloads folder.

Inside:

```
manifest.json          format version, exported at, source edition and version, every app's id and
                       schema version, counts per table, SHA-256 of every entry
rows/<entity>.jsonl    one JSON object per row, in the entity's field names
files/<app>/<path>     the person's files, as stored
memory.jsonl           vector documents: id, text, metadata, embedding, embedding model and dimensions
secrets.json           only if chosen: name -> value (inside the encrypted file, never apart from it)
```

## Export

Runs as the person (`ProfileContext.runAs`, as erasing does), so it reads exactly what they can read.
Storage writes rows, conversations, key/value data and files; the AI writes the memory; each module
holding secrets adds its own when asked. Over the bus, like `ProfileMessage.Erase`: an `Export`
command, each part answering with its piece, the edition assembling the file once every expected part
has answered. Audited on a server (who, when, size; never content).

On a server the file is built in the background and offered once as a download to the signed-in
person, then deleted. On Desktop it is saved where the person picks.

## Import

Into the signed-in person's own account, never anyone else's: the tenant comes from the session, never
from the file.

- **Into an empty account only, first version** (**Owner**). Merging into an account that already has
  data raises duplicates and conflicts that a first version doesn't need. The demo case, a new
  Desktop, a new server account, a restore, are all empty.
- **Rows get new ids where ids are numbers.** 22 of today's entities number their rows; those
  numbers would collide in another database. Import gives each row a new id and rewrites every
  reference to it: JPA associations automatically, plain number fields that are references (Mail's
  `accountId`, for instance) by a `@PortableReference(MailAccountRecord.class)` marker the app puts on
  the field. Entities with UUID ids keep them.
- **Versions:** an app's rows import only into the same or a newer version of that app. A newer app
  upgrades older rows the way its migrations would; an older one refuses, saying which app is too
  old. An app the target doesn't have is skipped and listed.
- **Memory:** embeddings are reused when the target uses the same embedding model and dimensions;
  otherwise the texts are embedded again on the target (slower, same result).
- **Encrypted diary entries** stay encrypted: their key comes from the person's passcode and the salt
  travels in their own diary rows, so the same passcode opens them on the target.
- **One transaction for the rows**, so a failed import leaves the account empty, not half full; files
  and memory after, and a failure there is reported with what got in.

The file is untrusted input, so: size limits before and while unpacking (no ZIP bombs), every path
checked like storage's own file rules, every row validated as its entity, no table outside the
metamodel, no tenant or id from the file trusted, audited, rate-limited on a server.

## Where it shows

- **Every edition:** a "Move your data" page: Export (choose a passphrase, choose whether to include
  secrets) and Import (choose the file, enter its passphrase).
- **Demo server:** "Your demo ends on <date>. Export your data to keep it in your own PIM", on the
  demo notice and in the last days. This turns the demo's 7 days into a way to start, not a dead end.
- **Paid hosting:** the way to leave, which people should know exists before they pay (and which
  GDPR's right to data portability expects).

## Order of work

1. pim-core: the `@PortableReference` marker, row export/import from the metamodel with id
   remapping, files, conversations and key/value data (storage); memory (ai-core); the file format
   and its encryption; the bus messages.
2. pim-apps, pim-documents: the markers on plain reference fields; a round-trip test per app (export,
   import into an empty account, compare).
3. Editions: the page in Multiuser (browser) and Desktop; secrets from the vaults each edition has.
4. A round trip on real installs: Multiuser to Desktop, Desktop to Multiuser.
