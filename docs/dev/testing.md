# Testing

Tests are plain JUnit 4 with `kotlinx-coroutines-test`. Robolectric is used only for the tests that need a real SQLite (the encryption migration test (including crash recovery of the file swap), the medication DAO test and the schema migration tests). This keeps `./gradlew test` fast and runnable in CI.

A small instrumented suite in `data/src/androidTest/` covers what needs the real device: the Android Keystore key (`DatabaseKeyProviderTest`) and the native SQLCipher library (`SqlCipherDatabaseTest`: an encrypted database reads back with the same key, does not open with another key and is not plain on disk, and the real plain-to-encrypted migration keeps the rows and leaves no set-aside files). CI runs it on an API 34 emulator in the separate workflow `.github/workflows/instrumented.yml` (only when `data`, `domain` or the Gradle files change); locally, run it before a release that touches storage.

```bash
./gradlew test             # unit tests, all modules
./gradlew :app:lintDebug   # Android Lint (errors fail CI)
./gradlew :data:connectedDebugAndroidTest   # instrumented tests, needs a running emulator or device
```

Both run on every push and pull request. [Continuous integration](ci.md) describes the workflows, the run summary and the artifacts.

## What to test where

| Module | Folder | What |
|--------|--------|------|
| `domain` | `domain/src/test/kotlin/…` | Value object limits, unit conversion, NHG classifiers (both sides of every boundary), handlers with the shared in-memory fakes from `domain/src/testFixtures` (`FakeHealthLogRepository` and the others), plus the guardrails (`ArchitectureGuardrailsTest`, which also fails on a use case nothing calls, and `HandlerRegistryTest`), the backup passphrase rules and use cases (`backup/model/`), the medication model (`medication/model/`, including `AdherenceTest`) and its use cases (`medication/usecase/MedicationUseCasesTest.kt`, which also holds the in-memory `FakeMedicationRepository`), the Migraine model, statistics and tags (`migraine/model/`), and the Mindfulness logic (`mindfulness/model/`: patterns, both timers, session registry, tones, catalogue and credits, Start here) |
| `data` | `data/src/test/java/…` | Mappers (`local/mapper/`), CSV export and import (`csv/CsvAdaptersTest.kt`, `csv/MedicationCsvTest.kt`, `csv/MigraineCsvTest.kt`), repositories against fake DAOs (`repository/RoomRepositoriesTest.kt`, `repository/RoomMedicationRepositoryTest.kt`), the encrypted backup (`backup/BackupFormatTest.kt` with the published test vectors, `backup/RoomBackupSnapshotTest.kt` for the merge and its rollback) |
| `app` | `app/src/test/java/…` | ViewModels (`ui/ViewModelsTest.kt`, `ui/logging/LogFormParsingTest.kt` for the Log form parsing and live previews, `ui/MedicationViewModelTest.kt`, `ui/MigraineLogViewModelTest.kt` with the fakes in `ui/FakeMigraines.kt`, and `ui/backup/BackupViewModelTest.kt` for failures and cancellation), history, timeline grouping (`ui/history/HistoryTimelineTest.kt`), the adaptive layout thresholds (`ui/common/AdaptiveLayoutTest.kt`), weight and blood pressure statistics (`ui/history/charts/WeightStatisticsTest.kt`, `BloodPressureStatisticsTest.kt`, `WaistStatisticsTest.kt`, `GlucoseStatisticsTest.kt`), point selection (`PointSelectionTest.kt`), the Migraine date range (`MigraineDateRangeTest.kt`) and chart maths (`ui/history/`), glucose ranges and label strings (`ui/nhg/`, `ui/MedicationStringsTest.kt`), medication formatting (`ui/MedicationFormatTest.kt`), unit and theme preferences (`settings/`), the metric order (`settings/MetricSlotTest.kt`: default, parsing, dropped and appended slots), saved Mindfulness choices (`settings/MindfulnessPreferencesTest.kt`), the reminder manifest guard (`ReminderManifestTest.kt`: exact-alarm permissions and the events that re-arm), the privacy checks (`PrivacyChecksTest.kt`, which also reads the merged debug and release manifests so a library cannot add INTERNET unseen), English and Dutch strings having the same keys and placeholders (`StringParityTest.kt`) and the repository guardrails (`RepositoryGuardrailsTest.kt`) |

## Rules of thumb

- Put logic where it is easy to test: in the domain, not in a composable.
- Test boundaries: the value just below, on and above each limit.
- Use fakes of the ports, not mocking frameworks.
- A bug fix starts with a failing test.
- A string test can read `res/values*/strings.xml` directly, as `RangeLabelStringsTest` does, to keep English and Dutch aligned.

## Guardrails

`app/src/test/java/nl/healthjournal/app/RepositoryGuardrailsTest.kt` keeps facts that are written in more than one place in step. It reads the files directly, so it runs with `./gradlew test` and in CI. When it fails, the message names the file that fell behind.

