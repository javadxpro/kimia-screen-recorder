// Host-side unit test for the KIMIA native performance engine.
//
// Builds with a plain host C++17 compiler - no Android SDK, NDK, or device
// required. It compiles the exact production sources used on-device
// (perf_sampler.cpp, pressure_score.cpp) and exercises them against fixture
// /proc and /sys-class-thermal contents.
//
// Build & run (from repo root):
//   scripts/run_host_tests.sh
// or manually:
//   g++ -std=c++17 -O2 -Wall -Wextra -I native-engine/src/main/cpp/include
//       native-engine/src/main/cpp/src/perf_sampler.cpp
//       native-engine/src/main/cpp/src/pressure_score.cpp
//       tests/native/host_test.cpp -o /tmp/kimia_host_test
//   /tmp/kimia_host_test

#include <cmath>
#include <cstdio>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <string>

#include "kimia/perf_sampler.h"
#include "kimia/pressure_score.h"

namespace fs = std::filesystem;

namespace {

int g_failures = 0;
int g_checks = 0;

void Check(bool cond, const std::string& name) {
    ++g_checks;
    if (!cond) {
        ++g_failures;
        std::cout << "FAIL: " << name << "\n";
    } else {
        std::cout << "pass: " << name << "\n";
    }
}

void CheckNear(double actual, double expected, double eps, const std::string& name) {
    const bool ok = std::fabs(actual - expected) <= eps;
    ++g_checks;
    if (!ok) {
        ++g_failures;
        std::cout << "FAIL: " << name << " (expected " << expected << ", got " << actual
                  << ")\n";
    } else {
        std::cout << "pass: " << name << "\n";
    }
}

void WriteFile(const fs::path& path, const std::string& content) {
    std::ofstream out(path);
    out << content;
}

// ---------------------------------------------------------------- pressure --

void TestPressureScore() {
    using kimia::PressureInputs;
    using kimia::ComputePressureScore;

    // Idle device -> 0. thermal 0 + cpu 0 + gap 0 (60==60) + latency n/a + mem 0.
    CheckNear(ComputePressureScore(PressureInputs{0, 0, 0, 0, -1, 60, 60}), 0.0, 1e-9,
              "pressure/idle");

    // thermal only: SEVERE(3)/6 * 35 = 17.5
    {
        PressureInputs in{};
        in.thermalStatus = 3;
        in.recordingFps = 60;
        in.targetFps = 60;
        CheckNear(ComputePressureScore(in), 17.5, 1e-9, "pressure/thermal-only");
    }

    // SHARED VECTOR with performance/.../PressureScoreTest.kt - keep in sync.
    // thermal MODERATE 2/6*35=11.666..., cpu 20%->5, gap (60-48)/60=0.2->5,
    // latency 25ms->2.5, mem 512/8192=0.0625 ->/0.5=0.125 -> 0.625. Total 24.791666...
    {
        PressureInputs in;
        in.cpuPercentTotal = 20.0;
        in.rssMb = 512.0;
        in.totalMemMb = 8192.0;
        in.thermalStatus = 2;
        in.encoderLatencyMs = 25.0;
        in.recordingFps = 48.0;
        in.targetFps = 60;
        CheckNear(ComputePressureScore(in), 24.7916666667, 1e-6, "pressure/shared-vector");
    }

    // Saturated -> clamps at 100.
    {
        PressureInputs in;
        in.cpuPercentTotal = 100.0;
        in.rssMb = 4096.0;
        in.totalMemMb = 8192.0;
        in.thermalStatus = 6;
        in.encoderLatencyMs = 500.0;
        in.recordingFps = 0.0;
        in.targetFps = 60;
        CheckNear(ComputePressureScore(in), 100.0, 1e-9, "pressure/saturated");
    }

    // Unknowns contribute zero, not garbage: latency -1 and totalMem 0.
    {
        PressureInputs in;
        in.cpuPercentTotal = 40.0;  // 0.4*25 = 10
        CheckNear(ComputePressureScore(in), 10.0, 1e-9, "pressure/unknowns-are-zero");
    }
}

// ----------------------------------------------------------------- sampler --

void TestSelfStatParsing() {
    // Tricky comm containing ')' and a space: must anchor on the LAST ')'.
    // tokens after comm: state=R(3) ... utime field14=300, stime field15=25.
    const std::string line =
        "1234 (weird ) comm) R 1 2 3 4 5 6 7 8 9 10 300 25 0 0 0 0 20 0";
    kimia::CpuTicks ticks;
    Check(kimia::ParseSelfStat(line, ticks), "stat/parse-tricky-comm");
    Check(ticks.utime == 300 && ticks.stime == 25, "stat/tricky-values");

    Check(!kimia::ParseSelfStat("garbage without parens", ticks), "stat/reject-garbage");
    Check(!kimia::ParseSelfStat("", ticks), "stat/reject-empty");

    // CPU math: delta=150 ticks @100Hz over 1.0s => 150% of one core.
    kimia::CpuTicks prev{100, 50};
    kimia::CpuTicks curr{200, 100};
    CheckNear(kimia::CpuPercentOfOneCore(prev, curr, 1.0, 100.0), 150.0, 1e-9,
              "stat/cpu-percent-math");
    CheckNear(kimia::CpuPercentOfOneCore(prev, curr, 0.0, 100.0), 0.0, 1e-9,
              "stat/cpu-percent-zero-elapsed");
    CheckNear(kimia::CpuPercentOfOneCore(curr, prev, 1.0, 100.0), 0.0, 1e-9,
              "stat/cpu-percent-negative-delta");
}

void TestVmRssParsing() {
    const std::string status = "Name:\tapp\nVmRSS:\t   123456 kB\nVmSize:\t999 kB\n";
    Check(kimia::ParseVmRssKb(status) == 123456, "rss/parse");
    Check(kimia::ParseVmRssKb("Name:\tapp\n") == -1, "rss/absent");
}

void TestFileBackedReadersAndThermalZones() {
    const fs::path root = fs::temp_directory_path() / "kimia_host_test_fixture";
    std::error_code ec;
    fs::remove_all(root, ec);
    fs::create_directories(root / "thermal_zone0", ec);
    fs::create_directories(root / "thermal_zone1", ec);
    fs::create_directories(root / "thermal_zone_bad", ec);
    fs::create_directories(root / "other_dir", ec);

    WriteFile(root / "stat",
              "999 (com.kimia.recorder) S 1 2 3 4 5 6 7 8 9 10 42 8 0 0 0 0 20 0\n");
    WriteFile(root / "status", "Name:\tcom.kimia.recorder\nVmRSS:\t  2048 kB\n");

    WriteFile(root / "thermal_zone0" / "type", "cpu-thermal\n");
    WriteFile(root / "thermal_zone0" / "temp", "42500\n");
    WriteFile(root / "thermal_zone1" / "type", "gpu-thermal\n");
    WriteFile(root / "thermal_zone1" / "temp", "not-a-number\n");  // skipped
    WriteFile(root / "thermal_zone_bad" / "type", "broken\n");     // no temp file: skipped

    kimia::CpuTicks ticks;
    Check(kimia::ReadCpuTicks((root / "stat").string(), ticks), "file/read-stat");
    Check(ticks.utime == 42 && ticks.stime == 8, "file/stat-values");
    Check(!kimia::ReadCpuTicks((root / "missing").string(), ticks), "file/missing-stat");

    Check(kimia::ReadRssKb((root / "status").string()) == 2048, "file/read-rss");
    Check(kimia::ReadRssKb((root / "missing").string()) == -1, "file/missing-rss");

    const auto zones = kimia::ReadThermalZones(root.string());
    Check(zones.size() == 1, "thermal/only-valid-zone-survives");
    if (zones.size() == 1) {
        Check(zones[0].type == "cpu-thermal", "thermal/type");
        CheckNear(zones[0].tempCelsius, 42.5, 1e-9, "thermal/millidegrees-to-celsius");
    }

    Check(kimia::ReadThermalZones((root / "does-not-exist").string()).empty(),
          "thermal/missing-dir-empty");

    fs::remove_all(root, ec);
}

}  // namespace

int main() {
    TestPressureScore();
    TestSelfStatParsing();
    TestVmRssParsing();
    TestFileBackedReadersAndThermalZones();

    std::cout << "\n"
              << (g_checks - g_failures) << "/" << g_checks << " checks passed\n";
    if (g_failures > 0) {
        std::cout << "RESULT: FAIL (" << g_failures << " failures)\n";
        return 1;
    }
    std::cout << "RESULT: PASS\n";
    return 0;
}
