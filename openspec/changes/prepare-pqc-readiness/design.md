## Context

Health Journal is an offline-first Android application (`minSdk` 26, `targetSdk` 35, `compileSdk` 37) structured into three hexagonal modules ([ADR 0002](../../../docs/adr/0002-hexagonal-architecture.md)):
- `:domain`: Pure Kotlin business logic, commands/queries ([ADR 0036](../../../docs/adr/0036-application-boundary-commands-and-queries.md)), and secondary ports—zero Android or third-party framework dependencies.
- `:data`: Room v9 persistence (`HealthJournalDatabase`), SQLCipher encryption (`net.zetetic:sqlcipher-android:4.22.0`), Android Keystore key wrapping (`DatabaseKeyProvider`), atomic plain-to-encrypted migration (`PlainToEncryptedMigration`), and `.hjbackup` portable encrypted backup (`BackupContainer`, `Argon2KeyDerivation` via `org.bouncycastle:bcprov-jdk18on:1.87`).
- `:app`: Jetpack Compose UI, ViewModels, `BiometricPrompt` app lock (`androidx.biometric:1.4.0`), and Hilt DI composition root (`DataPortsModule` per [ADR 0035](../../../docs/adr/0035-hilt-for-dependency-injection.md)), keeping `:domain` and `:data` DI-free (`ArchitectureGuardrailsTest`), `AppLockManager` process-scoped, and `HealthJournalDatabase` initialized lazily off the main thread with status exposed via `StateFlow`.

An audit of `docs/adr/` confirms that only ADR 0009 has been superseded (by ADR 0013); ADR 0003, ADR 0008, ADR 0023, ADR 0024, and ADR 0035 remain in force.

Currently:
1. `DatabaseKeyProvider` wraps a random 256-bit SQLCipher passphrase using an Android Keystore AES-256-GCM key (`health_journal_db_key`, StrongBox on API 28+ with TEE fallback) and stores `db_key.iv` and `db_key.enc` in `noBackupFilesDir`, without a versioned metadata header or key-rotation flow.
2. `BackupContainer` implements `.hjbackup` container v1 (56-byte authenticated header + Argon2id 1.3 + AES-256-GCM), already validating header bounds before KDF execution, but without a formal algorithm-registry abstraction or extension path for asymmetric/PQC key establishment.
3. All GitHub Releases (`android.yml`) ship `health-journal-<tag>-debug.apk` signed with the committed public RSA `app/debug.keystore` ([ADR 0008](../../../docs/adr/0008-fixed-debug-signing-key.md)), while F-Droid builds from source and signs with its own key.

## Goals / Non-Goals

**Goals:**
- Establish a proportionate, fail-closed **cryptographic agility** architecture in `:domain` and `:data` with explicit, versioned algorithm identifiers.
- Distinguish quantum-resistant symmetric/KDF/hash primitives (AES-256-GCM, SQLCipher AES-256, Argon2id, SHA-256/384, HMAC) from Shor-vulnerable asymmetric primitives.
- Add versioned key-wrapping metadata and an atomic, crash-safe key-rotation design to `DatabaseKeyProvider` (`:data`), preserving existing databases, WAL/SHM consistency, and `KeyLost` recovery.
- Preserve `.hjbackup` v1 100% intact while defining a forward-compatible container v2 extension path for **ML-KEM (FIPS 203)** or hybrid key establishment.
- Document a realistic application-signing, release-provenance, and dependency-governance strategy aligned with Android platform capabilities for **ML-DSA (FIPS 204)** and **SLH-DSA (FIPS 205)**.

**Non-Goals:**
- Introducing `INTERNET` permission, cloud key escrow, or online verification.
- Replacing AES-256-GCM, SQLCipher AES-256, or Argon2id with experimental or unstandardised algorithms.
- Introducing unnecessary asymmetric PQC into local-only database key wrapping.
- Adding new third-party cryptographic dependencies in this phase (respecting ADR 0003).
- Modifying Room schema version 9, ViewModels, or Compose UI screens for PQC.

## Decisions

