# Releases

Maintainers cut releases. This page explains how, so you know what happens after your change is merged.

## Versioning

Semantic Versioning, tags `vX.Y.Z`. The version lives in `app/build.gradle.kts` (`versionName` and an increasing `versionCode`).

## Steps

1. Move the entries under `## [Unreleased]` in `CHANGELOG.md` to a new `## [X.Y.Z] - YYYY-MM-DD` section. Use the headings `Added`, `Changed`, `Fixed`, and an `Upgrade note` when users need to know something.
2. Bump `versionCode` and `versionName` in `app/build.gradle.kts`. The changelog heading from step 1 must exist before you build: the Profile "What's new" link takes its anchor from it (`CHANGELOG_ANCHOR`, worked out in `app/build.gradle.kts`).
3. Update the download links in the README.
4. Run `./gradlew test` and try the app on a device.
5. Commit (`chore: release X.Y.Z`) and push to `master`.
6. Tag and push the tag:

   ```bash
   git tag vX.Y.Z
   git push origin vX.Y.Z
   ```

7. The workflow in `.github/workflows/android.yml` builds the debug APK, runs the tests, takes the release notes from the matching CHANGELOG section and publishes a GitHub Release with `health-journal-vX.Y.Z-debug.apk`. The same workflow also runs on every push and pull request; see [Continuous integration](ci.md).

## Signing

Every build is signed with the committed debug key `app/debug.keystore`, so updates install over the previous version ([ADR 0008](../adr/0008-fixed-debug-signing-key.md)). Do not replace it.

## Release build and R8

The release build type is minified with R8 (`isMinifyEnabled` and `isShrinkResources` in `app/build.gradle.kts`, keep rules in `app/proguard-rules.pro`). The GitHub Releases page ships the debug APK, so only builds of the `release` type (for example the one F-Droid makes) are minified. CI builds `assembleRelease` on every run, which catches a build that breaks, but not an app that builds and then crashes.

R8 can remove or rename code that is only reached through reflection or from native code. After a change to a dependency that uses either (SQLCipher, Bouncy Castle, Room, Hilt), or before a release, try a minified build on an emulator:

1. Build it: `./gradlew :app:assembleRelease`. The output is an unsigned `app-release-unsigned.apk` in the `outputs/apk/release` folder of the build directory.
2. Sign a throwaway copy with the committed debug key, outside the repository, so that it installs over a debug build and keeps its data: `apksigner sign --ks app/debug.keystore --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android --out /tmp/test.apk app-release-unsigned.apk`.
3. Install it with `adb install -r`, open the History tab (the encrypted database must open and show your data) and make an encrypted backup (Profile, "Back-up maken"; the app checks the file after writing it).
4. Look at `adb logcat -d` for `ClassNotFoundException`, `NoSuchMethodError` and `UnsatisfiedLinkError`.

If R8 removes something that is needed, add a `-keep` rule for it to `app/proguard-rules.pro` with a comment saying why.

## After the release

Archive the finished OpenSpec change so the specs describe the shipped behaviour:

```bash
npx --no-install openspec archive <change-name> -y
```

Then check the new capability's Purpose line, which the archive leaves as TBD.
