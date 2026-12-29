#!/usr/bin/env bash
# KIMIA benchmark collector: runs ONE labelled condition against a real device.
#
# Usage:
#   ./benchmarks/measure.sh <game-package> <A|B|C> <duration-seconds> [out-dir]
#
#   A = game without recording
#   B = game with standard 1080p/60 recording (Performance First OFF)
#   C = game with Performance First ON (Gaming/Performance profile)
#
# The script NEVER invents numbers. It collects raw dumpsys output plus
# periodic thermal/memory samples while YOU play the game for the duration,
# and writes everything to benchmarks/results/<timestamp>/<label>/.
# Recording-side metrics (recording FPS, encoder latency, recorder CPU/RAM)
# come from the app itself: Diagnostics -> Copy stats (JSON) -> paste into
# summary.csv (see benchmarks/README.md). If no device/adb is present the
# script says so and exits without writing any result files.
set -u

PKG="${1:-}"
LABEL="${2:-}"
DUR="${3:-60}"
if [ -z "$PKG" ] || [ -z "$LABEL" ]; then
    echo "Usage: $0 <game-package> <A|B|C> [duration-seconds] [out-dir]" >&2
    exit 64
fi
case "$LABEL" in A|B|C) ;; *) echo "Label must be A, B or C" >&2; exit 64;; esac

if ! command -v adb >/dev/null 2>&1; then
    echo "BLOCKED: adb not found. Install Android platform-tools and connect the POCO X3 Pro." >&2
    exit 2
fi
STATE="$(adb get-state 2>/dev/null || true)"
if [ "$STATE" != "device" ]; then
    echo "BLOCKED: no adb device connected (state='${STATE:-}'). Connect the POCO X3 Pro with USB debugging." >&2
    exit 2
fi

STAMP="$(date +%Y%m%d_%H%M%S)"
OUT="${4:-benchmarks/results/$STAMP/$LABEL}"
mkdir -p "$OUT"

{
    echo "label=$LABEL"
    echo "package=$PKG"
    echo "planned_duration_s=$DUR"
    echo "device_model=$(adb shell getprop ro.product.model | tr -d '\r')"
    echo "android_version=$(adb shell getprop ro.build.version.release | tr -d '\r')"
    echo "sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
    echo "started_epoch=$(date +%s)"
} > "$OUT/meta.txt"

echo "Run $LABEL: play '$PKG' now for ${DUR}s under identical game settings/conditions."
echo "Output: $OUT"

# Reset the game's frame stats so this run measures only this window.
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1 || true
# Make sure the game is foreground; the user drives gameplay from here.
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true

# Background sampler: thermal status + game PSS + total CPU jiffies every 5 s.
(
    END=$(( $(date +%s) + DUR ))
    while [ "$(date +%s)" -lt "$END" ]; do
        echo "--- $(date +%s)"
        adb shell dumpsys thermalservice 2>/dev/null | grep -iE "status|Thermal" | head -5
        adb shell dumpsys meminfo "$PKG" 2>/dev/null | grep -E "TOTAL PSS|TOTAL RSS" | head -2
        adb shell head -1 /proc/stat 2>/dev/null
    done > "$OUT/samples_5s.txt" 2>/dev/null &
    echo $! > "$OUT/.sampler_pid"
)

sleep "$DUR"

kill "$(cat "$OUT/.sampler_pid")" >/dev/null 2>&1 || true
rm -f "$OUT/.sampler_pid"

adb shell dumpsys gfxinfo "$PKG" > "$OUT/gfxinfo.txt" 2>/dev/null || true
adb shell dumpsys meminfo "$PKG" > "$OUT/meminfo.txt" 2>/dev/null || true
adb shell dumpsys thermalservice > "$OUT/thermalservice.txt" 2>/dev/null || true
adb shell dumpsys cpuinfo > "$OUT/cpuinfo.txt" 2>/dev/null || true

# Recording file produced during this run (B and C), if any.
adb shell "ls -ltr /sdcard/Movies/KIMIA 2>/dev/null | tail -5" > "$OUT/recordings_ls.txt" 2>/dev/null || true

echo "ended_epoch=$(date +%s)" >> "$OUT/meta.txt"
echo "Collected raw dumps into $OUT"
echo "Next: in KIMIA, start the matching recording (for B/C), then Diagnostics -> Copy stats (JSON)"
echo "and fill $OUT/summary.csv per benchmarks/README.md. Missing metrics stay 'unavailable'."
