# Known limitations

Honest list — nothing here is hidden. Items marked **[device-verify]**
need confirmation on the target POCO X3 Pro (no device was attached to
the build/verification environment; see `docs/TEST_REPORT.md`).

## Recording pipeline

- **Rotation creates a new file segment.** `MediaCodec`/`MediaMuxer`
  cannot change resolution mid-stream, so an orientation flip finalizes
  the current MP4 and starts `..._seg2.mp4` (etc.). Same-orientation
  resizes do not restart. Segments are individually playable.
- **Resolution degradation restarts the segment** (same mechanism).
  Bitrate/FPS degradation is live (`setParameters`) and seamless.
- **Live FPS changes are encoder-dependent.** Qualcomm Codec2 accepts
  dynamic frame-rate parameters in practice, but encoders that refuse
  keep capturing at display rate; stats always show the *measured*
  recording FPS so this is visible, never faked. **[device-verify]**
- **Pause/resume is flush-based** (`MediaCodec` has no pause/resume):
  pause detaches the VirtualDisplay surface, `flush()`es the encoder
  (next output is a fresh config + keyframe), and drops media samples
  while paused; resume re-attaches the surface. Some OEM encoders may
  reject `flush()` with Surface input (tolerated — the drop gate still
  keeps paused samples out of the file, worst case a glitch until the
  next IDR at the 1 s interval). A/V sync after long pauses should be
  spot-checked on device. **[device-verify]**
- **Encoder latency shown is a dequeue-wait EMA** (back-pressure proxy),
  not capture-to-encode latency, which Surface input does not expose.
- **A/V sync residual**: video anchoring estimates first-frame latency;
  expect tens of ms residual worst-case, more on encoders whose
  `AudioRecord` timestamps lag. Within normal lip-sync tolerance for
  gameplay capture; not broadcast-grade. **[device-verify]**

## Audio

- **Internal audio is best-effort by platform design.** Consent via
  MediaProjection + `RECORD_AUDIO` required; source apps can opt out
  (`allowAudioPlaybackCapture="false"`), `FLAG_SECURE` apps and some
  usages produce silence. KIMIA reports the actual audio status in UI/logs.
- **Mic + Internal = two MP4 audio tracks**, not a mixed track. Some
  gallery players only play the first track; VLC/ExoPlayer play both.
  Mixing was rejected deliberately: dual-track costs zero extra CPU
  (Performance First) and loses nothing; a mix-down option can be added
  later behind a setting.
- Microphone uses `AudioSource.MIC` (no AEC/NS DSP path) for predictable
  cost; voice-chat echo handling is the game's job.

## Metrics honesty

- **Game FPS is not measured by this app** and is labeled *Unavailable*
  in app and reports. Benchmarks use `dumpsys gfxinfo` for game-side
  frame pacing (see `benchmarks/README.md`). Recording FPS ≠ game FPS.
- Dropped-frame counts are PTS-gap *estimates* (defined in
  `docs/PERFORMANCE.md`), exact only when the encoder emits regular PTS.
- Thermal *zones* are usually unreadable to unprivileged apps on
  Android 13; thermal *status* (PowerManager) is always used instead.

## Platform / device

- **No verification on physical hardware yet** — no POCO X3 Pro, emulator
  with hardware encoder, PUBG Mobile, or Delta Force session was
  available in the development environment. The 30-minute stress test
  and A/B/C benchmarks are defined (`benchmarks/`) but **not yet run**;
  `benchmarks/BENCHMARK_REPORT.md` currently (honestly) says so.
- H.265 is implemented through the same validated pipeline but marked
  experimental; prefer H.264 on the target device until HEVC encoder
  behaviour is flashed out on hardware. **[device-verify]**
- Emulator (x86_64) recordings use software encoders and do not validate
  the hardware path or performance characteristics.
- Two simultaneous screen captures (KIMIA + OEM recorder/scrcpy) contend
  for the encoder/display pipeline and are not supported.

## Root extension

- Detection only. `CONFIRMED_ROOT` requires the user to explicitly tap
  "Run su probe", which executes exactly `su -c id` with a timeout.
  There is deliberately **no** functionality to modify the device,
  overclock, spoof, or touch game memory — on rooted or stock devices.
- Package-visibility on Android 11+ may hide root-manager packages if
  the `<queries>` declarations are filtered by the OEM; absence of an
  indicator is reported as `NOT_ROOT`/unknown, never as proof.

## Privacy/security posture (by design, not limitation)

- No `INTERNET` permission, no analytics/crash SDKs, no backups
  (`allowBackup=false`). Recordings stay in `Movies/KIMIA` on-device.