### 1. Cryptographic Standards & Algorithm Classification
Health Journal classifies cryptographic primitives strictly by their mathematical security against classical and quantum adversaries:

| Layer / Role | Current Primitive | Quantum Posture | PQC-Ready Target |
|---|---|---|---|
| **Local DB Encryption** | SQLCipher AES-256 (CBC + HMAC-SHA512) | **Quantum-resistant** (Grover reduces 256-bit key to $\ge 128$-bit security) | Retain SQLCipher AES-256 |
| **Local Key Wrapping** | Android Keystore AES-256-GCM (`NoPadding`) | **Quantum-resistant** (symmetric Keystore key; no RSA/ECDH used) | Retain AES-256-GCM; add versioned metadata & rotation |
| **Backup Payload Cipher** | AES-256-GCM (128-bit tag, header as AAD) | **Quantum-resistant** ($\ge 128$-bit PQ security) | Retain AES-256-GCM |
| **Backup Password KDF** | Argon2id 1.3 (RFC 9106, 64 MiB, $t=3, p=1$) | **Quantum-resistant** (memory-hard; not Shor-vulnerable) | Retain Argon2id; allow parameter bumps via header |
| **Hashing & MAC** | SHA-256, SHA-384, HMAC-SHA512 | **Quantum-resistant** (SHA-384/512 preferred for long-term collision margins) | Retain SHA-256/384 & HMAC |
| **Future Key Establishment** | *Not yet present* | Classical ECDH/RSA would be **Shor/HNDL-vulnerable** | **ML-KEM (FIPS 203)** (e.g., ML-KEM-768) or hybrid X25519+ML-KEM-768 |
| **App / Artifact Signatures** | RSA (`app/debug.keystore` / APK v2/v3) | **Shor-vulnerable** (for future trust-root/authenticity) | **ML-DSA (FIPS 204)** / **SLH-DSA (FIPS 205)** when Android supports |

**Rejected alternatives:**
- *Replacing AES-256-GCM or Argon2id with custom or PQC-branded schemes*: Rejected. Symmetric 256-bit AEAD and Argon2id are not vulnerable to Shor's algorithm; replacing proven primitives introduces implementation risk without security gain.
- *Using draft Kyber/Dilithium names or pre-standard parameters*: Rejected. Only final NIST standards—**FIPS 203 (ML-KEM)**, **FIPS 204 (ML-DSA)**, and **FIPS 205 (SLH-DSA)**—are targeted.

### 2. Cryptographic Agility Architecture (`:domain` & `:data`)
- **Where it lives**:
  - `:domain` (`nl.healthjournal.domain.crypto` or `domain.backup` extensions): Pure Kotlin value types for explicit algorithm identifiers (`kdf_alg`, `aead_alg`, `kem_alg`, `CipherAlgorithmId`, `KdfAlgorithmId`, `KeyWrapAlgorithmId`, `KemAlgorithmId`, `SignatureAlgorithmId`), versioned cryptographic metadata, and narrow ports (`SymmetricAeadCipher`, `PasswordKdf` aligning with `BackupKeyDerivationPort`, and `KeyEncapsulationMechanism` / signature verification when a concrete use case ships).
  - `:data` (`nl.healthjournal.data.crypto` / `data.local` / `data.backup`): Explicit, fail-closed algorithm registries mapping versioned IDs to concrete JCA / Bouncy Castle / Keystore implementations.
  - `:app`: Hilt wiring in `DataPortsModule` (ADR 0035) with off-main-thread DB bootstrap and `StateFlow` status; ViewModels and UI remain completely unaware of algorithm choices.
- **Fail-closed contract**: Unknown format versions, unknown algorithm IDs, non-zero reserved fields, or out-of-bounds parameters throw typed domain/data exceptions immediately before key derivation or decryption. No silent fallback to weaker or legacy algorithms is permitted.
- **Rejected alternative**: *Building a generic JCA-style `Provider` framework in `:domain`*. Rejected per ADR 0002/0003 as over-engineering without a concrete use case.

