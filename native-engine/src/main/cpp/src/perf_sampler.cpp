#include "kimia/perf_sampler.h"

#include <algorithm>
#include <filesystem>
#include <fstream>
#include <sstream>

namespace kimia {
namespace fs = std::filesystem;
namespace {

bool ReadWholeFile(const std::string& path, std::string& out) {
    std::ifstream in(path);
    if (!in) return false;
    std::ostringstream ss;
    ss << in.rdbuf();
    out = ss.str();
    return !out.empty();
}

bool ReadFirstLine(const fs::path& path, std::string& out) {
    std::ifstream in(path);
    if (!in) return false;
    return static_cast<bool>(std::getline(in, out));
}

}  // namespace

bool ParseSelfStat(const std::string& content, CpuTicks& out) {
    const std::string::size_type close = content.rfind(')');
    if (close == std::string::npos || close + 1 >= content.size()) return false;

    std::istringstream rest(content.substr(close + 1));
    std::vector<std::string> tokens;
    std::string tok;
    while (rest >> tok) tokens.push_back(tok);
    if (tokens.size() < 13) return false;

    try {
        const long long utime = std::stoll(tokens[11]);
        const long long stime = std::stoll(tokens[12]);
        out.utime = utime;
        out.stime = stime;
        return true;
    } catch (...) {
        return false;
    }
}

bool ReadCpuTicks(const std::string& path, CpuTicks& out) {
    std::string content;
    return ReadWholeFile(path, content) && ParseSelfStat(content, out);
}

long long ParseVmRssKb(const std::string& content) {
    std::istringstream in(content);
    std::string line;
    while (std::getline(in, line)) {
        if (line.rfind("VmRSS:", 0) != 0) continue;
        std::istringstream rest(line.substr(6));
        long long kb = 0;
        rest >> kb;
        return kb;
    }
    return -1;
}

long long ReadRssKb(const std::string& path) {
    std::string content;
    if (!ReadWholeFile(path, content)) return -1;
    return ParseVmRssKb(content);
}

double CpuPercentOfOneCore(const CpuTicks& prev, const CpuTicks& curr,
                           double elapsedSeconds, double ticksPerSecond) {
    if (elapsedSeconds <= 0.0 || ticksPerSecond <= 0.0) return 0.0;
    const long long delta = (curr.utime + curr.stime) - (prev.utime + prev.stime);
    if (delta < 0) return 0.0;
    return 100.0 * (static_cast<double>(delta) / ticksPerSecond) / elapsedSeconds;
}

std::vector<ThermalZone> ReadThermalZones(const std::string& baseDir) {
    std::vector<ThermalZone> zones;
    std::error_code ec;
    if (!fs::is_directory(baseDir, ec)) return zones;

    std::vector<fs::path> dirs;
    for (const auto& entry : fs::directory_iterator(baseDir, ec)) {
        if (entry.is_directory(ec) &&
            entry.path().filename().string().rfind("thermal_zone", 0) == 0) {
            dirs.push_back(entry.path());
        }
    }
    std::sort(dirs.begin(), dirs.end(),
              [](const fs::path& a, const fs::path& b) { return a < b; });

    for (const auto& dir : dirs) {
        std::string type;
        std::string tempRaw;
        if (!ReadFirstLine(dir / "type", type)) continue;
        if (!ReadFirstLine(dir / "temp", tempRaw)) continue;
        try {
            const double millidegrees = std::stod(tempRaw);
            zones.push_back(ThermalZone{type, millidegrees / 1000.0});
        } catch (...) {
            continue;  // Unreadable/garbage zone: skip, never fail the sample.
        }
    }
    return zones;
}

}  // namespace kimia
