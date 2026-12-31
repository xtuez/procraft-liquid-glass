# UniFFI's Kotlin bindings reach the Rust library through JNA, which finds the bindings' native
# functions and structures by reflection: keep both.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class io.github.artcraftandroid.procraft.core.** { *; }
# the JNI functions the library exports are found by these names
-keep class io.github.artcraftandroid.procraft.canvas.NativeWindows { *; }
-dontwarn java.awt.**

# ONNX Runtime JNI resolves Java classes and methods by exact name (FindClass/GetMethodID)
-keep class ai.onnxruntime.** { *; }
-keep interface ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
