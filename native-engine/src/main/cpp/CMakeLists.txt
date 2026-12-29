cmake_minimum_required(VERSION 3.22.1)
project(kimia_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# The platform-independent engine core (perf_sampler + pressure_score) is
# shared verbatim with the host test in tests/native/host_test.cpp, which
# builds these exact sources with a host compiler. Only jni_bridge.cpp is
# Android-specific.
add_library(kimia_native SHARED
    src/perf_sampler.cpp
    src/pressure_score.cpp
    src/jni_bridge.cpp
)

target_include_directories(kimia_native PRIVATE include)

target_compile_options(kimia_native PRIVATE
    -O2
    -Wall
    -Wextra
    -fvisibility=hidden
)
# JNI exports must remain visible despite -fvisibility=hidden (they are
# declared with JNIEXPORT, which applies default visibility explicitly).
