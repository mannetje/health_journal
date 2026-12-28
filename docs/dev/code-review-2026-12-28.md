# Code Review & Independent Repository Audit (2026-12-28)

- **Date:** 2026-12-28
- **Scope:** Full-repository technical and functional audit (`:domain`, `:data`, `:app`, Gradle/CI, ADRs, and OpenSpec specifications)

## Executive Summary

Health Journal demonstrates strong offline-first privacy discipline: `:domain` is pure JVM Kotlin enforced by `ArchitectureGuardrailsTest`, `INTERNET` is absent from all merged manifests (`PrivacyChecksTest`), `.hjbackup` uses sound Argon2id + AES-256-GCM cryptography with strict pre-KDF bounds (`BackupContainer`), and `PlainToEncryptedMigration` handles atomic plaintext-to-SQLCipher swaps with sidecar recovery.

The highest-priority findings to address are:
1. **Main-thread DB bootstrap & silent plaintext fallback:** `HealthJournalDatabase.create(context)` runs synchronously during `Application.onCreate()` via `DataModule`, and `notEncrypted()` silently opens plaintext SQLite on SQLCipher/migration failure instead of failing closed.
2. **Release signing & CI supply chain:** Tagged GitHub Releases currently ship `debuggable` APKs signed with the public `app/debug.keystore` ([ADR 0008](../adr/0008-fixed-debug-signing-key.md)), `contents: write` is granted to the main build job, and GitHub Actions use mutable tags instead of pinned commit SHAs.
3. **Backup & CSV hardening:** `FreshDatabaseBackupSnapshot` deletes unreadable data before temp-DB import/verification, `BackupViewModel.onSaveTarget()` can truncate an existing file on a failed write, and `CsvQuoting.cell()` does not neutralize spreadsheet formula prefixes.

---

## Execution & Verification Scope

- **Executed & Verified Locally:**
  - `./gradlew test` — **Passed** (`BUILD SUCCESSFUL`, all `:domain`, `:data`, and `:app` JVM unit tests).
  - `bash scripts/check-docs.sh` — **Passed** (`docs ok`).
  - `npx --no-install openspec validate --all --strict` — **Passed** (`Totals: 40 passed, 0 failed`).
