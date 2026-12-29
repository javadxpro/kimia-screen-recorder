#pragma once

// Weighted resource-pressure scorer (0..100). Single production scoring path:
// the Kotlin adaptive controller consumes this function's result via JNI and
// only falls back to its Kotlin mirror (PressureScoreCalculator) when the
// native library is unavailable.
//
// The formula is pinned by shared test vectors across:
//   - performance/.../PressureScoreTest.kt
//   - tests/native/host_test.cpp
// Change all three together, or neither is trustworthy.
//
//   thermal : (thermalStatus / 6)                      * 35
//   cpu     : clamp(cpuPercentTotal, 0, 100) / 100     * 25
//   fpsGap  : clamp((targetFps - recordingFps)/targetFps, 0, 1) * 25  (0 if targetFps<=0)
//   latency : clamp(encoderLatencyMs / 100, 0, 1)      * 10  (0 if encoderLatencyMs<0)
//   memory  : clamp((rssMb/totalMemMb)/0.5, 0, 1)      * 5   (0 if totalMemMb<=0)
//   score   = clamp(sum, 0, 100)

namespace kimia {

struct PressureInputs {
    double cpuPercentTotal = 0.0;   // percent of TOTAL device capacity, 0..100
    double rssMb = 0.0;             // recorder process RSS, MiB
    double totalMemMb = 0.0;        // device RAM, MiB (0 = unknown)
    int thermalStatus = 0;          // Android PowerManager status 0..6
    double encoderLatencyMs = -1.0; // EMA dequeue latency, ms (-1 = unknown)
    double recordingFps = 0.0;      // measured recording output FPS
    int targetFps = 0;              // configured recording FPS
};

double ComputePressureScore(const PressureInputs& in);

}  // namespace kimia
