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

Release (unsigned until a keystore is configured):

```bash
./gradlew :app:assembleRelease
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
tests → `:app:assembleDebug` → uploads `kimia-screen-recorder-debug-apk`
artifact. This is the fastest way to obtain an installable APK.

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
