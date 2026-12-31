# Paid pimi licences - design

> **Status: built.** pim-core's part 2026-12-11 (`workspaces`, package `catalog`); the Licences page
> and Import a licence 2026-12-31, in pim-apps' Apps page, for PIM Desktop and PIM Multiuser (with
> its audit); in their next releases. The owner decided how paid pimi are
> sold: annual subscriptions, and the customer keeps what they received if they stop paying. This
> document says how an edition checks that, offline. Prices are not part of it.

## The model

- A paid pimi is sold as a **yearly subscription to updates**. The licence names the pimi and an
  **updates-until** date.
- **Builds released on or before that date install and keep working forever.** A build released
  after it is refused, with a message saying the licence's updates ended on that date.
- **A lapsed licence never switches anything off.** Nothing checks the licence when a pimi
  loads or runs, so no pimi stops working on a date. A lawyer's open matter, or anyone's data, is
  never held hostage to a payment.
- **No network, ever.** The licence is a signed file the customer imports, checked against a public
  key built into the edition. That keeps it within CM-7 and works the same on Desktop, on a
  firm's server and in gov editions.

This is a licence that keeps honest customers honest, not copy protection. The software runs on the
customer's own machine, and a determined person can patch any Java program. The contract and the licensee's
name, shown in the app, do the rest. We don't add obfuscation, hardware binding or call-home checks:
each costs privacy or reliability and stops no one who wants to cheat.

## Where the model needs more

The model above is the default for every paid pimi. Three cases need more on top of it:

1. **The pimi relies on a service Knoden runs and pays for** (hosted sync, AI quota Knoden
   pays for, a paid third-party API behind Knoden's key). The pimi's code follows the licence as
   usual, but the service is a real subscription: it stops when payment stops, through the
   service's own `accounts` entitlement, checked by that online service, never by a licence file.
   A pimi that uses the customer's own key or local AI has no such cost and needs no split.
2. **Government and larger organisations** often want their own terms: a perpetual licence plus a
   maintenance contract, a site licence, or a fixed term set by procurement. The licence file
   covers all of these: a distant `updates-until` date, a large `seats`, or several ids in
   `pimi`. Only the contract differs; the edition's check is the same.
3. **The pimi's value is content that goes stale** (rule sets, tax tables, form templates). After a
   lapse the customer keeps working software with outdated content. That's acceptable, but
   the pimi must show its content date (for example "rules as of March 2027") wherever the content is
   used, so nobody relies on stale rules without knowing.

## The licence file

A UTF-8 properties file with a detached signature, the same shape as the pimi catalog:

```
licence.format=1
licence.id=6f1c2b0e-...            # unique, so a licence can be named in support and revoked lists
licence.issued=2026-12-07
licensee.name=Example & Partners LLP
licensee.contact=office@example.com # optional
pimi=example                        # comma-separated pimi ids this licence covers
updates-until=2027-12-07
seats=5                             # recorded, shown, not enforced (see below)
```

- Signature: ECDSA P-256 / SHA-256 over the file's exact bytes, DER, base64, the same as
  `PimiCatalogVerifier` (FIPS 186-5, runs on any FIPS 140-3 provider). The verifier should reuse
  that code.
- **A separate key pair from the catalog's.** The catalog key says which builds are genuine; the
  licence key says who paid. They're kept apart because:
  - once Stripe sells licences on its own (below), the licence key must live on the accounts server, while the
    catalog key stays on the owner's machine;
  - if one key leaks, the other is unaffected.
  
  The edition carries both public keys and accepts several of each, so either key can be rolled over.
- A renewal is a new file. The edition keeps every valid licence it was given and uses the latest
  `updates-until` for each pimi. Older files never need deleting.

## Where the check happens

Only at **install and update** time, in `PimiInstaller`, which already works only from a verified
catalog entry:

1. The catalog entry says the pimi is paid (`pimi.<id>.licence=paid`; `free` or blank means free,
   as today) and when this build was released (`pimi.<id>.released=2027-03-01`, a new field). Both
   come from the signed catalog, so the customer can't change them.
2. If the pimi is paid, the installer asks the licence store for the latest `updates-until` among
   verified licences that list this pimi id.
3. It installs if `released <= updates-until`. Otherwise it refuses with
   `PimiInstallRefusedException` and a plain message: no licence, or the licence's updates ended on
   a given date.

The loader is unchanged: it still loads any pimi whose SHA-256 is trusted. Once a build is
installed, the licence is never consulted again.

A paid pimi with no `released` date in its catalog entry is refused: a catalog error must not open a
paid pimi to everyone.

## Kernel and editions

- `workspaces` (the pimi loader layer, never the kernel) has the primitives: `PimiLicence`
  (parse), `PimiLicenceVerifier` (signature, sharing `P256Signatures` with the catalog's),
  `PimiLicenceStore` (one owner-only `<licence.id>.licence` file per licence, in the signed form the
  issuer sends) and the installer check. `PimiLicenceSigner` (`keygen`, `sign`) is the issuer's tool.
  An edition turns licences on with `pim.workspaces.licence.public-keys` and `pim.workspaces.licence.dir`;
  without a licence key there is no store and the installer refuses every paid pimi.
  `PimiCatalogSigner` refuses to sign a catalog with a paid entry that has no `released` date, and
  the catalog refuses a `licence` that is neither `paid` nor `free`, so a typo can't make a paid
  pimi free. No price, customer list or
  Stripe code ever goes into pim-core.
- Editions add the screen: an "Import licence" page that shows the licensee, pimi and
  updates-until date for each licence, plus a line in About. Editions also configure the licence public key(s), as they do the
  catalog keys.
- Server and gov editions send imports and refused installs through `AuditService`
  (administrative action / refused request; AU-2). The licence file's contents aren't secret, but
  the audit entry records only its `licence.id`, not the whole file.

## Seats

`seats` is recorded and shown, not enforced. A firm's server knows how many accounts it has, so
the edition may warn an administrator who goes past it, but never blocks a login. Counting seats
strictly would mean refusing a lawyer at the worst moment, which isn't worth what it protects.

## Issuing licences

1. **Now (manual):** the owner signs a licence with a small `PimiLicenceSigner` tool (same pattern
   as `PimiCatalogSigner`, run in the owner's own terminal, passphrase-protected key, never in a
   repo) after a contract or paid invoice, and emails the file. In `accounts` the sale is an
   entitlement with `source='manual'` and the licence id in its note.
2. **Later (Stripe):** a paid Checkout or renewal webhook creates or extends the subscription
   entitlement, and the accounts server signs a licence with the licence key it holds and sends it to the customer.
   The edition checks the file the same way. Stripe is only how the money arrives.

## Decided 2026-12-11

- **Security fixes after a lapse: strict.** No build released after `updates-until` installs, fixes
  included; the customer keeps the builds they have and renews to get fixes. A security-only
  exception can be added later without changing licences.
- **Trials: none at launch.** The free app a paid pimi builds on is the
  way to try it.
- **Revocation: not yet.** Add a signed `revoked` list to the catalog after the first refund or
  chargeback actually needs one.