### 3. Local Database Encryption, Key Wrapping, and Safe Rotation (`:data`)
- **No asymmetric PQC in local wrapping**: `DatabaseKeyProvider.kt` already uses symmetric `KeyProperties.KEY_ALGORITHM_AES` (256-bit) in Android Keystore, which is not Shor-vulnerable. Introducing ML-KEM for local-only wrapping would add complexity and failure modes without security benefit. (Note: ADR 0023 mentioned RSA-OAEP as a theoretical alternative, but the implementation uses AES-256-GCM.)
- **Hardware-backed key handling (`minSdk` 26+)**:
  - API 28+ (`Build.VERSION_CODES.P`): Attempt `setIsStrongBoxBacked(true)`; on `ProviderException` (covering `StrongBoxUnavailableException` and vendor-specific Keystore `ProviderException`s), fall back to TEE.
  - API 26–27: Use TEE-backed Android Keystore AES-256-GCM directly.
  - `setUserAuthenticationRequired(false)` remains mandatory so biometric/screen-lock changes never trigger `KeyLost` (ADR 0023).
- **Fail-closed database open (no silent `notEncrypted()` fallback)**:
  - `HealthJournalDatabase.create()` currently falls back to `notEncrypted()` (opening plain SQLite) if SQLCipher fails to load or `PlainToEncryptedMigration` fails. To prevent silent plaintext persistence or downgrade, remove the silent `notEncrypted()` fallback and fail closed into an explicit recovery/error state while keeping on-disk files intact.
- **Versioned metadata & rotation**:
  - Add `no_backup/db_key.meta` (small versioned descriptor recording wrapping version `1`, algorithm `AES_256_GCM_KEYSTORE`, and key alias generation).
  - **Backward compatibility**: If `db_key.iv` and `db_key.enc` exist without `db_key.meta`, `DatabaseKeyProvider` treats them as wrapping version `1` and reads them seamlessly.
  - **Atomic key-wrapping rotation**: To rotate the Keystore wrapping key (e.g., migrating to a new Keystore alias or future hardware-backed wrapper), unwrap the existing 256-bit SQLCipher passphrase, wrap it under the new Keystore alias into staged `.new` files (`db_key.iv.new`, `db_key.enc.new`, `db_key.meta.new`), atomically swap into place with `.prev` backup, and delete `.prev` only after verifying unwrap succeeds.
  - **Database passphrase (DEK) rotation**: If SQLCipher passphrase rotation (`PRAGMA rekey`) is ever invoked, it must follow the same `PlainToEncryptedMigration` discipline: export/rekey to a temporary DB, verify Room schema version and per-table row counts, atomically set aside the old DB + `-wal`/`-shm`/`-journal` sidecars (`.pre-rekey`), swap in the new DB, and clean up—never opening an incomplete DB on failure.
  - **Backup exclusion**: `data_extraction_rules.xml` and `backup_rules.xml` already exclude `<exclude domain="root" path="no_backup" />`, automatically protecting `db_key.meta` and any staged `.new`/`.prev` files.

### 4. Portable Backup Format Evolution (`.hjbackup`)
- **Preserve v1, atomic restore & non-truncating verified writes**: `BackupContainer` v1 (28-byte header + 16-byte salt + 12-byte nonce = 56-byte AAD; KDF id `1` = Argon2id 1.3; Cipher id `1` = AES-256-GCM; Compression `0`/`1`) remains the default for passphrase-based backups and is 100% backward-compatible. While the 8-character minimum passphrase is retained for v1 compatibility, UI copy should encourage stronger 12+ character / multi-word passphrases. Lost-key restoration in `FreshDatabaseBackupSnapshot` (`data/backup/FreshDatabaseBackupSnapshot.kt`) should decrypt and validate in memory, import and verify into a temporary database, and only then atomically swap and call `DatabaseRecovery.deleteUnreadableData(context)`. Backup creation writes via a temporary file/buffer and verifies read-back decryption before committing so a failed `write()` never truncates an existing backup file.
- **Forward-compatible v2 extension path**: If asymmetric/recipient-keyed backups (e.g., recovery key or clinician export) are added in the future:
  - Increment `container version` to `2`.
  - Introduce a `KEM id` field in the v2 header (e.g., `0` = none/passphrase-only, `1` = `ML-KEM-768` (FIPS 203), `2` = `X25519+ML-KEM-768` hybrid) alongside an encapsulated ciphertext length and payload.
  - Encapsulate a fresh 256-bit Content Encryption Key (CEK) via the KEM, bind the entire v2 header + encapsulated key as AES-256-GCM AAD, and encrypt the gzipped JSON document with AES-256-GCM.
  - Update `docs/backup-format/README.md`, `healthjournal-backup.schema.json`, `hjbackup.py`, and `docs/backup-format/test-vectors/` atomically in the same change.