- **Not Executed Locally (Inferred / Unverified at Runtime):**
  - `:app:lintDebug` (observed passing in CI on PR #87, not run locally).
  - `:app:assembleRelease` R8 runtime smoke test on device/emulator.
  - `:data:connectedDebugAndroidTest` (`DatabaseKeyProviderTest`, `SqlCipherDatabaseTest`) on a physical device or Android emulator.

---

## A. Architecture, Code Quality & Maintainability *(Principal Software Architect)*

### 1. Module Boundaries & Hexagonal Integrity — Verified
- `:domain` is a pure `kotlin.jvm` module (`domain/build.gradle.kts`) depending only on `kotlin-stdlib` and `kotlinx-coroutines-core`.
- `app/src/test/java/nl/healthjournal/app/ArchitectureGuardrailsTest.kt` enforces at test time:
  - No `dagger`, `javax.inject`, or `jakarta.inject` in `:domain` or `:data` ([ADR 0035](../adr/0035-hilt-for-dependency-injection.md)).
  - Context-map isolation across `domain/<context>/{model,usecase,port,command}`.
  - ViewModels cannot import secondary ports or use-case bundles and must return `DomainResult` from handlers ([ADR 0036](../adr/0036-application-boundary-commands-and-queries.md)).

### 2. Composition Root & Main-Thread Bootstrap — Verified Finding (High)
- **Hilt DI (`DataPortsModule`):** `app/src/main/java/nl/healthjournal/app/di/DataPortsModule.kt` provides `@Singleton DataModule(context)`, which is `@Inject`-ed into `HealthJournalApp`.
- **Main-thread DB bootstrap:** `data/src/main/java/nl/healthjournal/data/DataModule.kt` synchronously invokes `HealthJournalDatabase.create(context)` in its constructor. Consequently, `System.loadLibrary("sqlcipher")`, `DatabaseKeyProvider.getOrCreatePassphrase()`, and `PlainToEncryptedMigration.migrate()` execute synchronously on the **main thread** during `Application.onCreate()`.
- **Global mutable state:** `DatabaseEncryptionStatus` (`data/src/main/java/nl/healthjournal/data/local/DatabaseEncryptionStatus.kt`) exposes `@Volatile var state: EncryptionState` as a mutable singleton rather than an observable `StateFlow`. `HealthJournalApp` also retains `companion object { lateinit var instance: HealthJournalApp }`.

### 3. Code Smells & Persistence Modeling — Verified Findings (Medium / Low)
- **Unsafe `!!` assertions:** Multiple `!!` usages exist across `:domain` (`BreathingPattern.kt`, `Adherence.kt`, `Pillbox.kt`), `:data` (`CsvMedicationImportAdapter.kt`, `FhirBasedBundleWriter.kt`), and `:app` (`LogMetricScreen.kt`, `WaistStatistics.kt`, `WeightStatistics.kt`, `GlucoseStatistics.kt`, `ChartSelection.kt`, `AdherenceView.kt`, `NhgLabels.kt`).
- **Numeric precision & foreign keys:**
  - `MedicationEntities.kt` stores decimal doses as `String` (preserving exact decimals) and uses `ForeignKey(onDelete = CASCADE)` on schedules/times/intakes.
  - By contrast, `WeightEntity.kt` and `GlucoseEntity.kt` store `Double` values and index `profileId` without `@ForeignKey` constraints to `profiles(id)`, and persist derived fields (`bmi`, `category`) alongside raw measurements.
- **In-memory DB fallback:** `HealthJournalDatabase.createInMemory(context)` uses `.allowMainThreadQueries()` for `KeyLost` / `isSetAside` states.

---

## B. Security, Privacy & Data Integrity *(Security & Cryptography Engineer)*

### 1. Local Database Encryption & Key Lifecycle — Verified
- **SQLCipher & Keystore wrapping:** `DatabaseKeyProvider` generates a 32-byte `SecureRandom` passphrase wrapped with a non-exportable Android Keystore `AES/GCM/NoPadding` 256-bit key (`setUserAuthenticationRequired(false)` per [ADR 0023](../adr/0023-database-encryption-and-app-lock.md)), stored atomically in `noBackupFilesDir` (`db_key.iv`, `db_key.enc`). StrongBox is attempted on API 28+ with broad `ProviderException` fallback to TEE.
- **Silent Plaintext Fallback (High Finding):** `HealthJournalDatabase.create()` falls back to `notEncrypted(builder, reason)` (opening/writing an unencrypted SQLite database) if `System.loadLibrary("sqlcipher")` fails or `PlainToEncryptedMigration` fails. While surfaced via a UI banner, this violates a strict **fail-closed** security posture.
- **Key rotation:** No versioned wrapping metadata (`db_key.meta`) or key-rotation mechanism currently exists in `DatabaseKeyProvider`.

### 2. Migrations & Crash Recovery — Verified
- `PlainToEncryptedMigration` exports via `sqlcipher_export`, verifies schema version and per-table row counts before swapping, sets aside plain DB + `-journal`/`-wal`/`-shm` sidecars (`.pre-encryption`), recovers interrupted swaps at startup, guards against opening half-restored DBs via `isSetAside()`, and reports `CleanupIncomplete` if plain leftovers remain.
- `BackupRulesTest` and `PrivacyChecksTest` verify that `data_extraction_rules.xml` and `backup_rules.xml` exclude the DB, all sidecars, `.pre-encryption` / `_enc` files, and `no_backup`.

### 3. Portable Backup & CSV Export — Verified Findings
- **`.hjbackup` Container (`BackupContainer.kt`, `Argon2KeyDerivation.kt`):**
  - 56-byte header (magic, version 1, KDF 1 = Argon2id 1.3, cipher 1 = AES-256-GCM, compression, lanes, salt/nonce lengths, memory, iterations, zeroed reserved bytes, 16-byte random salt, 12-byte random nonce) authenticated as GCM AAD.
  - Pre-KDF bounds (`MAX_MEMORY_KIB = 1_048_576L`, `MAX_ITERATIONS = 100L`, `MAX_WORK_KIB_PASSES = 4L * 1_048_576L`, `MAX_LANES = 16`) and gzip expansion cap (`MAX_DOCUMENT_BYTES = 256 MiB`) prevent DoS.
- **Lost-key restore order (Medium Finding):** `FreshDatabaseBackupSnapshot.merge()` calls `DatabaseRecovery.deleteUnreadableData(context)` *before* `HealthJournalDatabase.create(context)` and `RoomBackupSnapshot(fresh).merge(profiles)`. Although `RestoreBackupUseCase.open()` decrypts and validates the backup in memory first, deleting before temp-DB import/verification leaves no on-disk fallback if `merge()` fails mid-way.
- **Backup write verification:** `BackupViewModel.onSaveTarget()` reads back and compares `io.read(uri).contentEquals(bytes)` after `io.write(uri, bytes)`, **but** writing directly to the picked `Uri` can truncate an existing file if `write()` fails partway.
- **CSV Formula Injection (Medium Finding):** `CsvQuoting.cell()` quotes commas, quotes, and newlines per RFC 4180, but does **not** neutralize leading `=`, `+`, `-`, `@`, `\t`, or `\r` characters in user-controlled fields (e.g., `comment`, `name`), creating a spreadsheet formula-injection risk when users open exported CSVs.

### 4. App Lock & OS Surface — Verified
- `AppLockManager` is process-scoped in `HealthJournalApp`, uses monotonic `SystemClock::elapsedRealtime` for timeouts, and `BiometricAuthHelper` uses `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` without `CryptoObject` (intentional per [ADR 0023](../adr/0023-database-encryption-and-app-lock.md) so biometric enrollment changes do not lock out data).
- `FLAG_SECURE` is applied in `MainActivity.applySecureScreen()`.
- `INTERNET` permission is absent and enforced on both debug and release merged manifests by `PrivacyChecksTest`, which also forbids `android.util.Log` outside `HealthJournalDatabase.kt`.

### 5. Release & Supply Chain — Verified Findings (High)
- **Public debug signing & `debuggable` releases ([ADR 0008](../adr/0008-fixed-debug-signing-key.md), `.github/workflows/android.yml`):** GitHub Releases ship `health-journal-${VERSION}-debug.apk` signed with committed `app/debug.keystore`. This leaves `isDebuggable = true` (exposing app data to `adb shell run-as nl.healthjournal` when USB debugging is enabled) and allows anyone to sign an update accepted by Android.
- **CI workflow permissions & pinning:**
  - `.github/workflows/android.yml` grants `permissions: contents: write` to the entire `build` job rather than isolating release publishing into a separate job.
  - Third-party GitHub Actions across `android.yml`, `lint.yml`, `codeql.yml`, and `instrumented.yml` use mutable tags (`@v7`, `@v6`, `@v4`, `@v3`, `@v2`) instead of pinned commit SHAs.
  - No Gradle wrapper validation step or `gradle/verification-metadata.xml` is configured.
- **Dependencies (`gradle/libs.versions.toml`):** `sqlcipher-android = "4.22.0"`, `biometric = "1.4.0"` (stable), `bouncycastle = "1.87"`.

---

## C. Android Engineering, Threading & Lifecycle *(Senior Android Engineer)*
- **Passphrase hygiene:** `BackupViewModel` handles passphrases in `CharArray`, runs Argon2id on `Dispatchers.Default`, and zeroes arrays in `finally` blocks and `onCleared()`.
- **Lifecycle & UI:** `MainActivity` collects flows lifecycle-safely (`collectAsStateWithLifecycle`), and `AppLockManager` consumes `backgroundTimestamp` on foregrounding so configuration changes/dialogs do not trigger spurious locks.
- **ProGuard/R8:** `app/proguard-rules.pro` is empty while `app/build.gradle.kts` enables `isMinifyEnabled = true` and `isShrinkResources = true` for `release`. Future reflection/JNI additions must be smoke-tested on `assembleRelease` *(Inferred)*.

---

## D. QA, Reliability & CI/Test Pyramid *(QA & Reliability Lead)*
- **Strong JVM & guardrail coverage:** Unit tests cover domain logic, Room migrations (`MigrationChainTest`, `PlainToEncryptedMigrationTest`), backup test vectors (`BackupFormatTest`), architecture rules (`ArchitectureGuardrailsTest`), privacy rules (`PrivacyChecksTest`), backup exclusions (`BackupRulesTest`), and ADR index consistency (`RepositoryGuardrailsTest`).
- **Emulator coverage:** `.github/workflows/instrumented.yml` runs `DatabaseKeyProviderTest` and `SqlCipherDatabaseTest` on an API 34 KVM emulator when `data/` or `domain/` changes.
- **Gap:** `BackupViewModel.onSaveTarget()` truncation on partial `write()` failure and `FreshDatabaseBackupSnapshot` temp-DB atomicity are not currently fault-injected in tests.

---

## E. Product & Compliance Review *(Product & Compliance Reviewer)*
- **Offline-first & privacy-by-design:** No `INTERNET` permission, no telemetry/analytics, mindfulness exercises record no usage history, and security settings (app lock, `FLAG_SECURE`) are excluded from `.hjbackup` (`data-backup` spec).
- **Spec/ADR alignment:** Existing code matches [ADR 0023](../adr/0023-database-encryption-and-app-lock.md) and [ADR 0024](../adr/0024-portable-encrypted-backup.md) closely; the main policy gaps are `notEncrypted()` silent plaintext fallback vs. strict fail-closed expectations, and debug-signed releases ([ADR 0008](../adr/0008-fixed-debug-signing-key.md)) vs. production signing.

---

## Prioritized Recommendations

1. **High — Eliminate silent `notEncrypted()` fallback & move DB init off main thread:** Fail closed in `HealthJournalDatabase.create()`, initialize `DataModule` / DB asynchronously off the main thread, and expose `DatabaseEncryptionStatus` via `StateFlow`.
2. **High — Remediate release signing & CI supply chain:** Ship `isDebuggable = false` R8-minified releases signed with a private CI secret (with APK v3 rotation), isolate `contents: write` to a dedicated release job, pin GitHub Actions to commit SHAs, add Gradle wrapper validation + `verification-metadata.xml`, and publish `.sha384` checksums.
3. **Medium — Harden backup atomicity & CSV quoting:** Import/verify in a temp DB before deleting unreadable data in `FreshDatabaseBackupSnapshot`, avoid truncating existing `.hjbackup` files on failed `write()`, and neutralize CSV formula-injection prefixes (`=`, `+`, `-`, `@`, `\t`, `\r`) in `CsvQuoting.cell()`.
4. **Low — Clean up `!!` assertions & Room foreign keys:** Replace unsafe `!!` calls with safe null handling and consider `@ForeignKey` constraints on metric tables in a future schema migration.
