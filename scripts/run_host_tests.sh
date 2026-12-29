#!/usr/bin/env bash
# Host-side verification that needs no Android SDK / JDK / device:
#   1. Compiles the production C++17 engine core with a host compiler and
#      runs tests/native/host_test.cpp against it.
#   2. Runs static validators (XML well-formedness, EN/FA string parity,
#      JNI export <-> Kotlin external-fun consistency, module layout,
#      forbidden privileged-command scan).
#
# The Kotlin modules (:performance, :root-extension) are exercised by
# `gradlew :performance:test :root-extension:test` on a machine with a JDK,
# and on GitHub Actions (see .github/workflows/build.yml).
set -u

cd "$(dirname "$0")/.."
ROOT="$(pwd)"
CXX="${CXX:-c++}"
OUT="${TMPDIR:-/tmp}/kimia_host_test"

fail=0

echo "== [1/2] Native C++ engine host test =="
if ! command -v "$CXX" >/dev/null 2>&1; then
    echo "FAIL: no C++ compiler found (set CXX)."
    fail=1
else
    if "$CXX" -std=c++17 -O2 -Wall -Wextra \
        -I "$ROOT/native-engine/src/main/cpp/include" \
        "$ROOT/native-engine/src/main/cpp/src/perf_sampler.cpp" \
        "$ROOT/native-engine/src/main/cpp/src/pressure_score.cpp" \
        "$ROOT/tests/native/host_test.cpp" \
        -o "$OUT"; then
        "$OUT" || fail=1
    else
        echo "FAIL: native engine compilation failed"
        fail=1
    fi
fi

echo
echo "== [2/2] Static project validation =="
if command -v python3 >/dev/null 2>&1; then
    python3 "$ROOT/tests/host/validate_static.py" || fail=1
else
    echo "FAIL: python3 not found"
    fail=1
fi

echo
if [ "$fail" -ne 0 ]; then
    echo "HOST TESTS: FAIL"
    exit 1
fi
echo "HOST TESTS: PASS"
