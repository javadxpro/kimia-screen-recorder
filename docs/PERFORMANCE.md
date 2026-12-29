# Performance — the Performance First engine

## Principles

1. **Zero-copy video path.** `VirtualDisplay → encoder input Surface →
   hardware encoder`. No `ImageReader`, no frame copies, no CPU scaling,
   no OpenGL/EGL processing stage. (An Open GL stage would only be
   reconsidered if benchmarks showed its benefit exceeding its overhead;
   by design it does not exist.)
2. **Game performance outranks recording quality** — degradation order is
   fixed: bitrate → FPS → resolution → optional features. Recording
   *stability* (a valid, finalized MP4) is preserved at every step.
3. **Measure, don't guess.** Every number in the UI comes from a measurement
   (encoder timestamps, `/proc` counters, `PowerManager` thermal status).
   Anything not measurable is labeled unavailable — notably **game FPS**,
   which this app does not measure and never substitutes with recording FPS.

## Encoder selection

`EncoderDiscovery` enumerates all registered encoders for the requested
MIME type and ranks them:

1. hardware-accelerated (`MediaCodecInfo.isHardwareAccelerated`, API 29+),
2. supporting `COLOR_FormatSurface` input (mandatory for the zero-copy path),
3. Qualcomm (`*.qti.*`) preferred — the POCO X3 Pro's Snapdragon 860 path
   (`c2.qti.avc.encoder` expected; the app reports whatever it actually finds).

A software encoder is selected only if *no* hardware Surface encoder exists,
and the diagnostics screen + log say so loudly. Requested resolution/FPS/
bitrate are clamped to the encoder's reported ranges with every adjustment
recorded and shown (`EncoderValidation.adjustments`).

H.264 is the primary path. H.265 uses the identical pipeline with
`video/hevc` and capability validation, labeled experimental in the UI.

## Pressure score (0–100)

Sampled every second. The production scorer is the C++ function
`kimia::ComputePressureScore` (`native-engine`); the Kotlin
`PressureScoreCalculator` is a mirror used only when the native library
cannot load. Both are pinned to identical test vectors
(`tests/native/host_test.cpp`, `PressureScoreTest.kt`):

| Component | Formula | Weight |
|---|---|---|
| Thermal | `thermalStatus/6 × 35` (Android PowerManager status 0–6) | 35 |
| CPU | `clamp(cpuPercentTotal/100) × 25` (process % of *total* capacity) | 25 |
| FPS gap | `clamp((target−actual)/target) × 25` | 25 |
| Encoder latency | `clamp(encoderLatencyMs/100) × 10` (unknown → 0) | 10 |
| Memory | `clamp((rss/totalRam)/0.5) × 5` | 5 |

CPU ticks/RSS/thermal zones are read natively (`/proc/self/stat`,
`/proc/self/status`, `/sys/class/thermal`) with Kotlin `/proc` fallbacks.
Thermal zones are often permission-gated to apps on Android 13; absence is
reported as unavailable, and the `PowerManager` thermal *status* (always
available) carries the thermal signal regardless.

### Metric definitions (exact)

- **Recording FPS** — frames delivered to the muxer per second over a 2 s
  window (`RecordingStatsCollector`). Not game FPS.
- **Encoder latency** — EMA (α=0.2) of `dequeueOutputBuffer` wait time.
  With Surface input there is no per-frame capture timestamp available to
  the app, so this measures *encoder back-pressure*, named as such in code
  and UI comments. It is the signal used for adaptation; it is **not**
  glass-to-glass latency.
- **Dropped frames (estimate)** — from muxer PTS gaps: a gap > 2.5× the
  expected frame interval counts `round(gap/interval)−1` missing frames
  (capped per gap). Labeled an estimate everywhere.
- **CPU %** — `(Δutime+Δstime)/ticksPerSec/elapsed/numCores × 100` for the
  KIMIA process (% of total device capacity), `sysconf(_SC_CLK_TCK)` via native.

## Adaptive controller

`AdaptiveBitrateController` (pure Kotlin, host-tested state machine):

- **Down** after 3 consecutive samples with score ≥ 65; **up** after 8
  consecutive samples ≤ 35; 2-sample cooldown after every change
  (hysteresis against quality pumping).
- Downgrade ladder: bitrate ×0.8 steps to a 1 Mbps floor → FPS steps
  (e.g. 60→48→30→24→15) → resolution scales (1.0→0.75→0.5, segment restart)
  → disable optional features (internal-audio source dropped first).
- Bitrate/FPS changes are applied live with `MediaCodec.setParameters`
  (supported by Codec2 vendor encoders; silently tolerated where refused —
  no segment restart, no recording interruption).
- Upgrades reverse the ladder, capped at the user's configured profile.

## Audio/video synchronization

- Audio PTS = `AudioRecord.getTimestamp` capture instant mapped onto the
  segment timeline (monotonic clock), minus paused time. The AAC encoder
  carries these timestamps through a FIFO so output samples keep
  capture-aligned PTS (AAC priming does not shift the timeline).
- Video PTS: encoder timestamps are anchored at the first delivered frame:
  `timeline = arrival − segmentStart − latencyAtFirstFrame`, later frames
  keep encoder-relative spacing, minus paused time. Residual offset is
  bounded by first-frame latency-estimate error (tens of ms typical).
- Pause: the encoder is paused and audio capture keeps draining (discarding),
  so both timelines jump by the pause duration and the offset subtraction
  keeps the recording continuous. Encoders that reset their PTS clock after
  pause are detected and rebased (`TimestampSync`).

Audio restrictions imposed by Android/source apps are respected, never
worked around: internal capture needs the user's MediaProjection consent
and `RECORD_AUDIO`, matches only MEDIA/GAME/UNKNOWN usages, and apps that
opt out (`allowAudioPlaybackCapture="false"`) simply contribute no audio.
Unavailable sources degrade gracefully (mic-only / internal-only /
video-only) with a log line and UI status.

## Recording profiles

| Profile | Resolution (ceiling) | FPS | Bitrate | Codec |
|---|---|---|---|---|
| Performance | 720p | 60 | 8 Mbps | H.264 |
| Balanced | 1080p | 30 | 8 Mbps | H.264 |
| Gaming | 1080p | 60 | 16 Mbps | H.264 |
| Quality | 1080p | 60 | 24 Mbps | H.264 |

Ceilings apply to long/short edges independently (a 2400×1080 panel at the
720p ceiling records 1280×576 — full 20:9 frame, no crop/distortion).
Everything is additionally validated against the selected encoder.

## Floating controls

Implemented with plain Android `View`s in a `TYPE_APPLICATION_OVERLAY`
window owned by the recording service, not Compose: an overlay must inflate
from a Service context without activity-lifecycle ceremony, stay draggable,
and cost ~zero CPU. The main UI is Compose Material 3 (dark, RTL-aware).