- **No silent downgrade**: A v1 reader seeing `version >= 2` or an unknown KDF/cipher/KEM id MUST fail immediately with `BackupException.Unsupported`.

### 5. Application Signing and Release Integrity
- **Current state**:
  - **GitHub Releases**: Signed with `app/debug.keystore` (public RSA key, `androiddebugkey`) per ADR 0008 so sideloaded / Obtainium updates install in place. Accompanied by `.sha256` checksums.
  - **F-Droid**: Built from tagged source and signed with F-Droid's own key.
- **Platform limitation**: Android Package Manager (`apksig` / APK Signature Scheme v2/v3/v4) across `minSdk` 26–35 does **not** currently support native ML-DSA (FIPS 204) or SLH-DSA (FIPS 205) APK signing. Claiming ML-DSA can drop-in replace `debug.keystore` today would break Android installation.
- **Target strategy**:
  1. Keep `app/debug.keystore` exclusively for local debug builds per ADR 0008.
  2. Remediate release signing by configuring `isDebuggable = false` (mitigating ADB `run-as` data exposure), `isMinifyEnabled = true` (R8), and a private release `signingConfig` injected from protected CI secrets or a dedicated signing service, supporting Android APK Signature Scheme v3 controlled key rotation (`SigningCertificateLineage`).
  3. Isolate `contents: write` permissions in `.github/workflows/android.yml` into a dedicated release-publishing job separate from untrusted PR/build/test jobs, and publish SHA-384 checksums (`.sha384`) plus GitHub Artifact Attestations / SLSA provenance alongside F-Droid reproducible builds.
  4. Track Android platform / AOSP support for FIPS 204 ML-DSA APK signing before planning a PQC APK signature migration.

### 6. Third-Party Dependencies & Android Compatibility
- **`net.zetetic:sqlcipher-android:4.22.0`**: Native OpenSSL-based AES-256-CBC + HMAC-SHA512; 16 KB page-size aligned; no network code. Symmetric-only—not Shor-vulnerable. Monitor Zetetic releases for OpenSSL CVEs.
- **`org.bouncycastle:bcprov-jdk18on:1.87`**: Pure Java, MIT-style license, no network code. Currently used *only* for `Argon2BytesGenerator`. While Bouncy Castle 1.8x includes NIST PQC implementations (ML-KEM, ML-DSA, SLH-DSA), enabling them in `:data` is deferred until a concrete feature requires them and must pass R8 shrinking (`assembleRelease` in `:app` has `isMinifyEnabled = true`), JVM test vectors, and Android API 26+ runtime checks.
- **`androidx.biometric:1.4.0`**: UI/OS authentication gate only (`BiometricPrompt`); holds no cryptographic keys for DB encryption. Note: `gradle/libs.versions.toml` currently pins `1.4.0`; any pre-release `androidx.biometric` artifact (such as `1.4.0-alpha07`) must be flagged and replaced with a stable release before production distribution.
- **Gradle & transitive tooling**: Enforce Gradle wrapper validation in CI, adopt `gradle/verification-metadata.xml` for dependency checksums, and audit transitive dependencies for unexpected cryptographic libraries.
- **Emulator CI verification**: `.github/workflows/instrumented.yml` runs `:data:connectedDebugAndroidTest` on an Android emulator (API 34, x86_64 with KVM), exercising `DatabaseKeyProviderTest` and `SqlCipherDatabaseTest` against real Android Keystore and native SQLCipher.
- **Governance**: All cryptographic dependencies remain gated by ADR 0003 and monitored via Dependabot (`.github/dependabot.yml`) and CodeQL (`.github/workflows/codeql.yml`).

