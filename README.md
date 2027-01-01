# KIMIA Screen Recorder

**Performance-First Android screen recorder** — a custom hybrid engine
(Kotlin + C++17) that records games with `MediaProjection` → hardware
`MediaCodec` → `MediaMuxer`, while actively protecting the game's frame
budget. Built for the **POCO X3 Pro** (Snapdragon 860, Android 13, 8 GB),
usable on any Android 10+ (API 29+) device. Root is never required.

> Principle: **the game always wins.** Bitrate is sacrificed first, then
> recording FPS, then resolution — recording stability and your game's
> performance are never the trade.

## Why KIMIA

- **Zero-copy video path**: VirtualDisplay surface feeds the hardware
  encoder directly — no frame copies through app memory, no OpenGL stage,
  no per-frame CPU processing.
- **Hardware encoder discovery**: capabilities are probed on-device,
  hardware+Surface encoders are preferred (Qualcomm `c2.qti.*` on the
  POCO), and every requested profile is validated/clamped with the
  adjustments reported to you.
- **Performance First engine**: 1 Hz measurements (CPU, RSS, thermal
  status, encoder-latency EMA, recording FPS, PTS gaps) feed a weighted
  pressure score (computed natively in C++17, Kotlin mirror as fallback)
  driving a hysteresis-controlled adaptive controller.
- **Measured, never faked**: recording FPS is measured from encoder
  timestamps; game FPS is *not* measured by this app and is labeled
  unavailable instead of being faked.
- **Privacy by construction**: no `INTERNET` permission, no analytics,
  no backups. Recordings stay in `Movies/KIMIA` on your device.

## Recording profiles

| Profile | Resolution ceiling | FPS | Bitrate | Codec |
|---|---|---|---|---|
| Performance | 720p | 60 | 8 Mbps | H.264 |
| Balanced | 1080p | 30 | 8 Mbps | H.264 |
| Gaming | 1080p | 60 | 16 Mbps | H.264 |
| Quality | 1080p | 60 | 24 Mbps | H.264 |

Plus full manual control (resolution, FPS 24–120, bitrate 1–40 Mbps,
H.264/H.265*, microphone / internal / both / off). *H.265 experimental,
capability-validated.

## Get the APK

**Easiest — GitHub Actions:** push/merge triggers `.github/workflows/build.yml`
(JDK 17 + SDK 34 + NDK), which runs all tests and uploads the **signed**
release APK (`kimia-screen-recorder-signed-release-apk` artifact,
`app-release.apk`) — signed by CI with the owner's keystore held only
in GitHub Secrets (see the signing section in
[`docs/BUILD.md`](docs/BUILD.md)). CI no longer builds a debug APK.

**Locally:**

```bash
export ANDROID_HOME=$HOME/Android/Sdk
sdkmanager "platforms;android-34" "build-tools;34.0.0" "cmake;3.22.1" "ndk;26.3.11579264"
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Host-only tests (no SDK/JDK — just g++ and Python 3):

```bash
./scripts/run_host_tests.sh
```

See [`docs/BUILD.md`](docs/BUILD.md) for full instructions.

## Project structure

```
app/                Android app: Compose UI (dark, RTL-ready EN/FA), permissions flow
recorder-core/      Recording pipeline: capture, encoders, audio, muxer, sync,
                    storage, foreground RecordingService, floating overlay
performance/        Pure Kotlin: pressure score mirror, adaptive controller,
                    stats collector, /proc parsers (host-tested)
native-engine/      C++17 engine (CMake/NDK): CPU/RSS/thermal sampler +
                    pressure scorer behind JNI
root-extension/     Pure Kotlin: read-only root detection/diagnostics (no root needed)
benchmarks/         A/B/C device benchmark harness (adb) + report generator
tests/              Host tests: C++ unit test + static validator
docs/               ARCHITECTURE / PERFORMANCE / DEVICE_COMPATIBILITY /
                    BUILD / KNOWN_LIMITATIONS / TEST_REPORT
```

## Implementation status (honest)

Phases per the project brief. "Host-verified" = compiled & executed in
the build sandbox (§TEST_REPORT); "device-pending" = code complete and
reviewed, awaiting the physical POCO X3 Pro (none was available during
development — see [`docs/TEST_REPORT.md`](docs/TEST_REPORT.md)).
- [`docs/UI_OVERHAUL.md`](docs/UI_OVERHAUL.md) — UI design system, motion, performance engineering, limitations

| Phase | Scope | Status |
|---|---|---|
| 1 | MediaProjection + VirtualDisplay + H.264 + MP4 pipeline | **Code complete; CI compiles + unit tests pass + APK built** (run `52474882217`); on-device: files save to `Movies/KIMIA` and play in Google Photos; strict-player (stagefright) playback retest pending after anchor fix `e4928b0` |
| 2 | Mic + internal audio, timestamp sync | **Code complete; device-pending** (sync listening checks) |
| 3 | Encoder discovery, monitoring, adaptive bitrate/FPS/resolution | **Host-verified** (controller/scorer/stats unit-exercised §1.1/§1.3 of test report); thermal response device-pending |
| 4 | Compose UI, controls, stats, floating overlay | **Code complete** (syntax-scanned); device-pending visual check |
| 5 | Root detection + isolated read-only diagnostics | **Host-verified** (heuristics unit-exercised); non-root unaffected by design |
| 6 | Tests, stress, benchmarks, POCO/PUBG/Delta sessions | **Host tests passing; device/stress/benchmarks pending** (tooling ready) |

## Documentation

- [`docs/USER_DESCRIPTION.md`](docs/USER_DESCRIPTION.md) — توضیحات کاربرپسند برنامه (فارسی + English): معرفی، آموزش شروع ضبط، مجوزها و پرسش‌های پرتکرار
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — modules, pipeline, threading
- [`docs/PERFORMANCE.md`](docs/PERFORMANCE.md) — zero-copy policy, pressure score, adaptation ladder, sync design
- [`docs/DEVICE_COMPATIBILITY.md`](docs/DEVICE_COMPATIBILITY.md) — POCO X3 Pro expectations, API matrix, OEM quirks
- [`docs/BUILD.md`](docs/BUILD.md) — reproducible builds (local + CI)
- [`docs/KNOWN_LIMITATIONS.md`](docs/KNOWN_LIMITATIONS.md) — segments on rotation, dual-track audio, metric definitions, pending device verification
- [`docs/TEST_REPORT.md`](docs/TEST_REPORT.md) — exactly what was executed, results, and explicit blockers
- [`benchmarks/README.md`](benchmarks/README.md) — A/B/C methodology (game-only vs standard vs Performance First)

## License

No license file is currently committed; all rights reserved by the
project owner until a license is added.
