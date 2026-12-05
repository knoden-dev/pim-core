# Contributing

Thank you for your interest. Contributions (merge requests) aren't accepted yet: Knoden is putting a
contributor agreement in place first, and this file will say so when it is.

Bug reports and questions are welcome as GitLab issues. Please report security problems privately
to security@pim.knoden.com, not in a public issue.

## Writing a pimi: where its events go

A pimi builds against released pim-core jars and should never need a change to pim-core.

- **Its own events stay in the pimi.** Declare them as a `sealed interface` extending
  `EventMessage`, with `record`s for the events, in the pimi's own package
  (e.g. `com.knoden.pim.pimi.recipes.RecipeMessage`). The event bus needs no registration.
- **Never use pim-core's packages.** Don't put classes in `com.knoden.pim.events.messages` or
  `com.knoden.pim.events.data`. A package split across jars breaks under Java modules, and the wire
  codec admits every type in those packages, so each class you add there widens what it will
  deserialize.
- **UI input arrives through `ActionRelayMessage`.** A client sends the module id and the raw
  save, submit or form values. The pimi's `ContextHandler` builds its own event from them, so a
  pimi never needs a type on the wire.
- **Replies go out as `AppUiMessage`s** (HTML, forms, views).
- **Shared services use the generic contracts already in pim-core.** For example,
  `MemoryMessage.Remember`/`Record` keyed by the pimi's own `source` and `key`, and
  `StorageMessage` for files.

pim-core gets a new event only when several modules have to share it (the kernel, the AI layer, or
more than one app), and then only in a generic form, keyed by strings, that later pimis can reuse
without another pim-core release. An event named after one pimi does not belong in pim-core.
