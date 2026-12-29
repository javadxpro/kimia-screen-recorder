# KIMIA Screen Recorder — Architecture

## Design rule

**The game always wins.** Every subsystem below exists to keep a hardware
encoder fed with zero-copy frames while spending as little CPU as possible,
and to degrade *recording quality gracefully* — never recording stability,
and never the game's frame budget.

## Module map (Gradle)

| Module | Kind | Contents |
|---|---|---|
| `:app` | Android application | `MainActivity`, Compose UI (Home / Settings / Diagnostics), `RecorderViewModel`, Android root probes (`AndroidRootChecks`) |
| `:recorder-core` | Android library | Recording pipeline: capture, encoders, audio, muxer, sync, storage, `RecordingService`, shared settings/state |
| `:performance` | Pure Kotlin/JVM | Pressure-score mirror, `AdaptiveBitrateController`, `RecordingStatsCollector`, `/proc` parsers — fully unit-tested on the host |
| `:native-engine` | Android library + CMake | C++17 sampler (CPU ticks, RSS, thermal zones) and pressure scorer, exposed via JNI (`NativePerfBridge`) |
| `:root-extension` | Pure Kotlin/JVM | Read-only root heuristics/diagnostics behind injected probes (host-testable) |

Dependency direction is strictly one-way: `app → recorder-core → {performance, native-engine}`, `app → root-extension → performance`. The two pure-JVM modules have no Android imports, which is what makes them compilable and testable on any machine with a JDK.

## Recording pipeline (per segment)

```
                     ┌────────────────────────────────────────────────────────┐
                     │ RecordingService (foreground, mediaProjection type)    │
                     │  owns MediaProjection token + consent lifecycle        │
                     └───────────────┬────────────────────────────────────────┘
                                     │ creates
                                     ▼
┌──────────────┐  Surface   ┌─────────────────┐   encoded    ┌───────────────┐
│ VirtualDisplay│──────────▶│ VideoEncoder    │─────────────▶│               │
│ (AUTO_MIRROR) │  zero-copy │ MediaCodec      │  drain thread│  MuxerWriter  │
└──────────────┘            │ (hardware H.264)│              │  MediaMuxer   │
                            └─────────────────┘              │  MP4 track(s) │
┌──────────────┐  PCM       ┌─────────────────┐   AAC        │               │
│ AudioRecord  │───────────▶│ AudioEncoder    │─────────────▶│               │
│ mic/internal │  capture   │ MediaCodec AAC  │  drain thread│               │
└──────────────┘  thread    └─────────────────┘              └───────┬───────┘
        │ timestamps (getTimestamp)                                   │ FileDescriptor
        ▼                                                             ▼
┌──────────────────────────────────────────────┐        MediaStore Movies/KIMIA
│ TimestampSync: one timeline, monotonic PTS,  │        (IS_PENDING until finalized)
│ pause offsets, video origin anchoring        │
└──────────────────────────────────────────────┘
        ▲
        │ 1 Hz PerfSample (CPU, RSS, thermal, encoder-latency EMA,
        │ recording FPS, dropped estimate, bytes written)
┌──────────────────────────────────────────────┐
│ SegmentRecorder stats thread                 │
│  native sampler (fallback: Kotlin /proc)     │
│  pressure score (native; fallback: mirror)   │
│  AdaptiveBitrateController → actions:        │
│   SetBitrate (live) · SetFrameRate (live) ·  │
│   RestartAtScale (new segment) · DisableOpt. │
└──────────────────────────────────────────────┘
```

### Key classes

- **`SegmentRecorder`** (`recorder-core/.../capture`) — one immutable encode
  configuration (size/FPS/codec fixed at `configure()` time). Owns all
  threads and the full start/stop choreography. Rotation and resolution
  changes end the segment (finalizing a playable MP4) and the service starts
  the next one; bitrate/FPS changes apply live via `setParameters`.
- **`VideoEncoder`** — `MediaCodec` with `COLOR_FormatSurface` input. The
  surface *is* the VirtualDisplay target: frames never touch application
  memory. One drain thread copies encoded bytes (unavoidable API) to the muxer.
- **`EncoderDiscovery`** — enumerates codecs, ranks hardware + Surface-input
  first (Qualcomm `c2.qti.*` preferred on the POCO X3 Pro), and *validates*
  every requested profile against reported limits, reporting each clamp.
- **`AudioCapture` / `AudioEncoder`** — per-source read thread → AAC encoder
  with capture-aligned PTS (FIFO of queued timestamps matched to outputs).
  Mic or internal or both (two AAC tracks). Queue-full drops a 23 ms chunk
  rather than ever blocking the capture thread.
- **`MuxerWriter`** — single-lock `MediaMuxer` owner handling the
  "tracks added before start" rule with bounded pre-start buffering, and
  publish/discard validity (≥1 real video sample).
- **`TimestampSync`** — audio PTS from `AudioRecord.getTimestamp` on the
  segment timeline; video anchored at first frame (`arrival − latency`),
  pause offsets subtracted on both; per-track strictly-increasing guarantee
  including across pause/resume and encoder PTS-clock resets (rebased).
- **`RecordingService`** — Android 14 FGS rules: foreground with
  `mediaProjection` type *before* touching the token; token used once and
  stopped on teardown; notification Pause/Stop actions; optional floating
  overlay (plain Views — see PERFORMANCE.md for why not Compose there);
  rotation-triggered segment restarts (debounced, rate-limited,
  orientation-based to avoid restart loops); screen-off auto-pause.
- **State/Settings** — `RecordingStateBus` (one-writer `StateFlow`) for UI,
  `RecorderSettings` (one SharedPreferences file shared by UI and service).

## Threads (steady state, video-only Performance profile)

| Thread | Work | CPU policy |
|---|---|---|
| SurfaceFlinger/encoder HW | composition + encode | zero app CPU |
| `kimia-video-drain` | copy ~60 small buffers/s to muxer | dequeue timeout 10 ms; wakes on output |
| `kimia-perf-stats` | 1 Hz sampling + adaptation | sleeps 1 s between samples |
| audio threads (×sources) | read 1024-frame chunks, queue to AAC | only when audio enabled |
| `kimia-vd-callback` | rotation events | idle |

There is **no per-frame Kotlin work** on the video path beyond timestamp
arithmetic and a `ByteArray` copy out of the codec output buffer (required
by the `MediaMuxer` API). No OpenGL stage, no frame reads, no scaling on CPU.

## Why segments?

`MediaCodec`+`MediaMuxer` cannot change resolution mid-stream. Rather than
pretend otherwise, KIMIA finalizes a valid MP4 and starts the next segment
(`KIMIA_20261229_120000_seg2.mp4`). Rotation within the same orientation
(2400×1080 reported vs 1920×864 encoded) does **not** restart — only an
orientation flip does. See `docs/KNOWN_LIMITATIONS.md`.
