# Test report

Date: 2026-12-29. Environment for the results in §1: Debian 12 sandbox,
x86_64, 3.8 GiB RAM, **no JDK/Android SDK preinstalled, no Android device
or emulator attached**, outbound network allowlisted to
`github.com`, `codeload.github.com`, `api.github.com`,
`registry.npmjs.org`, `pypi.org`, `files.pythonhosted.org` only.

## 1. Executed and passing (this environment)

### 1.1 Native C++17 engine — host unit test (23/23 PASS)

`tests/native/host_test.cpp` compiled with the host compiler against the
**exact production sources** (`perf_sampler.cpp`, `pressure_score.cpp`):

```
g++ -std=c++17 -O2 -Wall -Wextra -I native-engine/src/main/cpp/include \
  native-engine/src/main/cpp/src/perf_sampler.cpp \
  native-engine/src/main/cpp/src/pressure_score.cpp \
  tests/native/host_test.cpp -o /tmp/kimia_host_test && /tmp/kimia_host_test
→ 23/23 checks passed, RESULT: PASS, no warnings
```

Covers: pressure-score vectors (including the vector shared with the
Kotlin mirror), `/proc/self/stat` parsing with a comm field containing
spaces/parentheses, CPU-% math incl. zero-elapsed/negative-delta guards,
`VmRSS` parsing, file-backed readers, and thermal-zone enumeration
(valid zones kept, garbage/missing zones skipped, millidegrees→°C).
Reproduce anytime with `./scripts/run_host_tests.sh`.

### 1.2 Static validation (13/13 PASS)

`tests/host/validate_static.py`: XML well-formedness of every resource/
manifest; EN↔FA string-key parity; every `R.string.*` reference resolves;
Kotlin `external fun` ↔ C++ JNI export parity (6/6); Gradle modules
declared = modules on disk; manifest FGS `mediaProjection` type +
permission present and **no INTERNET permission**; privileged-command
scan (the only `su -c` in the codebase is the whitelisted `su -c id`
probe); shared pressure-vector pin present.

### 1.3 Pure-Kotlin modules — compiled and exercised (42/42 PASS)

Toolchain obtained from allowlisted hosts (the standard distribution
hosts are unreachable here — see §2): Temurin JRE 25 via PyPI `jdk4py`,
Kotlin compiler 2.5.0 via the npm `kotlin-compiler` package.

- `:performance` sources compile clean (`kotlinc-jvm -jvm-target 17`).
- `:root-extension` sources compile clean against it.
- `RecordingProfile.kt` (Android-free model incl. `CaptureSizing`)
  compiles clean.
- A harness executing the same assertions as the committed JUnit suites
  against those production jars: **42 checks, 0 failures**. This caught
  two *test-expectation* bugs (not production bugs): the cooldown test
  miscounted the 2-window cooldown + 3-sample streak, and the ladder
  test read the last feed result instead of the emitted action. Both
  JUnit tests were corrected to assert the exact action sequence
  (bitrate ×0.8 ladder to the 1 Mbps floor → FPS 48/30/24/15 →
  scales 0.75/0.5 → `DisableOptionalFeatures`).
- Pressure vectors, stats collector (60 fps window, PTS-gap dropped
  estimate, latency EMA), `/proc` parsers, capture-sizing vectors
  (2400×1080→1280×576 @720p ceiling, portrait 1080p→864×1920, no-upscale,
  0.75 ladder), and root heuristics (stock→NOT_ROOT, su path→LIKELY,
  only `uid=0` confirms) all pass.

The committed JUnit suites (`:performance:test`, `:root-extension:test`,
`recorder-core` sizing test, `:app:testDebugUnitTest`) contain these
assertions. They are **not run via Gradle in this sandbox** (no
Gradle/Android toolchain available — §2) but every assertion was
executed against the same compiled production classes via §1.3 — and
**the suites have since been executed via Gradle in CI and pass**
(run `52474882217`, §3).

### 1.4 Android-bound Kotlin — syntax scan only

All `recorder-core` + `app` Kotlin was fed to `kotlinc` without
`android.jar`/Compose artifacts (unobtainable here). Result: **zero
syntax-class errors**; all diagnostics were unresolved Android/Compose
references (expected) plus one non-exhaustive `when` (fixed with an
`else` branch). This is a syntax sanity check, **not** a type-check —
the authoritative compile is the CI Gradle build (§3).

### 1.5 Benchmark tooling dry-runs

- `benchmarks/analyze.py` with no collections → writes the honest
  "NO DEVICE DATA COLLECTED YET" report (no fabricated numbers).
- `benchmarks/measure.sh` without adb/device → prints BLOCKED, exits 2,
  writes nothing.

## 2. Blocked in this environment (explicit blockers)

| Item | Blocker |
|---|---|
| `./gradlew :app:assembleDebug` **in this sandbox** | No JDK/Android SDK installed and their download hosts (`dl.google.com`, `repo.maven.apache.org`, `plugins.gradle.org`, `services.gradle.org`) are outside the network allowlist; GitHub *release assets* (`objects.githubusercontent.com`) are also blocked. The APK is therefore built in CI instead — successfully (§3). |
| On-device recording verification (MP4 plays, A/V sync, pause/resume, rotation segments, permission revocation) | No POCO X3 Pro / any Android device or emulator attached. |
| 30-minute stress test; PUBG Mobile / Delta Force sessions | Same — requires the physical target device. |
| A/B/C benchmark runs | Same — requires device + adb; tooling is ready and verified to refuse gracefully (§1.5). |
| Thermal behaviour under sustained gaming load | Requires device; adaptive logic is unit-verified (§1.1/§1.3), thermal *response* is not yet observed. |

