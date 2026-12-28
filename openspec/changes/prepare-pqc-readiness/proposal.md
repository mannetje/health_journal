## Why

Health Journal stores sensitive personal health and medication records that require multi-decade confidentiality. While its current symmetric primitives (AES-256-GCM, SQLCipher AES-256, and Argon2id) are not broken by Shor's algorithm, the codebase currently hardcodes cryptographic algorithms, lacks versioned key-wrapping metadata and key rotation for the local database, and relies on a public RSA debug signing key (`app/debug.keystore`) without a post-quantum transition or release-provenance path. Establishing cryptographic algorithm agility now prepares Health Journal to adopt NIST-standardised post-quantum cryptography—**ML-KEM (FIPS 203)**, **ML-DSA (FIPS 204)**, and **SLH-DSA (FIPS 205)**—when platform and ecosystem support matures, without disrupting offline-first operation, existing databases, or `.hjbackup` v1 files.

## What Changes

- **Cryptographic Agility Architecture (`:domain` & `:data`)**: Introduce explicit, versioned cryptographic algorithm identifiers, metadata descriptors, and fail-closed algorithm resolution behind narrow `:domain` ports and `:data` adapters—without adding new third-party dependencies or changing ViewModels, UI, or Room schemas.
- **Manual `AppContainer` DI & Off-Main DB Bootstrap (`:app`)**: Align composition-root wiring with ADR 0003 by replacing Hilt (`DataPortsModule` / ADR 0035) with a manual `AppContainer` in `HealthJournalApp`, keeping `appLock` (`AppLockManager`) process-scoped and bootstrapping `HealthJournalDatabase` off the main thread.
- **Fail-Closed Local Database Key Lifecycle & Rotation (`:data`)**: Add versioned key-wrapping metadata alongside `no_backup/db_key.iv` and `no_backup/db_key.enc` (`DatabaseKeyProvider`), retain broad `ProviderException` fallback from StrongBox to TEE, eliminate the silent `notEncrypted()` plain-SQLite fallback in `HealthJournalDatabase` in favor of fail-closed handling, and define an atomic, crash-safe key-rotation and `PlainToEncryptedMigration` recovery contract preserving WAL/SHM consistency.
- **Portable Backup Format Evolution (`:data` & `docs/backup-format/`)**: Preserve `.hjbackup` container v1 (Argon2id + AES-256-GCM) unchanged and fully backward-compatible, retain atomic lost-key restore (`FreshDatabaseBackupSnapshot`) and read-back verification on backup writes, enforce strict fail-closed handling (no silent algorithm downgrade), and define the forward-compatible container v2 extension path for optional asymmetric/hybrid **ML-KEM (FIPS 203)** key establishment if recipient-keyed backups are introduced.
- **Application Signing & Release Provenance**: Remediate release signing by separating debug builds (`app/debug.keystore`) from production release builds (`isDebuggable = false`, R8 enabled, private keystore in CI secrets), isolating the `contents: write` GitHub Release job from untrusted build/test steps, upgrading release checksums to SHA-384 (`.sha384`), and tracking Android Package Manager's future support for ML-DSA/SLH-DSA APK verification.
- **Dependency & Platform Governance**: Audit `net.zetetic:sqlcipher-android` (4.22.0), `org.bouncycastle:bcprov-jdk18on` (1.87), `androidx.biometric` (1.4.0; flagging pre-release `1.4.0-alpha07` if present in downstream/transitive resolution), and Android Keystore (`minSdk` 26, StrongBox/TEE on API 28+), and verify `DatabaseKeyProviderTest` and `SqlCipherDatabaseTest` on the CI emulator job (`instrumented.yml`).

## Capabilities

### New Capabilities
- `crypto-agility`: Explicit cryptographic algorithm identifiers, versioned metadata, fail-closed algorithm selection, key-lifecycle/rotation contracts, and PQC-ready abstractions for key establishment (FIPS 203 ML-KEM) and digital signatures (FIPS 204 ML-DSA / FIPS 205 SLH-DSA).

### Modified Capabilities
- `privacy`: Clarify database key-wrapping versioning, safe key rotation without data loss, and fail-closed cryptographic guarantees while preserving existing SQLCipher, Keystore, and offline-first invariants.
- `data-backup`: Formalize algorithm-agility guarantees for `.hjbackup` (strict fail-closed rejection of unknown versions/algorithms, no silent downgrade) and the forward-compatible extension model for future container versions.
- `platform-android`: Update Android Keystore key-wrapping lifecycle, third-party cryptographic dependency governance, and application signing / release provenance requirements (including tracking Android platform support for PQC APK signatures).

## Impact

- **Modules**: `:domain` (`domain/src/main/kotlin/nl/healthjournal/domain/backup/` and new crypto-agility port/model types), `:data` (`data/src/main/java/nl/healthjournal/data/local/` and `data/backup/`), `:app` (`HealthJournalApp`, manual `AppContainer` replacing `di/DataPortsModule`, `BackupRulesTest`, `PrivacyChecksTest`, `ArchitectureGuardrailsTest`).
- **Persistence & Formats**: Room database schema (v9) and existing SQLCipher databases remain untouched and readable; `.hjbackup` container v1 and `schemaVersion` 1 remain 100% compatible; `FreshDatabaseBackupSnapshot` and `PlainToEncryptedMigration` invariants are preserved.
- **Dependencies**: No new third-party libraries are introduced, and removing Hilt reduces transitive dependency surface per ADR 0003. Existing exceptions (`sqlcipher-android:4.22.0`, `bouncycastle-bcprov:1.87`, `androidx-biometric:1.4.0`) are audited for PQC readiness and stability.
- **Documentation & CI**: Updates `docs/adr/`, `docs/dev/privacy-and-security.md`, `docs/dev/releases.md`, `docs/backup-format/README.md`, `.github/workflows/android.yml`, and `.github/workflows/instrumented.yml`.
