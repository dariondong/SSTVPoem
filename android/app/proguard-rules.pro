# SSTVPoem release shrinking is currently disabled, but keep the rules correct
# so enabling minification later is safe.

# JNI entry points: native symbols are bound by exact class + method name.
-keep class dev.dariondong.sstvpoem.core.SstvNative {
    *;
}

# FileProvider is referenced from the manifest.
-keep class androidx.core.content.FileProvider { *; }

# Kotlin metadata is not needed at runtime.
-dontwarn kotlin.**
