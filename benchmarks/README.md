# Benchmarking KIMIA on the POCO X3 Pro

Three comparable runs, same game, same in-game settings, same scene/lighting
as far as humanly repeatable, same duration (recommend 120 s):

| Run | Condition |
|-----|-----------|
| A | Game only, no recording |
| B | Game + standard fixed 1080p/60 recording (Performance First **off**) |
| C | Game + recording with Performance First **on** (Gaming or Performance profile) |

## Procedure

1. Connect the POCO X3 Pro via adb (`adb devices` must show it as `device`).
2. For each run:
   - Launch the game yourself, reach the test scene, pause in a safe spot.
   - `./benchmarks/measure.sh <package> A 120`
   - Play the same route/sequence for the full duration.
   - For B/C: start the KIMIA recording *before* running the script's window
     (or during its 120 s), then stop it right at the end.
3. In KIMIA: **Diagnostics → Copy stats (JSON)**. Create `summary.csv` next to
   the collected `meta.txt` with these columns (values from the JSON + the
   MP4 file size from `recordings_ls.txt`):

   ```csv
   recording_fps_actual,encoder_latency_ms,recorder_cpu_percent,recorder_rss_mb,dropped_frames_estimate,file_size_mb,profile_used,notes
   59.8,4.2,6.1,214,3,182.4,Gaming,
   ```

   Empty cell = that metric was not captured → reported as `unavailable`.
4. `python3 benchmarks/analyze.py` → `benchmarks/BENCHMARK_REPORT.md`.

## What is measured, and by whom

- **Game frame pacing**: `dumpsys gfxinfo <game>` (frames rendered, janky
  frames, 50/90/95/99th percentile render times). This is the platform's own
  accounting for the game process, not KIMIA's guess. On builds where
  gfxinfo does not expose a clean FPS number we report the raw counters and
  percentiles instead of deriving a fake FPS.
- **Recording FPS / encoder latency / recorder CPU & RSS / dropped-frame
  estimate**: measured inside KIMIA from encoder output timestamps,
  `/proc/self/stat`, `/proc/self/status` (or the native sampler) and
  `PowerManager` thermal status. Exported via Diagnostics → Copy stats.
  `encoder latency` is the dequeue-wait EMA (encoder back-pressure proxy),
  **not** capture-to-photon latency.
- **Thermal**: `dumpsys thermalservice` snapshots + 5 s samples.
- **Memory of the game**: `dumpsys meminfo <game>` TOTAL PSS in the samples.

## Limitations (read before quoting numbers)

- Human gameplay is not perfectly repeatable; treat A/B/C deltas as
  indicative, especially under ±10%.
- gfxinfo percentiles are over the whole `dumpsys` window; a single hitch
  (loading spike) skews p99. Note any such event in `summary.csv` notes.
- Ambient temperature and battery level affect thermals; run A/B/C back to
  back, starting each at a similar battery/thermal state, and record the
  starting thermal status in `notes`.
- PUBG Mobile/Delta Force may restrict `dumpsys gfxinfo` for their process
  on some builds; if the file comes back empty, say so in the report
  (analyze.py will show `unavailable`) rather than substituting numbers.

No benchmark numbers are committed to this repository until they are
produced by the procedure above on a real device.
