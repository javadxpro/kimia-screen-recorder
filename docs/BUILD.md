# Build instructions

## Requirements

| Tool | Version |
|---|---|
| JDK | 17 (Temurin/Adoptium recommended) |
| Gradle | 8.9 — via the committed wrapper (`./gradlew`, no manual install) |
| Android SDK | platform `android-34`, build-tools `34.0.0` |
| Android CMake | `3.22.1` (installed through SDK Manager; AGP also provisions it) |
| Android NDK | `26.3.11579264` |
| Python 3 | only for the host-side tests in `scripts/run_host_tests.sh` |

## Local build

```bash
export ANDROID_HOME=$HOME/Android/Sdk   # or set sdk.dir in local.properties
sdkmanager "platforms;android-34" "build-tools;34.0.0" "cmake;3.22.1" "ndk;26.3.11579264" "platform-tools"

./gradlew :performance:test :root-extension:test :recorder-core:testDebugUnitTest :app:testDebugUnitTest
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release: unsigned by default locally; signed when the `RELEASE_*`
signing environment variables are set (CI sets them from GitHub
Secrets — see "Release signing in CI" below):

```bash
./gradlew :app:assembleRelease
# app/build/outputs/apk/release/app-release-unsigned.apk (no signing env)
# app/build/outputs/apk/release/app-release.apk        (signing env set)
```

Host-only verification (no SDK/JDK needed — g++ and Python 3 only):

```bash
./scripts/run_host_tests.sh
```

This compiles the production C++ engine core with fixture `/proc`/`/sys`
data and runs static checks (XML, EN/FA string parity, JNI export parity,
manifest/FGS declarations, no-privileged-command scan). See
`docs/TEST_REPORT.md` for exactly what was executed where.

## CI build (no local SDK needed)

`.github/workflows/build.yml` runs on every push/PR (and manually via
*workflow_dispatch*): JDK 17 → Android SDK packages → host tests → unit
tests → `:app:assembleRelease` signed with the owner's keystore from
GitHub Secrets → verifies the signature with `apksigner` → uploads the
`kimia-screen-recorder-signed-release-apk` artifact
(`app-release.apk`, ready to install). CI deliberately does **not**
build a debug APK anymore.

## Release signing in CI (GitHub Secrets)

The release APK is signed by GitHub Actions with the owner's own
keystore. The keystore and its passwords exist **only** as repository
secrets — never commit the `.keystore` file or any password.

One-time setup:

1. Create the keystore once (keep a backup somewhere safe — updates
   must be signed with the same key forever):

   ```bash
   keytool -genkeypair -v -keystore kimia.keystore -alias kimia \
     -keyalg RSA -keysize 2048 -validity 10000
   ```

2. Encode it as base64 (one line):
   - Linux: `base64 -w 0 kimia.keystore`
   - macOS: `base64 -i kimia.keystore`
   - Windows (PowerShell): `[Convert]::ToBase64String([IO.File]::ReadAllBytes("kimia.keystore"))`

3. In the GitHub repository, go to **Settings → Secrets and variables →
   Actions → New repository secret** and add:

   | Secret | Value |
   |---|---|
   | `RELEASE_KEYSTORE_BASE64` | the one-line base64 of `kimia.keystore` |
   | `RELEASE_KEYSTORE_PASSWORD` | the keystore password you chose in step 1 |
   | `RELEASE_KEY_ALIAS` | `kimia` (the alias from step 1) |
   | `RELEASE_KEY_PASSWORD` | the key password (may equal the keystore password) |

4. Push (or re-run the workflow). CI decodes the keystore into a
   temporary file, builds `:app:assembleRelease` with it, deletes the
   decoded file, verifies the signature (`apksigner verify
   --print-certs` prints the certificate SHA-256 so you can confirm it
   is really your key), and uploads
   `kimia-screen-recorder-signed-release-apk`. If any secret is
   missing, the build fails with a clear error naming the secret —
   by design, so an unsigned APK is never produced silently.

## Notes on versions

- AGP 8.5.2 + Kotlin 2.0.20 + Compose BOM 2024.09.00 are a matched set for
  `compileSdk/targetSdk 34`; `minSdk 29` (Android 10) is required by
  `AudioPlaybackCapture` and scoped-storage output.
- The Gradle wrapper is committed (`gradle/wrapper/*`, `gradlew*`) and
  bootstraps Gradle 8.9 from `services.gradle.org` on first run.
- The native module builds `libkimia_native.so` for `arm64-v8a`,
  `armeabi-v7a`, and `x86_64`. If the `.so` is ever missing on a device,
  the app shuts down to its Kotlin fallbacks (`NativePerfBridge.isAvailable`)
  instead of failing — recording never depends on the native library.