| Fact | What must agree |
|------|-----------------|
| Schema version | `version` in `HealthJournalDatabase`, one exported schema per version in `data/schemas`, `MigrationChainTest.CURRENT_VERSION`, the version in `DatabaseKeyProviderTest`, and the version and the next `Migration(n, n+1)` in [Change the database](how-to/change-the-database.md) |
| Migration chain | one `MIGRATION_n_(n+1)` for every version step, all registered in `create`, in order |
| ADR index | numbers without a gap, a matching heading and a Status line in every ADR, and one entry per ADR in the README index |
| Release artifact | the release attaches only the debug APK and its checksum, no app bundle, and the release docs name the same file |
| Command wiring | every `@ClassKey` in `CommandModule` names a handler that exists, handles that request, sits in the map of its kind (command, query or observe query) and returns the response type the request declares, so the casts in `DefaultDispatcher` cannot fail at run time (`command/HandlerWiringTest`; `command/HandlerRegistryTest` checks that no request lacks a handler) |
| Typed validation | every metric Record and Update command turns the bad input a user can type into `DomainError.Invalid(field, rule, params)`, never `Storage` and never a thrown exception, and saves nothing (`domain` module, `metrics/command/MetricValidationTest`) |
| Intended purpose | the README carries the purpose statement the [compliance spec](../../openspec/specs/compliance/spec.md) requires and does not say the app evaluates values against clinical standards |
| Starting values | the picker starting positions equal the ones in ADR 0033, glucose starts empty, and the Log ViewModel does not read sex, height or an ideal to choose a start |

A change that moves one of these facts moves the others in the same commit. A new policy-sensitive default gets a check here, next to the ADR that fixes it.

## Coverage

CI measures line coverage of the unit tests with JaCoCo and prints it, with a code statistics table, on the run summary page. To see it locally, run the tasks below and open the HTML reports under each module's `build/reports`.

```bash
./gradlew :domain:jacocoTestReport :data:createDebugUnitTestCoverageReport :app:createDebugUnitTestCoverageReport
```

The numbers are for information. There is no threshold that fails the build. `scripts/job-summary.sh` builds the summary, and the HTML and XML reports are attached to each CI run as the `coverage-reports` artifact for 14 days ([Continuous integration](ci.md)).

Line coverage when this was written: `domain` about 90%, `data` about 32%, `app` about 20%. The last two look low for a reason, not from neglect: in `data` most lines are the code Room generates for the DAOs, and in `app` most lines are Compose screens and `MainActivity`. Neither can run in a plain JVM unit test. The logic (handlers, mappers, CSV, ViewModels) is covered; the rest needs Robolectric or an instrumented suite.

## Not covered by unit tests

Tests that read the manifest or the string files from disk have those files declared as inputs of the `app` test task (`app/build.gradle.kts`), so a changed file reruns them. Compose screens and the Android back stack are checked by hand (the Mindfulness area too: audio, speech and vibration need a device; other window sizes via `wm size`, see [Adaptive layouts](adaptive-layouts.md)); every schema migration is tested (`data/src/test/java/nl/healthjournal/data/local/MigrationChainTest.kt` against the exported schemas, and `MigrationTest.kt` through the start-up path). Before a release, run the app on a device in English and Dutch, with each Theme choice in Profile (System, Light and Dark), at large font scales (1.3x and 2.0x to verify Dutch labels like "Activiteit" do not clip in tab rows or navigation bars), and install over the previous version to check that data survives ([Change the database](how-to/change-the-database.md)).

## Known gaps

Only the medication DAO is tested against a real database (`local/MedicationDaoTest.kt`); the other DAOs are covered through fake DAOs that mirror the SQL. There are no tests for the Compose screens, and none for the CSV file picker flow. The Robolectric setup can be reused to close most of this. Contributions here are welcome.

## FHIR-based export validation

Sample bundles generated by `FhirBasedBundleWriter` (minimal `Patient` and opt-in `birthDate` + `gender`, with weight, blood pressure and pulse `Observation` resources) were validated locally (not in CI) using the HL7 FHIR Validator (`validator_cli.jar` v7.0.10) against FHIR R4 (`4.0.1`) and Nictiz package `nictiz.fhir.nl.r4.zib2020` version `0.12.1-beta.1`:

```bash
java -jar tools/validator_cli.jar <bundle.json> -version 4.0.1 -ig nictiz.fhir.nl.r4.zib2020#0.12.1-beta.1
```

(`tools/validator_cli.jar` is gitignored and downloaded locally on demand.)

Result (2026-12-15): **0 errors, 4 warnings, 6 notes** on both sample bundles.
- Fixed during validation: `Bundle.meta.source` previously contained spaces; changed to `urn:health-journal:app:<version>:nictiz.fhir.nl.r4.zib2020:0.12.1-beta.1` so it is a valid FHIR `uri`.
- Remaining 4 warnings (accepted best-practice recommendations):
  - `dom-6` on `Patient`: narrative (`text`) is omitted.
  - `Observation.performer` on each of the 3 `Observation` resources: `performer` is intentionally omitted so exported files never carry a person's name or practitioner reference.