Nothing in §1 should be read as device verification. Device-bound
acceptance criteria (installable APK running on the POCO X3 Pro,
playable MP4, A/V sync, 30-min stress) remain **pending hardware**
and are tracked in `docs/KNOWN_LIMITATIONS.md`.

## 3. CI verification

`.github/workflows/build.yml` (JDK 17 + Android SDK 34 + NDK 26.3 +
CMake 3.22.1) runs, on every push/PR: host tests (§1.1+§1.2), all
Gradle unit tests, and `:app:assembleDebug`, uploading the APK as a
workflow artifact. The committed Gradle wrapper (8.9) bootstraps
without any manual Gradle install.

**Observed green run:** `52474882217` (commit `674872d`) —
https://github.com/javadxpro/kimia-screen-recorder/actions/runs/52474882217
— all steps passed (host tests, `:performance:test`,
`:root-extension:test`, `:recorder-core:testDebugUnitTest`,
`:app:testDebugUnitTest`, `:app:assembleDebug`), and the workflow
artifact **`kimia-screen-recorder-debug-apk`** (10,729,422 bytes) was
uploaded. Getting there took an iterative fix loop against the real
SDK 34 compiler (playback-capture `AudioRecord.Builder`, no
`VirtualDisplay.Callback.onResized` on the platform, `MediaCodec` has
no pause/resume — pause is `flush()` + drop-while-paused, muxer
constant and `BufferInfo` type, `EncoderCapabilities.BITRATE_MODE_*`,
`Range<Integer>` frame rates, cross-module smart casts). The
sandbox itself still cannot download the artifact (blob host outside
the allowlist); download it from the run page above, or build locally
per `docs/BUILD.md`.

Note: a green CI build proves the code compiles, the JUnit suites
pass, and an installable APK is produced. It does **not** prove
on-device recording works — §4 remains the gate for that.

### On-device findings so far (2026-12-29, user device)

- Recordings **save correctly** to `Movies/KIMIA` (visible in Files/Gallery)
  since the ParcelFileDescriptor-retention fix (`c6175c7`). Before that fix
  the fd was closed by GC mid-recording and every segment was discarded.
- **Google Photos plays the recordings.** Xiaomi Gallery shows nothing and
  MT Manager reports "source error" (both MediaPlayer/stagefright-based)
  for recordings made before the timeline-anchor fix (`e4928b0`): the codec
  config sample's PTS (usually 0) anchored the video timeline, shifting the
  track by the surface clock's uptime. `e4928b0` fixes the anchor; strict
  player retest on that build is pending user confirmation.
- No storage permission is requested, by design: MediaStore scoped storage
  (`Movies/KIMIA` + `IS_PENDING`) needs none on API 29+.
- Editor/platform acceptance (video editors, upload pipelines): **untested**.
  If an editor/platform rejects a file, the user will report the app and
  error text; a sample MP4 is requested for box-level diagnosis
  (moov/avcC/edit-list) before further changes.

## 4. On-device checklist (to close the pending items)

1. Install CI/local APK on the POCO X3 Pro; Diagnostics → confirm the
   expected hardware encoder (`c2.qti.avc.encoder` or actual reported
   name) is selected and Surface input is available.
2. Record 60 s (Gaming profile): MP4 plays in Gallery/VLC; file in
   `Movies/KIMIA`; recording FPS ≈ target; no sustained thermal
   escalation beyond the game-only baseline.
3. Mic-only, internal-only, and mic+internal recordings; listen for
   A/V sync (clap test) and check both tracks in VLC for dual mode.
4. Pause 10 s mid-recording, resume; verify no A/V jump/gap artifacts.
5. Rotate portrait↔landscape; verify segment files finalize cleanly.
6. Revoke MediaProjection mid-recording (notification shade stop);
   verify file finalizes or is discarded safely and service exits.
7. 30-minute stress: memory stable (RSS from Diagnostics/stats JSON),
   no encoder errors in log, adaptive ladder engages under sustained
   load if thermals rise (watch pressure/degradation fields).
8. Run benchmarks A/B/C (`benchmarks/README.md`) and regenerate
   `benchmarks/BENCHMARK_REPORT.md` from real data.

## 5. UI overhaul verification (2026-12-29)

Design-system + interaction overhaul (docs/UI_OVERHAUL.md), integrated into
the existing app; recording engine untouched except control-plane additions
(pre-record countdown phase, auto-stop timer, optional wake lock, overlay
collapse). CI run 52508030342 green: host suites, all Gradle unit tests,
:app:assembleDebug (APK artifact 10,797,206 bytes). No device/emulator was
available here, so no screenshots or on-device frame-time/memory numbers
exist for the new UI — see UI_OVERHAUL.md section 7 for what remains to be
captured/measured on the POCO X3 Pro. Earlier feature checkpoint (recordings
library, countdown, auto-stop, keep-awake, low-storage guard) shipped in
cac396c and is included in this build.