## Threat Model & Risk Assessment

| Threat | Category | Horizon | Current / Proposed Mitigation | Residual Risk |
|---|---|---|---|---|
| **Harvest Now, Decrypt Later (HNDL) on `.hjbackup`** | Confidentiality | Long-term (Quantum) | Argon2id + AES-256-GCM (symmetric; not Shor-vulnerable). Future asymmetric backups will require FIPS 203 ML-KEM / hybrid. | Weak user passphrase remains vulnerable to offline classical/quantum guessing. |
| **HNDL on local DB (`health_journal.db`)** | Confidentiality | Long-term (Quantum) | SQLCipher AES-256 + Keystore AES-256-GCM wrapping (symmetric). | Physical extraction of unlocked device or hardware TEE/StrongBox compromise. |
| **Theft of encrypted backup** | Confidentiality | Immediate | Argon2id (64 MiB, 3 passes) + AES-256-GCM + NFKC normalization. | Dictionary/brute-force attack if user chooses a weak passphrase. |
| **Device compromise (unlocked / rooted / `run-as`)** | Confidentiality / Integrity | Immediate | Opt-in App Lock (`BiometricPrompt`), `FLAG_SECURE`, non-exportable Keystore key; `isDebuggable = false` on release builds closes ADB `run-as` data access. | Malware/root on an unlocked device can read in-memory data (documented limit in ADR 0023); debug-signed builds remain `debuggable`. |
| **Keystore key loss / invalidation** | Availability / Migration & Recovery Risk | Immediate | `setUserAuthenticationRequired(false)`, `DatabaseKeyLostScreen` + atomic temp-DB `.hjbackup` restore (`FreshDatabaseBackupSnapshot`), atomic key-rotation rollback. | Permanent data loss if user has no `.hjbackup` or CSV export. |
| **Malicious or corrupted `.hjbackup`** | Availability / Integrity / Migration & Recovery Risk | Immediate | Strict pre-KDF header bounds (`MAX_MEMORY_KIB`, `MAX_WORK_KIB_PASSES`), AES-GCM AAD verification, gzip size cap (`256 MiB`), single-transaction merge, non-truncating temp-file write + read-back verification. | Truncated/corrupted file is unreadable; no data corruption in DB. |
| **Cryptographic downgrade attack** | Confidentiality / Integrity | Immediate & Long-term | Fail-closed algorithm registry; explicit versioned headers; AAD binds algorithm IDs; zero silent fallback. | None within supported versions; requires user to update app for newer formats. |
| **Dependency compromise (SQLCipher / BC)** | Confidentiality / Integrity | Immediate | ADR 0003 minimization, Dependabot, CodeQL, `PrivacyChecksTest` forbidding `INTERNET` in merged manifests. | Supply-chain compromise in upstream artifacts (mitigated by pinning & review). |
| **Release-signing compromise (`debug.keystore`)** | Authenticity | Immediate & Long-term | Public `debug.keystore` is explicitly documented for personal builds (ADR 0008); SHA-256 + F-Droid independent build + planned SLSA provenance. | Anyone can sign an update to the debug-signed APK; mitigated by migrating to private CI signing when trigger is met. |

## Risks / Trade-offs

- **[Risk] R8 strips PQC or reflection-loaded classes when PQC is later enabled in Bouncy Castle** → Mitigation: Require `assembleRelease` + emulator smoke test (per `docs/dev/releases.md`) and explicit `-keep` rules in `app/proguard-rules.pro` before enabling any Bouncy Castle PQC class.
- **[Risk] Key-rotation interruption leaves `db_key.enc` and `db_key.meta` out of sync** → Mitigation: Stage `.new` files, swap atomically, keep `.prev` until unwrap verification passes, and test interrupted rotation in Robolectric unit tests.
- **[Risk] Prematurely adding ML-KEM to `.hjbackup` without cross-platform decoder support** → Mitigation: Keep v1 as the sole active format until a concrete asymmetric use case exists, and require simultaneous updates to `docs/backup-format/hjbackup.py` and test vectors.

