# KIMIA Screen Recorder - release rules.
# Release builds are minified + resource-shrunk (isMinifyEnabled=true) and
# UNSIGNED (sign with your own keystore before installing/distributing).
# The keeps below protect the runtime contracts that renaming would break:

# JNI bridge: class name + native method names are the JNI lookup keys.
-keep class com.kimia.recorder.nativeengine.NativePerfBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Persisted enums: constant NAMES are stored in SharedPreferences (video
# codec, audio mode, resolution preset) and restored via valueOf(name), so
# enum member names must survive obfuscation.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.kimia.recorder.core.model.* { *; }

# Entry points the system instantiates from the manifest (also kept by the
# aapt-generated rules; stated explicitly so the intent survives edits).
-keep class * extends android.app.Service { <init>(...); }
-keep class * extends android.app.Activity { <init>(...); }
