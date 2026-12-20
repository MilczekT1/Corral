# How freezing decides

The single thing worth understanding before you trust the build:

```mermaid
flowchart TD
    START["Rule evaluated"] --> KNOWN{"Rule has an entry<br/>in stored.rules?"}
    KNOWN -->|"No — never frozen"| SEED["Record all violations as debt<br/><b>build PASSES</b>"]
    KNOWN -->|"Yes"| DIFF{"Any violation not<br/>already recorded?"}
    DIFF -->|"No"| PASS["<b>build PASSES</b>"]
    DIFF -->|"Yes"| FAIL["Report only the new ones<br/><b>build FAILS</b>"]

    style SEED fill:#fff4ce,stroke:#b8860b
    style FAIL fill:#ffd7d7,stroke:#b22222
    style PASS fill:#d7f5d7,stroke:#2e8b57
```

Two consequences follow, and they are the questions people actually ask:

- **A rule added today, violated in three months, fails.** The first run records an index entry (with
  zero violations). Three months later that violation is new, so the build fails. It is *not*
  accepted as debt.
- **Commit the `stored.rules` change** produced by that first run. Uncommitted, CI sees no entry on
  any run, takes the left branch above, and absorbs violations silently — a rule that looks armed and
  is not. A Corral upgrade that adds a rule to a group you wire lands there too.
  [CI](configuration.md#ci) makes it fail instead.

> **Changing a rule's predicate invalidates frozen entries for it.** ArchUnit matches known
> violations by their rendered *text*, so widening a rule from `Test`/`IT` to `Test`/`Tests`/`IT`
> rewrites every message it produces — the frozen entries stop matching and the same old violations
> resurface as new ones. That is a breaking change for consumers on the same footing as renaming an
> id: they must re-freeze, which the Corral plugin's `upgrade` skill does for only the rules a release
> changed. Batch predicate changes into a release and say so in the notes.

**ArchUnit never prunes the store.** An entry outlives the rule that wrote it — a rule you deleted
or stopped wiring. On the first rule evaluated,
Corral warns on stderr about every id-shaped `stored.rules` key that no rule registered in that run,
and about the key of a retired id, listed as `<id> (retired, replaced by <replacement>)`;
delete the line and the file it names. A run of a single rule or test class registers only part of
the catalog, so there the warning is expected and lists entries that are still in use.

See also **[Configuration](configuration.md)** for the properties that control the store, and
**[CONTRIBUTING.md § What breaks consumers](../CONTRIBUTING.md#what-breaks-consumers)** for why a
predicate change is a breaking change.
