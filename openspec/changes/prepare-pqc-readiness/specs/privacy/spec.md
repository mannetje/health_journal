# privacy Specification (Delta)

## ADDED Requirements

### Requirement: Versioned database key wrapping and safe rotation
The system SHALL persist versioned metadata alongside the wrapped database passphrase in no-backup storage (`no_backup/`), SHALL keep local Keystore AES-256-GCM wrapping free of unnecessary asymmetric cryptography, and SHALL perform any key-wrapping or database-passphrase rotation atomically so that an interrupted rotation never leaves the database unreadable or in an inconsistent state.

#### Scenario: Legacy wrapped key without metadata remains readable
- **WHEN** the app opens an existing installation that has `db_key.iv` and `db_key.enc` without a versioned metadata file
- **THEN** the system SHALL treat it as wrapping format version 1 (Android Keystore AES-256-GCM), unwrap the database normally, and preserve all existing data

#### Scenario: Rotation failure preserves previous key and database
- **WHEN** a key-wrapping rotation or database re-keying fails before completion
- **THEN** the system SHALL roll back to the previous wrapped key and database files (including `-wal` and `-shm` sidecars) and SHALL NOT open an incomplete or inconsistent database

#### Scenario: Key rotation artifacts are excluded from platform backup
- **WHEN** Android cloud backup or device transfer runs during or after key rotation
- **THEN** all temporary, staged, or versioned key files in `no_backup/` and database sidecars SHALL remain excluded by `data_extraction_rules.xml` and `backup_rules.xml`

### Requirement: Fail-closed database encryption without silent plaintext fallback
The system SHALL initialize the encrypted database lazily off the main thread, SHALL expose encryption status via a `StateFlow`, SHALL fail closed if SQLCipher cannot be loaded or if plain-to-encrypted migration fails, SHALL NOT silently fall back to opening or writing an unencrypted plaintext database (`notEncrypted()`), and SHALL retain broad `ProviderException` fallback from StrongBox to TEE when generating Keystore wrapping keys on API 28+.

#### Scenario: SQLCipher unavailable or migration fails
- **WHEN** the native SQLCipher library fails to load or `PlainToEncryptedMigration` fails
- **THEN** the system SHALL NOT open a plaintext SQLite database, SHALL preserve existing on-disk files untouched, and SHALL expose an explicit error/recovery state

#### Scenario: StrongBox unavailable or throwing ProviderException
- **WHEN** `DatabaseKeyProvider` attempts to generate a StrongBox-backed key on API 28+ and Keystore throws `ProviderException`
- **THEN** the system SHALL fall back to generating a non-exportable TEE-backed AES-256-GCM key in Android Keystore

### Requirement: Release integrity and provenance transparency
The system SHALL clearly distinguish personal debug-signed builds from production-signed builds and SHALL provide verifiable release integrity metadata (SHA-384 checksums and reproducible build or provenance attestations) alongside distributed APKs.

#### Scenario: User verifies a downloaded APK
- **WHEN** a user downloads a GitHub Release APK
- **THEN** the release assets SHALL include SHA-384 integrity metadata (`.sha384`) allowing the user to verify the downloaded file before installation
