# Developer documentation

Welcome. These pages explain how Health Journal is built and how to contribute. They are written in English so contributors from any country can join. The app itself is available in English and Dutch.

Health Journal is an offline-first Android app for logging weight, blood pressure, blood glucose, waist, activity, migraines, oxygen saturation, fluid intake and medication. It is a personal logging tool, not a medical device: it shows ranges and never gives advice or a diagnosis.

## Reading order

| # | Page | Read it to |
|---|------|------------|
| 1 | [Getting started](getting-started.md) | build, test and run the app |
| 2 | [Architecture](architecture.md) | understand the three modules and the dependency rule |
| 2a | [C4 diagrams](c4.md) | see the system at four zoom levels: context, containers, components, scenarios and deployment (Mermaid) |
| 2a1 | [Dependency injection (Hilt)](dependency-injection.md) | see how Hilt is set up, the three modules, how ViewModels and receivers get their objects, and how to add a binding (Mermaid) |
| 2b | [Design](design.md) | see the principles, quality goals, screen map, state flow, layout rules, medication design and the migraine screens |
| 3 | [Life of an entry](life-of-an-entry.md) | follow one blood pressure reading through every layer (the best way to learn the code) |
| 4 | [Conventions](conventions.md) | know the rules the code follows |
| 5 | [Testing](testing.md) | see what is tested where and how to run it |
| 6 | [Releases](releases.md) | understand versions, tags and the release build |
| 6a | [Publishing on F-Droid](fdroid.md) | see the F-Droid metadata in the repo, the `fdroiddata` recipe, the steps to get listed and what each release needs |
| 6b | [Installing with Obtainium](obtainium.md) | see how users install and update the APK from the GitHub releases with Obtainium, the settings, and what a release must keep doing so it keeps working |
| 7 | [Database](database.md) | see every table and how they relate (entity-relationship diagram) |
| 8 | [Pillbox](pillbox.md) | see the medication feature (Today, Medications, Adherence, reminders), where it lives and what it looks like |
| 8a | [Migraine](migraine.md) | see the migraine log (step form, personal tags, History card and graph), where it lives, how the form is hosted twice and what is tested |
| 8b | [Fluid](fluid.md) | see the fluid log (drink tiles, gauge, personal limits, History graph and calendar), where it lives, the data rules and what is tested |
| 9 | [Continuous integration](ci.md) | see which GitHub Actions run, what they check, how Dependabot is used and how to run the same checks locally |
| 10 | [Graphs](graphs.md) | see how the History graph view is built, with the waist and glucose graphs as worked examples, and a checklist for a new graph |
| 11 | [Privacy and security](privacy-and-security.md) | see offline-first rules, SQLCipher database encryption, key provider, app lock and backup exclusions |
| 12 | [Backup and restore](backup.md) | read the portable encrypted backup (`.hjbackup`): functional and technical views, create and restore flows, merge rules |
| 13 | [Mindfulness (the feature)](mindfulness-feature.md) | see the 🪷 area: what the user can do, screen map, domain model, how the breathing timer works, the session object, saved choices, tests, how to extend, build status (Mermaid) |
| 13a | [Mindfulness (decisions and wording)](mindfulness.md) | read why it is shaped this way: scope, the agreed safety wording, content licences and references |
| 14 | [Adaptive layouts](adaptive-layouts.md) | see when the bottom bar becomes a navigation rail, the content width cap, and how to test other window sizes |
| 15 | [iOS port & greenfield guide](ios-port-and-greenfield.md) | architectural guide for an iPhone port (Native Swift/SwiftUI vs .NET MAUI / KMP), Linux CI/CD, UI/UX systems review and greenfield Android redesign |
| 16 | [FHIR-based export](fhir-based-export.md) | see the FHIR-based export format, offset rules, target Nictiz zib profiles and privacy rules |
| 17 | [FHIR-based import](fhir-based-import.md) | see the FHIR-based import rules, size limits, duplicate matching, preview and merge behaviour |

How-to guides for common changes:

- [Add a metric](how-to/add-a-metric.md)
- [Add a translation](how-to/add-a-translation.md)
- [Change a range label](how-to/change-a-range-label.md)
- [Change the database](how-to/change-the-database.md)

## Where the other knowledge lives

The developer docs say *how*. Two other places say *why* and *what*, and these pages link to them instead of copying them:

- **[Architecture Decision Records](../adr/0001-record-architecture-decisions.md)**: why a decision was made (hexagonal architecture, Room, NHG ranges, units, and more). All ADRs are in `docs/adr/`.
- **[OpenSpec specs](../../openspec/specs/README.md)**: what the system must do, as requirements with scenarios. Proposed work lives in `openspec/changes/`.

## Contributing

Start with [CONTRIBUTING.md](../../CONTRIBUTING.md). It explains the flow: propose with OpenSpec, implement, test, update the docs, add a changelog entry.
