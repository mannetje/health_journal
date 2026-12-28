# data-backup Specification (Delta)

## ADDED Requirements

### Requirement: Backward-compatible container versioning and fail-closed agility
The `.hjbackup` reader SHALL continue to support container version 1 (Argon2id + AES-256-GCM, 56-byte authenticated header) for all existing and new passphrase-based backups, SHALL validate all version, algorithm, and resource-bound fields before key derivation, and SHALL fail closed without silent downgrade when encountering any unsupported container version or algorithm identifier.

#### Scenario: Existing v1 backup remains readable after agility updates
- **WHEN** a `.hjbackup` container version 1 file created by an earlier app version is restored
- **THEN** the reader SHALL decrypt, verify, and restore all records identically to before

#### Scenario: Unsupported container version or algorithm fails closed
- **WHEN** a reader opens a `.hjbackup` file with an unknown container version, KDF id, cipher id, or key-establishment id
- **THEN** the reader SHALL reject the file immediately before deriving a key and SHALL NOT attempt a fallback to another algorithm

### Requirement: Forward-compatible PQC key-establishment extension path
If asymmetric or recipient-keyed backup encryption is introduced in a future container version (version 2 or higher), the container SHALL authenticate the key-establishment algorithm identifier and encapsulated key metadata via AEAD associated data and SHALL support NIST-standardised ML-KEM (FIPS 203) or hybrid classical+ML-KEM key establishment.

#### Scenario: Future container version encapsulates symmetric DEK
- **WHEN** a future container version uses ML-KEM or hybrid key establishment
- **THEN** the symmetric payload cipher SHALL remain AES-256-GCM (or an explicitly registered AEAD) with the full container header bound as associated data, and v1 passphrase-based backups SHALL remain unaffected

### Requirement: Atomic lost-key restore and non-truncating verified backup writes
The system SHALL execute lost-key backup restoration atomically via `FreshDatabaseBackupSnapshot`—decrypting and validating the backup in memory, importing and verifying into a temporary database, and only then atomically swapping and deleting the unreadable database and key material—and SHALL write new `.hjbackup` files via a temporary file/buffer with read-back verification so a failed `write()` never truncates or overwrites a previously valid backup file.

#### Scenario: Wrong passphrase on lost-key restore preserves unreadable state
- **WHEN** the user enters a wrong passphrase or selects a corrupt file on the lost-key recovery screen
- **THEN** decryption fails before `FreshDatabaseBackupSnapshot.merge` runs, and no existing database or key files are deleted

#### Scenario: Interrupted lost-key restore preserves previous state
- **WHEN** importing into the temporary database fails during lost-key restore
- **THEN** the temporary database is discarded and no existing files are lost prematurely

#### Scenario: Failed backup write does not truncate existing backup
- **WHEN** a `.hjbackup` `write()` fails or fails read-back verification
- **THEN** any previously valid backup file at the destination SHALL NOT be truncated or overwritten and the system SHALL report failure
