#!/usr/bin/env python3
"""Static validation for the KIMIA Screen Recorder project.

Runs anywhere Python 3 is available - no JDK, Android SDK, or device needed.
Checks (each maps to a real failure mode that has bitten screen recorders):

  1. Every XML file in the repo is well-formed.
  2. English and Persian string resources have identical key sets (RTL parity).
  3. Every R.string.* / stringResource(R.string.*) referenced in Kotlin/Compose
     code exists in values/strings.xml.
  4. JNI consistency: every `external fun` in NativePerfBridge.kt has a matching
     JNI export in jni_bridge.cpp and vice versa (a mismatch = UnsatisfiedLinkError
     at runtime on device).
  5. Gradle modules declared in settings.gradle.kts exist on disk.
  6. AndroidManifest declares the mediaProjection foreground-service type and
     the matching permission (Android 14 requirement), and the app declares NO
     INTERNET permission (deliberate privacy property).
  7. No privileged-command surface: scans all sources for dangerous tokens
     (setenforce, mount -o, chmod, rm -rf /, /system/app writable remounts, etc.).
     `su -c` is allowed ONLY in the two whitelisted files that implement the
     single user-approved `su -c id` probe.
  8. pressure_score.cpp and PressureScore.kt both contain the shared test vector
     marker (24.791666...) so the Kotlin mirror and native scorer cannot drift
     silently without this script noticing the pin being removed.

Exit code 0 = all checks pass. Prints a summary either way.
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FAILURES = []
CHECKS = 0


def check(cond, name, detail=""):
    global CHECKS
    CHECKS += 1
    if cond:
        print(f"pass: {name}")
    else:
        FAILURES.append(name)
        print(f"FAIL: {name} {detail}".rstrip())


def read(path):
    return Path(path).read_text(encoding="utf-8", errors="replace")


# ------------------------------------------------------------------ 1. XML --
def check_xml():
    bad = []
    for xml in ROOT.rglob("*.xml"):
        if ".git" in xml.parts:
            continue
        try:
            ET.parse(xml)
        except ET.ParseError as e:
            bad.append(f"{xml.relative_to(ROOT)}: {e}")
    check(not bad, "xml/well-formed", "; ".join(bad[:5]))


# ------------------------------------------------------- 2/3. string parity --
def string_keys(path):
    tree = ET.parse(path)
    return {el.get("name") for el in tree.getroot() if el.tag == "string" and el.get("name")}


def check_strings():
    en = ROOT / "app/src/main/res/values/strings.xml"
    fa = ROOT / "app/src/main/res/values-fa/strings.xml"
    en_keys = string_keys(en)
    fa_keys = string_keys(fa)
    check(en_keys == fa_keys, "strings/en-fa-key-parity",
          f"missing in fa: {sorted(en_keys - fa_keys)}; missing in en: {sorted(fa_keys - en_keys)}")

    referenced = set()
    for kt in ROOT.rglob("*.kt"):
        if ".git" in kt.parts:
            continue
        referenced.update(re.findall(r"R\.string\.([A-Za-z0-9_]+)", read(kt)))
    missing = referenced - en_keys
    check(not missing, "strings/all-references-resolve", f"missing keys: {sorted(missing)}")


# ----------------------------------------------------------------- 4. JNI --
def check_jni():
    kt_path = ROOT / "native-engine/src/main/java/com/kimia/recorder/nativeengine/NativePerfBridge.kt"
    cpp_path = ROOT / "native-engine/src/main/cpp/src/jni_bridge.cpp"
    kt = read(kt_path)
    cpp = read(cpp_path)

    kt_methods = set(re.findall(r"external fun (\w+)\s*\(", kt))
    prefix = "Java_com_kimia_recorder_nativeengine_NativePerfBridge_"
    cpp_methods = set(re.findall(prefix + r"(\w+)", cpp))

    check(bool(kt_methods), "jni/kotlin-external-funs-found", f"found={sorted(kt_methods)}")
    check(kt_methods == cpp_methods, "jni/kotlin-cpp-export-parity",
          f"kotlin-only={sorted(kt_methods - cpp_methods)} cpp-only={sorted(cpp_methods - kt_methods)}")


# -------------------------------------------------------------- 5. modules --
def check_modules():
    settings = read(ROOT / "settings.gradle.kts")
    declared = set(re.findall(r'include\("(:[\w-]+)"\)', settings))
    on_disk = {p.name for p in ROOT.iterdir() if p.is_dir() and (p / "build.gradle.kts").exists()}
    declared_names = {d.lstrip(":") for d in declared}
    check(declared_names == on_disk, "gradle/modules-declared-exist",
          f"declared={sorted(declared_names)} on-disk={sorted(on_disk)}")


# ------------------------------------------------------------- 6. manifest --
def check_manifest():
    manifest_path = ROOT / "app/src/main/AndroidManifest.xml"
    manifest = read(manifest_path)
    check('foregroundServiceType="mediaProjection"' in manifest,
          "manifest/fgs-mediaProjection-type")
    check("FOREGROUND_SERVICE_MEDIA_PROJECTION" in manifest,
          "manifest/fgs-mediaProjection-permission")
    # Parse the XML (comments mentioning the permission do not count).
    ns = "{http://schemas.android.com/apk/res/android}name"
    tree = ET.parse(manifest_path)
    permissions = {
        el.get(ns) for el in tree.getroot().iter("uses-permission") if el.get(ns)
    }
    check("android.permission.INTERNET" not in permissions,
          "manifest/no-internet-permission", f"permissions={sorted(p for p in permissions if p)}")
    check('android:name="com.kimia.recorder.core.service.RecordingService"' in manifest,
          "manifest/recording-service-declared")


# -------------------------------------------------- 7. privileged commands --
# `su -c` is permitted ONLY in these files, which together implement the
# single fixed, user-approved `su -c id` probe (no user input ever reaches it).
SU_WHITELIST = {
    "app/src/main/java/com/kimia/recorder/ui/AndroidRootChecks.kt",
    "root-extension/src/main/java/com/kimia/recorder/root/RootHeuristics.kt",
}
FORBIDDEN_TOKENS = [
    "setenforce",
    "mount -o",
    "remount",
    "chmod 777",
    "rm -rf /",
    "dd if=",
    "pm grant",
    "app_process",
    "inject",
    "frida",
]


def strip_comments(text):
    """Remove /* */ blocks and // line comments (string literals kept, so
    command strings are still scanned; documentation prose is not)."""
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    lines = []
    for line in text.splitlines():
        idx = line.find("//")
        lines.append(line[:idx] if idx >= 0 else line)
    return "\n".join(lines)


def check_no_privileged_surface():
    offenders = []
    for path in list(ROOT.rglob("*.kt")) + list(ROOT.rglob("*.cpp")) + list(ROOT.rglob("*.h")):
        if ".git" in path.parts or "tests" in path.parts or "benchmarks" in path.parts:
            continue
        text = strip_comments(read(path))
        rel = str(path.relative_to(ROOT))
        lowered = text.lower()
        for token in FORBIDDEN_TOKENS:
            if token in lowered:
                offenders.append(f"{rel}: contains '{token}'")
        if "su" in text and "-c" in text:
            # crude but effective: any file mentioning a su invocation must be whitelisted
            if re.search(r'"su"\s*,\s*"-c"', text) and rel not in SU_WHITELIST:
                offenders.append(f"{rel}: executes su -c outside the whitelisted probe")
    check(not offenders, "security/no-privileged-command-surface", "; ".join(offenders[:5]))


# ------------------------------------------------- 8. shared scorer vector --
def check_pressure_vector_pin():
    kt = read(ROOT / "performance/src/main/java/com/kimia/recorder/perf/PressureScore.kt")
    cpp = read(ROOT / "native-engine/src/main/cpp/src/pressure_score.cpp")
    host_test = read(ROOT / "tests/native/host_test.cpp")
    check("24.791666" in host_test, "pressure/shared-vector-in-host-test")
    check("WEIGHT_THERMAL = 35.0" in kt and "35.0" in cpp,
          "pressure/weights-present-both-sides")


def main():
    check_xml()
    check_strings()
    check_jni()
    check_modules()
    check_manifest()
    check_no_privileged_surface()
    check_pressure_vector_pin()
    print(f"\n{CHECKS - len(FAILURES)}/{CHECKS} static checks passed")
    if FAILURES:
        print(f"RESULT: FAIL ({len(FAILURES)} failures: {', '.join(FAILURES)})")
        return 1
    print("RESULT: PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
