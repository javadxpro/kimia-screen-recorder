# Device compatibility

## Target device (primary)

**POCO X3 Pro** — Snapdragon 860 (Adreno 650), 8 GB RAM, 2400×1080 20:9
display (60/120 Hz), Android 13 (API 33), MIUI/HyperOS screen-recording
stack alongside stock `MediaProjection`.

Expected (to be confirmed on-device via Diagnostics — the app reports what
it finds, never assumes):

- Hardware H.264 encoder `c2.qti.avc.encoder` (Qualcomm Codec2) with
  `COLOR_FormatSurface` input → zero-copy path.
- `PowerManager` thermal status listener available (API 29+).
- `/sys/class/thermal/thermal_zone*` likely **not** readable by the
  unprivileged app on Android 13 (SELinux) → diagnostics shows
  "unavailable"; adaptation uses thermal *status* instead.
- Internal audio capture (`AudioPlaybackCapture`) available for
  MEDIA/GAME usages unless the game opts out.

## Supported range

| Item | Requirement / behaviour |
|---|---|
| Android version | API 29 (Android 10) minimum — set by `AudioPlaybackCapture`, scoped-storage `MediaStore` output, and typed FGS support. Android 13/14 fully handled (notification permission flow, `mediaProjection` FGS type on API 34). |
| ABIs | `arm64-v8a` (target), `armeabi-v7a`, `x86_64` (emulator smoke tests only — emulators have no real hardware encoder/display path, expect the software-encoder warning there). |
| RAM | Designed/tested logic for 8 GB class devices; the memory pressure component uses the actual device total. |
| Encoder | Any H.264 encoder is discovered at runtime. Hardware + Surface preferred; pure-software devices still record (with CPU cost + loud UI warning). H.265 only when a validating HEVC encoder exists. |
| Root | **Never required.** Root extension is read-only detection/diagnostics; stock devices get `NOT_ROOT` and full recording functionality. |

## Version-specific notes

- **Android 14 (API 34)**: foreground service must declare
  `mediaProjection` type + `FOREGROUND_SERVICE_MEDIA_PROJECTION`
  permission and call `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)`
  before creating the VirtualDisplay — implemented in `RecordingService`.
  The consent token is single-use per recording session and never cached.
- **Android 13 (API 33)**: `POST_NOTIFICATIONS` is requested lazily at
  first Record press (not at launch).
- **Android 10–12**: same pipeline; notification/FGS calls take the
  pre-34 branches. Internal audio requires API 29+ (always true given minSdk).
- **Rotation**: orientation flip ends the segment and starts a new file
  (`_seg2` suffix). Same-orientation size reports do not restart.

## Known OEM quirks to watch on device

- Some Codec2 encoders reject `MediaFormat.KEY_LATENCY` or dynamic
  `KEY_FRAME_RATE` changes — both are applied best-effort and tolerated.
- Some encoders reset PTS after `pause()` — detected and rebased in
  `TimestampSync`; verify A/V sync after a pause on the target device and
  note results in the benchmark/test reports.
- MIUI/HyperOS may apply its own screen-record HAL conflicts if the system
  recorder runs simultaneously; KIMIA logs encoder errors rather than
  crashing, but two concurrent captures are not supported.
- Games with `FLAG_SECURE` surfaces or `allowAudioPlaybackCapture="false"`
  will show black video / silent internal track respectively. That is the
  platform honouring the *source app's* choice; KIMIA does not bypass it.

## Verification status

Compatibility above is **design intent + API-level reasoning**, not yet
device-verified (no POCO X3 Pro was attached to the build environment).
On-device confirmation steps are listed in `docs/TEST_REPORT.md`.
