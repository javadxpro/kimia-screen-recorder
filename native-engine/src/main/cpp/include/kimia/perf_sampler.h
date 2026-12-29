#pragma once

// KIMIA native performance sampler.
//
// Reads Linux/Android kernel counters that are cheap to sample once per
// second and need no permissions beyond what an unprivileged app already has:
//   /proc/self/stat     process CPU ticks (utime + stime)
//   /proc/self/status   VmRSS (resident set size)
//   /sys/class/thermal/thermal_zone*/{type,temp}  (read-only; may be empty
//                                                    on some production builds)
//
// Paths are parameters (with real defaults provided by the JNI layer) so the
// exact production parsing code can be unit-tested on a host machine with
// fixture files. See tests/native/host_test.cpp.

#include <string>
#include <utility>
#include <vector>

namespace kimia {

struct CpuTicks {
    long long utime = 0;
    long long stime = 0;
};

// Parses /proc/self/stat content. The comm field may contain spaces and
// parentheses, so fields are anchored after the LAST ')' in the line:
// following token = field 3 (state), utime (field 14) = index 11 of the
// remainder, stime (field 15) = index 12.
// Returns false on malformed input, leaving `out` untouched.
bool ParseSelfStat(const std::string& content, CpuTicks& out);

// Reads and parses the file at `path`. Returns false if unreadable/malformed.
bool ReadCpuTicks(const std::string& path, CpuTicks& out);

// Parses VmRSS (KiB) from /proc/self/status content. Returns -1 if absent.
long long ParseVmRssKb(const std::string& content);

// Reads VmRSS from the file at `path`. Returns -1 on failure.
long long ReadRssKb(const std::string& path);

// CPU usage as a percentage of ONE core between two readings:
//   100 * (deltaTicks / ticksPerSecond) / elapsedSeconds
// ticksPerSecond = sysconf(_SC_CLK_TCK) on Android/Linux (typically 100).
double CpuPercentOfOneCore(const CpuTicks& prev, const CpuTicks& curr,
                           double elapsedSeconds, double ticksPerSecond);

// One thermal zone: kernel type string (e.g. "cpu-thermal") and temperature
// in degrees Celsius (converted from millidegrees).
struct ThermalZone {
    std::string type;
    double tempCelsius = 0.0;
};

// Enumerates <baseDir>/thermal_zone* (e.g. baseDir="/sys/class/thermal"),
// reading each zone's `type` and `temp` files. Zones that cannot be read are
// skipped. Result is sorted by zone directory name for determinism.
std::vector<ThermalZone> ReadThermalZones(const std::string& baseDir);

}  // namespace kimia