## Migration Plan

1. **Phase 1 (This Change — Agility & Hardening)**: Introduce `:domain`/`:data` algorithm-agility types, add `db_key.meta` backward-compatible versioning and atomic key-wrapping rotation to `DatabaseKeyProvider`, add fail-closed registry tests and release-provenance documentation. Zero breaking changes to DB or `.hjbackup` v1.
2. **Phase 2 (Triggered — Production Signing & Provenance)**: When ADR 0008's production-signing trigger is met, move release signing to CI secrets, add SLSA build provenance, and document the one-time `.hjbackup` export/reinstall transition.
3. **Phase 3 (Future — PQC Adoption)**: When a concrete asymmetric backup use case arises or Android natively supports FIPS 204 ML-DSA APK signing, implement `.hjbackup` v2 (ML-KEM-768 / hybrid) or PQC APK signing behind the Phase 1 abstractions.

## Open Questions

- Should ADR 0023 (Database Encryption and App Lock) and ADR 0024 (Portable Encrypted Backup) be supplemented by a new dedicated ADR for Cryptographic Agility and PQC Readiness rather than retroactively editing accepted ADRs? *(Recommended: Yes—record ADR 0041 referencing ADR 0003, 0008, 0023, 0024, and 0035.)*

## Section 10: Testing and Verification Acceptance Criteria

Every implementation step must satisfy these testable acceptance criteria before archiving:

1. **Existing functionality & backward compatibility**:
   - Existing SQLCipher-encrypted databases (Room v9) remain readable across upgrades without data loss.
   - Legacy `DatabaseKeyProvider` storage (`db_key.iv` + `db_key.enc` without `db_key.meta`) unwraps cleanly.
   - Existing `.hjbackup` v1 files decrypt and merge identically (`BackupFormatTest`, `docs/backup-format/hjbackup.py`, and `docs/backup-format/test-vectors/`).
   - Wrong-key and wrong-passphrase attempts fail cleanly without modifying active data.
2. **Fail-closed & downgrade protection**:
   - `HealthJournalDatabase.create()` never silently falls back to `notEncrypted()` when SQLCipher fails to load or migration fails.
   - `BackupContainer` and algorithm registries reject unknown `kdf_alg`, `aead_alg`, `kem_alg`, container versions, wrapping versions, non-zero reserved bytes, and out-of-bounds Argon2 parameters before key derivation or modifying active data, with zero silent downgrade.
3. **Database key lifecycle, migration & recovery**:
   - `PlainToEncryptedMigrationTest` and `MigrationChainTest` verify atomic migration, row-count/version checks, WAL/SHM/journal sidecar preservation, `isSetAside` guard, and `CleanupIncomplete` retry.
   - `DatabaseKeyProvider` rotation tests (Robolectric + `DatabaseKeyProviderTest` on emulator) verify broad `ProviderException` StrongBox-to-TEE fallback, successful key-wrapping rotation, and rollback on interrupted rotation.
   - `FreshDatabaseBackupSnapshot` verifies lost-key restore decrypts, imports, and verifies in a temp DB before deleting unreadable data, and backup `write()` verifies read-back without truncating or overwriting a previously valid backup file on failure.
4. **Architecture, privacy & release integrity**:
   - `ArchitectureGuardrailsTest`, `RepositoryGuardrailsTest`, `PrivacyChecksTest` (no `INTERNET` in merged manifests), and `BackupRulesTest` (excluding `db_key.meta` and staged `.new`/`.prev` files) pass.
   - Hilt (`DataPortsModule` / ADR 0035) keeps `:domain` and `:data` DI-free, initializes `HealthJournalDatabase` lazily off the main thread with `StateFlow` status, and keeps `AppLockManager` process-scoped.
   - Release CI (`assembleRelease`) outputs a non-debuggable (`isDebuggable = false`), R8-minified APK signed with a private CI secret alongside a `.sha384` checksum in an isolated `contents: write` job, and `:data:connectedDebugAndroidTest` (`DatabaseKeyProviderTest`, `SqlCipherDatabaseTest`) passes on the CI emulator job.
