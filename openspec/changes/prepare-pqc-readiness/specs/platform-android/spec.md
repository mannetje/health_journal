# platform-android Specification (Delta)

## MODIFIED Requirements

### Requirement: Distribution and signing
Releases SHALL transition to non-debuggable (`isDebuggable = false`, closing `run-as` ADB exposure), R8-minified (`isMinifyEnabled = true`) production builds signed with a private release keystore stored in protected CI secrets or a dedicated signing service (supporting Android APK Signature Scheme v3 controlled key rotation), while retaining `app/debug.keystore` exclusively for local debug builds (ADR 0008). The GitHub Actions release job holding `contents: write` permissions SHALL be isolated from untrusted build/PR/test jobs, and release assets SHALL publish SHA-384 checksums (`.sha384`). Installing on a phone with an APK signed by a different key (such as migrating from `debug.keystore` or an F-Droid build) requires an uninstall first, which erases the on-device database unless the user exports a `.hjbackup` first. The project SHALL track Android Package Manager support for NIST-standardised post-quantum signatures (ML-DSA / SLH-DSA) before migrating away from RSA/ECDSA APK signing.

#### Scenario: Update over an existing install
- **WHEN** a device has version N installed and the user installs version N+1 built by this project with the same signing key
- **THEN** the install SHALL succeed as an update and all entries SHALL remain

#### Scenario: Production signing key is never committed
- **WHEN** the production signing configuration is used
- **THEN** the private keystore and credentials SHALL NOT be committed to git, `isDebuggable` SHALL be `false`, R8 minification SHALL be enabled, and signing credentials SHALL be injected only in the isolated release job

#### Scenario: Isolated release job and SHA-384 checksums
- **WHEN** a tagged release workflow runs
- **THEN** `contents: write` permission SHALL be scoped exclusively to the dedicated release-publishing job, and each published APK SHALL be accompanied by a `.sha384` checksum asset

#### Scenario: PQC APK signing awaits platform support
- **WHEN** Android Package Manager does not natively support ML-DSA or SLH-DSA APK signature verification on supported API levels (`minSdk` 26+)
- **THEN** APK signing SHALL remain on supported Android APK Signature Scheme v2/v3/v4 keys (with v3 rotation support) while release provenance and SHA-384 checksums provide interim integrity verification

### Requirement: Dependencies are provided by Hilt
The `:app` module SHALL obtain its dependencies from Hilt (ADR 0035), with ViewModels created through `@HiltViewModel`, `AppLockManager` remaining process-scoped, and `HealthJournalDatabase` initialized lazily off the main thread with status exposed via `StateFlow`. The `:domain` and `:data` modules SHALL NOT depend on Hilt, Dagger or `javax.inject`.

#### Scenario: A dependency is missing
- **WHEN** a ViewModel requires a type that no module provides
- **THEN** the build SHALL fail, and the app SHALL NOT fail at run time

#### Scenario: The domain stays plain
- **WHEN** a class in `:domain` or `:data` is added or changed
- **THEN** it SHALL NOT import Hilt, Dagger or `javax.inject` types

#### Scenario: Off-main database bootstrap and process-scoped lock
- **WHEN** `HealthJournalApp` initializes
- **THEN** `HealthJournalDatabase` initialization SHALL run lazily off the main thread and `AppLockManager` SHALL remain process-scoped across Activity recreations

## ADDED Requirements

### Requirement: Cryptographic dependency governance
All third-party cryptographic dependencies (`net.zetetic:sqlcipher-android`, `org.bouncycastle:bcprov-jdk18on`, `androidx.biometric`) and transitive cryptographic libraries SHALL remain recorded as ADR 0003 exceptions, SHALL be monitored for CVEs and upstream PQC roadmaps, SHALL enforce Gradle wrapper validation and dependency verification metadata (`gradle/verification-metadata.xml`), SHALL flag pre-release artifacts (such as `androidx.biometric` `1.4.0-alpha07` if resolved) before production release, and SHALL NOT expose or enable experimental or unverified PQC algorithms without R8 verification, 16 KB page-size verification (for native libraries), and emulator CI verification (`DatabaseKeyProviderTest` and `SqlCipherDatabaseTest`).

#### Scenario: Enabling a new cryptographic primitive requires verification
- **WHEN** a PQC primitive from Bouncy Castle or another approved library is proposed for production use
- **THEN** R8 minification (`assembleRelease`), JVM test vectors, and Android emulator tests (`:data:connectedDebugAndroidTest` including `DatabaseKeyProviderTest` and `SqlCipherDatabaseTest`) SHALL be verified before merging
