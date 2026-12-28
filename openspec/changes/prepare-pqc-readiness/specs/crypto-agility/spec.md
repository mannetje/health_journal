# crypto-agility Specification

## Purpose
Provides explicit, versioned, and fail-closed cryptographic algorithm agility across `:domain` and `:data`, enabling Health Journal to adopt NIST-standardised post-quantum cryptography (ML-KEM, ML-DSA, SLH-DSA) when platform and ecosystem support matures without rewriting domain logic, repositories, ViewModels, or UI code.

## ADDED Requirements

### Requirement: Explicit and versioned algorithm identifiers
The system SHALL represent every cryptographic primitive (symmetric cipher, key derivation function, key wrapping / key encapsulation mechanism, digital signature algorithm, and hash/MAC algorithm) using explicit, versioned algorithm identifiers and metadata descriptors rather than implicit or hardcoded choices.

#### Scenario: Algorithm metadata is persisted with wrapped keys
- **WHEN** a database passphrase is wrapped or a backup container is sealed
- **THEN** the persisted metadata SHALL record the exact format version and algorithm identifiers used to protect that artifact

#### Scenario: Symmetric primitives are not misclassified as Shor-vulnerable
- **WHEN** cryptographic algorithms are classified in specifications and registries
- **THEN** AES-256-GCM, SQLCipher AES-256, Argon2id, SHA-256, SHA-384, and HMAC SHALL be classified as quantum-resistant symmetric/hash primitives (with Grover-adjusted security margins), and asymmetric PQC (FIPS 203 ML-KEM, FIPS 204 ML-DSA, FIPS 205 SLH-DSA) SHALL be reserved for key establishment and digital signatures

### Requirement: Fail-closed algorithm resolution
The system SHALL resolve cryptographic algorithms through an explicit registry or factory that validates format versions, algorithm identifiers, and parameter bounds before performing any cryptographic operation, and SHALL fail closed on any unknown, unsupported, or deprecated identifier.

#### Scenario: Unknown algorithm identifier is rejected
- **WHEN** a reader encounters an unknown container version, key-wrapping version, KDF identifier, cipher identifier, KEM identifier, or signature identifier
- **THEN** the system SHALL abort the operation immediately with a typed error and SHALL NOT fall back to a default, legacy, or weaker algorithm

#### Scenario: Silent downgrade is prevented
- **WHEN** a newer cryptographic format version or algorithm is unsupported on the current app version
- **THEN** the system SHALL refuse to process the artifact and report that a newer app version or supported environment is required

### Requirement: Domain-isolated cryptographic abstractions
The `:domain` module SHALL define pure-Kotlin ports and metadata models for cryptographic agility—specifically `SymmetricAeadCipher`, `PasswordKdf` (extending/aligning with `BackupKeyDerivationPort`), and `KeyEncapsulationMechanism` (plus signature verification when needed)—using explicit `kdf_alg`, `aead_alg`, and `kem_alg` identifiers without importing Android framework, Keystore, SQLCipher, or Bouncy Castle types, and `:data` SHALL provide the concrete adapters.

#### Scenario: Future PQC algorithm adoption without domain or UI changes
- **WHEN** a NIST-standardised PQC algorithm (such as ML-KEM-768 or ML-DSA-65) is added to a `:data` adapter
- **THEN** repositories, domain use cases, ViewModels, and Compose UI SHALL require no structural changes

### Requirement: Atomic key lifecycle and rotation
The system SHALL support versioned key wrapping and controlled key rotation for local key material without losing user data, exposing plaintext, or leaving partial state on interruption.

#### Scenario: Interrupted key rotation recovers safely
- **WHEN** key rotation or re-wrapping is interrupted by a process crash or I/O failure
- **THEN** the previous valid wrapped key and encrypted database SHALL remain intact and readable on the next start
