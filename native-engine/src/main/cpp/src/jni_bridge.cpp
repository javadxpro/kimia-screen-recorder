// JNI bridge between Kotlin (NativePerfBridge) and the C++ performance
// engine. Export names follow the standard Java_<package>_<class>_<method>
// convention for the Kotlin object com.kimia.recorder.nativeengine.NativePerfBridge.
// tests/host/validate_static.py verifies every Kotlin `external fun` has a
// matching export here and vice versa - keep the two in sync.

#include <jni.h>
#include <unistd.h>

#include <cstdio>
#include <string>
#include <vector>

#include "kimia/perf_sampler.h"
#include "kimia/pressure_score.h"

namespace {

const char* kProcSelfStat = "/proc/self/stat";
const char* kProcSelfStatus = "/proc/self/status";
const char* kThermalSysfs = "/sys/class/thermal";

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_kimia_recorder_nativeengine_NativePerfBridge_nativeVersion(
    JNIEnv* env, jobject /*thiz*/) {
    const std::string version = "kimia-native/1.0.0 (c++17)";
    return env->NewStringUTF(version.c_str());
}

JNIEXPORT jlongArray JNICALL
Java_com_kimia_recorder_nativeengine_NativePerfBridge_nativeGetCpuTicks(
    JNIEnv* env, jobject /*thiz*/) {
    kimia::CpuTicks ticks;
    jlongArray result = env->NewLongArray(0);
    if (result == nullptr) return nullptr;
    if (!kimia::ReadCpuTicks(kProcSelfStat, ticks)) return result;
    jlong values[2] = {static_cast<jlong>(ticks.utime), static_cast<jlong>(ticks.stime)};
    jlongArray sized = env->NewLongArray(2);
    if (sized != nullptr) {
        env->SetLongArrayRegion(sized, 0, 2, values);
        return sized;
    }
    return result;
}

JNIEXPORT jlong JNICALL
Java_com_kimia_recorder_nativeengine_NativePerfBridge_nativeGetRssKb(
    JNIEnv* /*env*/, jobject /*thiz*/) {
    return static_cast<jlong>(kimia::ReadRssKb(kProcSelfStatus));
}

JNIEXPORT jobjectArray JNICALL
Java_com_kimia_recorder_nativeengine_NativePerfBridge_nativeGetThermalZones(
    JNIEnv* env, jobject /*thiz*/) {
    const std::vector<kimia::ThermalZone> zones = kimia::ReadThermalZones(kThermalSysfs);
    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) return nullptr;
    jobjectArray result =
        env->NewObjectArray(static_cast<jsize>(zones.size()), stringClass, nullptr);
    if (result == nullptr) return nullptr;
    for (std::size_t i = 0; i < zones.size(); ++i) {
        char buf[256];
        std::snprintf(buf, sizeof(buf), "%s=%.3f", zones[i].type.c_str(),
                      zones[i].tempCelsius);
        jstring entry = env->NewStringUTF(buf);
        env->SetObjectArrayElement(result, static_cast<jsize>(i), entry);
        env->DeleteLocalRef(entry);
    }
    return result;
}

JNIEXPORT jdouble JNICALL
Java_com_kimia_recorder_nativeengine_NativePerfBridge_nativeComputePressureScore(
    JNIEnv* /*env*/, jobject /*thiz*/, jdouble cpuPercentTotal, jdouble rssMb,
    jdouble totalMemMb, jint thermalStatus, jdouble encoderLatencyMs,
    jdouble recordingFps, jint targetFps) {
    kimia::PressureInputs in;
    in.cpuPercentTotal = cpuPercentTotal;
    in.rssMb = rssMb;
    in.totalMemMb = totalMemMb;
    in.thermalStatus = thermalStatus;
    in.encoderLatencyMs = encoderLatencyMs;
    in.recordingFps = recordingFps;
    in.targetFps = targetFps;
    return static_cast<jdouble>(kimia::ComputePressureScore(in));
}

JNIEXPORT jlong JNICALL
Java_com_kimia_recorder_nativeengine_NativePerfBridge_nativeClockTicksPerSecond(
    JNIEnv* /*env*/, jobject /*thiz*/) {
    const long ticks = ::sysconf(_SC_CLK_TCK);
    return static_cast<jlong>(ticks > 0 ? ticks : 100);
}

}  // extern "C"
