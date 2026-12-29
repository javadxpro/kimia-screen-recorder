#include "kimia/pressure_score.h"

#include <algorithm>

namespace kimia {
namespace {

double Clamp01(double v) { return std::clamp(v, 0.0, 1.0); }

}  // namespace

double ComputePressureScore(const PressureInputs& in) {
    const double thermal =
        (std::clamp(in.thermalStatus, 0, 6) / 6.0) * 35.0;
    const double cpu = Clamp01(in.cpuPercentTotal / 100.0) * 25.0;

    double fpsGap = 0.0;
    if (in.targetFps > 0) {
        fpsGap = Clamp01((in.targetFps - in.recordingFps) /
                         static_cast<double>(in.targetFps)) *
                 25.0;
    }

    double latency = 0.0;
    if (in.encoderLatencyMs >= 0.0) {
        latency = Clamp01(in.encoderLatencyMs / 100.0) * 10.0;
    }

    double memory = 0.0;
    if (in.totalMemMb > 0.0) {
        memory = Clamp01((in.rssMb / in.totalMemMb) / 0.5) * 5.0;
    }

    return std::clamp(thermal + cpu + fpsGap + latency + memory, 0.0, 100.0);
}

}  // namespace kimia
