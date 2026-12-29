# KIMIA Screen Recorder - release rules.
# Minification is currently disabled in build.gradle.kts (isMinifyEnabled=false)
# because the native JNI names and reflection-free design do not need it yet;
# these rules are ready for when it is enabled.
-keep class com.kimia.recorder.nativeengine.NativePerfBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
