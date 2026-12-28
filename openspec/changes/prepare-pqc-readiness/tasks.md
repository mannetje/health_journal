## 1. Domain Cryptographic Agility (`:domain`)

- [ ] 1.1 Define explicit, versioned algorithm identifier types (`kdf_alg`, `aead_alg`, `kem_alg`, `CipherAlgorithmId`, `KdfAlgorithmId`, `KeyWrapAlgorithmId`, `KemAlgorithmId`, `SignatureAlgorithmId`) and metadata descriptors in `:domain` without any Android or third-party framework imports.
- [ ] 1.2 Define narrow `:domain` agility ports (`SymmetricAeadCipher`, `PasswordKdf` aligning with `BackupKeyDerivationPort`, and future `KeyEncapsulationMechanism` / signature verification contracts) and typed fail-closed error variants for unsupported/unknown algorithm identifiers and format versions.
- [ ] 1.3 Update `ArchitectureGuardrailsTest.kt` if a new `:domain/<context>` folder (`crypto`) is introduced, ensuring context-map and pure-Kotlin rules pass.

## 2. Data Layer Key Wrapping, Rotation & Backup Agility (`:data`)

- [ ] 2.1 Implement explicit, fail-closed algorithm resolution in `:data` for `BackupContainer` (validating container version, KDF id, cipher id, compression id, and bounds before key derivation, with zero silent fallback).
- [ ] 2.2 Add versioned wrapping metadata (`no_backup/db_key.meta`) to `DatabaseKeyProvider`, maintaining full backward compatibility with existing `db_key.iv` + `db_key.enc` files (treated as wrapping version 1: Android Keystore AES-256-GCM).
- [ ] 2.3 Implement atomic Keystore key-wrapping rotation in `DatabaseKeyProvider` (staged `.new` files, `.prev` rollback guard, post-swap unwrap verification, and cleanup) without altering Room schema v9 or requiring user authentication on the Keystore key.
- [ ] 2.4 Remove the silent `notEncrypted()` plaintext fallback in `HealthJournalDatabase.create()` so SQLCipher load or migration failures fail closed without opening plaintext SQLite, expose `EncryptionState` via `StateFlow`, and retain broad `ProviderException` fallback from StrongBox to TEE in `DatabaseKeyProvider`.
- [ ] 2.5 Harden `FreshDatabaseBackupSnapshot` (import and verify into a temporary DB before deleting unreadable data) and backup `write()` (temp-file write + read-back verification so failed writes never truncate an existing backup), while preserving `PlainToEncryptedMigration` WAL/SHM/journal sidecar consistency, `isSetAside` protection, and `KeyLost` recovery.

## 3. App Layer, Backup Exclusion & Release Integrity (`:app`)

- [ ] 3.1 Keep Hilt DI (`DataPortsModule` / ADR 0035) in `:app` while initializing `HealthJournalDatabase` lazily off the main thread, keeping `AppLockManager` process-scoped, and keeping ViewModels/UI unaware of algorithm details.
- [ ] 3.2 Update `BackupRulesTest.kt` and `PrivacyChecksTest.kt` to verify `no_backup/db_key.meta` and any staged `.new`/`.prev` rotation files remain excluded from Android cloud backup and device transfer, and `INTERNET` remains absent from merged manifests.
- [ ] 3.3 Remediate release signing and CI in `app/build.gradle.kts` and `.github/workflows/android.yml`: configure `isDebuggable = false`, R8 (`isMinifyEnabled = true`), private release keystore from CI secrets with APK Signature Scheme v3 rotation support, isolate `contents: write` into a dedicated release-publishing job, and publish `.sha384` checksums alongside APK assets while tracking Android ML-DSA APK signing support.
- [ ] 3.4 Add Gradle wrapper validation in CI, generate/verify `gradle/verification-metadata.xml`, audit `gradle/libs.versions.toml` and transitive dependencies (confirming `androidx.biometric` is on stable `1.4.0` and flagging any `1.4.0-alpha07` pre-release resolution), and verify `assembleRelease` (R8) and `test` pass with no new dependencies added (ADR 0003).

## 4. Verification & Testing (Section 10 Acceptance Criteria)

- [ ] 4.1 Add unit tests for fail-closed algorithm resolution (unknown `kdf_alg`, `aead_alg`, `kem_alg`, container version, wrapping id, non-zero reserved bytes, boundary parameter limits, and no silent downgrade) and fail-closed `HealthJournalDatabase.create()` (no `notEncrypted()` fallback).
- [ ] 4.2 Add Robolectric tests for `DatabaseKeyProvider`: legacy v1 (`db_key.iv` + `db_key.enc` without `.meta`) unwrap, new `db_key.meta` creation, broad `ProviderException` StrongBox-to-TEE fallback, successful key-wrapping rotation, and interrupted rotation rollback.
- [ ] 4.3 Verify existing encrypted SQLCipher databases, `MigrationChainTest`, `PlainToEncryptedMigrationTest`, `FreshDatabaseBackupSnapshot` (temp-DB atomic restore), non-truncating backup `write()` with read-back verification, wrong-key/wrong-passphrase clean failure, and `.hjbackup` `BackupFormatTest` (`docs/backup-format/test-vectors/` and `hjbackup.py`) all pass.
- [ ] 4.4 Run `DatabaseKeyProviderTest` and `SqlCipherDatabaseTest` on the CI emulator job (`.github/workflows/instrumented.yml`, `:data:connectedDebugAndroidTest`) and verify `ArchitectureGuardrailsTest`, `RepositoryGuardrailsTest`, `PrivacyChecksTest`, and `BackupRulesTest` all pass.

## 5. Documentation & OpenSpec Sync

- [ ] 5.1 Finalize `docs/adr/0041-cryptographic-agility-and-pqc-readiness.md` (status Accepted upon implementation) and update the ADR index if applicable.
- [ ] 5.2 Update `docs/dev/privacy-and-security.md`, `docs/dev/releases.md`, and `docs/backup-format/README.md` with the PQC threat model, key-rotation lifecycle, v2 KEM extension contract, and release-provenance notes.
- [ ] 5.3 Update `CHANGELOG.md` (`## [Unreleased]`), run `npx --no-install openspec validate --all --strict`, and run `bash scripts/check-docs.sh` and `./gradlew test`.
