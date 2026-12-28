# 41. Cryptographic Agility and Post-Quantum Readiness

- **Date:** 2026-12-28
- **Status:** Proposed
- **Deciders:** Architecture Team, AI Coding Assistant

## Context

Health Journal protects personal health and medication records with SQLCipher (AES-256), Android Keystore AES-256-GCM key wrapping ([ADR 0023](0023-database-encryption-and-app-lock.md)), and `.hjbackup` portable encrypted backups using Argon2id + AES-256-GCM ([ADR 0024](0024-portable-encrypted-backup.md)), while shipping personal sideloaded APKs signed with a public RSA debug key ([ADR 0008](0008-fixed-debug-signing-key.md)) under a strict dependency minimization policy ([ADR 0003](0003-dependency-minimization.md)).

Long-term confidentiality of health data requires preparing for the post-quantum transition without misclassifying symmetric primitives or introducing premature, experimental cryptography.

## Decision

1. **Retain quantum-resistant symmetric and KDF primitives:** AES-256-GCM, SQLCipher AES-256, Argon2id 1.3, SHA-256/384, and HMAC are not broken by Shor's algorithm and retain $\ge 128$-bit post-quantum security margins. They remain the payload and key-derivation layer.
2. **Target NIST-standardised PQC only for asymmetric roles:** Future key establishment SHALL target **ML-KEM (FIPS 203)** (or hybrid classical + ML-KEM), and future digital signatures SHALL target **ML-DSA (FIPS 204)** or **SLH-DSA (FIPS 205)**—never draft Kyber/Dilithium or custom algorithms.
3. **Fail-closed cryptographic agility in `:domain` and `:data`:** Algorithm selection is explicit, versioned, and validated via registries before key derivation or decryption. Unknown versions or algorithm IDs fail closed with zero silent downgrade.
4. **Fail-closed local database key wrapping & rotation:** `DatabaseKeyProvider` retains symmetric Android Keystore AES-256-GCM wrapping (no unnecessary asymmetric PQC) with broad `ProviderException` fallback from StrongBox to TEE, adds backward-compatible versioned metadata (`no_backup/db_key.meta`), and performs key-wrapping/passphrase rotation atomically with rollback and WAL/SHM preservation. `HealthJournalDatabase` initializes lazily off the main thread, exposes status via `StateFlow`, and fails closed without silently falling back to `notEncrypted()` plaintext SQLite.
5. **Portable backup evolution:** `.hjbackup` container v1 remains 100% compatible, with temp-DB atomic lost-key restore (`FreshDatabaseBackupSnapshot`) and non-truncating write-time read-back verification. Future asymmetric/recipient-keyed backups will use container v2 with ML-KEM / hybrid key establishment bound into AEAD associated data.
6. **Signing & provenance:** `app/debug.keystore` is restricted to local debug builds; production releases use `isDebuggable = false` (mitigating ADB `run-as` exposure), R8 minification, a private keystore in CI secrets with APK Signature Scheme v3 rotation support, an isolated `contents: write` release job, and SHA-384 checksums + SLSA provenance, while tracking native Android Package Manager support for FIPS 204 ML-DSA before migrating APK signatures.
7. **Existing DI & dependency governance:** Keep Hilt in `:app` ([ADR 0035](0035-hilt-for-dependency-injection.md)) with `:domain` and `:data` DI-free (`ArchitectureGuardrailsTest`) and `AppLockManager` process-scoped. No new third-party cryptographic libraries are added ([ADR 0003](0003-dependency-minimization.md)); existing exceptions (`sqlcipher-android`, `bouncycastle-bcprov`, `androidx.biometric`—flagging any pre-release `1.4.0-alpha07` artifact) and transitive dependencies require Gradle wrapper validation, `verification-metadata.xml`, R8, 16 KB page-size, test-vector, and CI emulator (`DatabaseKeyProviderTest`, `SqlCipherDatabaseTest`) verification.

```mermaid
flowchart LR
    SYM["Symmetric & KDF Layer<br/>(AES-256-GCM, SQLCipher, Argon2id)"] -->|"Retained (Grover-safe)"| AGILE["Fail-Closed Algorithm Registry<br/>(:domain ports + :data adapters)"]
    PQC["Asymmetric PQC Target<br/>(FIPS 203 ML-KEM, FIPS 204 ML-DSA)"] -->|"Adopted when needed & supported"| AGILE
    AGILE --> DB["Local DB Keystore Wrapping<br/>(versioned db_key.meta + atomic rotation)"]
    AGILE --> BK[".hjbackup Container<br/>(v1 preserved, v2 KEM-ready)"]
```

## Consequences

### Positive
- Future PQC adoption requires no changes to Room schemas, repositories, domain use cases, ViewModels, or UI.
- Existing encrypted databases and `.hjbackup` v1 files remain 100% readable.
- Prevents premature or insecure cryptographic substitutions and downgrade attacks.

### Negative / Trade-offs
- Adds versioned key-wrapping metadata (`db_key.meta`) and agility boilerplate in `:domain`/`:data`.
- APK signing remains classical RSA/ECDSA until Android Package Manager natively supports FIPS 204 ML-DSA.
