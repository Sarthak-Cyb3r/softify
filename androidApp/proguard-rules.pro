# Keep JNI bridge methods called from Rust libsoftify_native.so
-keep class com.softify.shared.engine.SoftifyRustBridge { *; }
-keepclassmembers class com.softify.shared.engine.SoftifyRustBridge {
    native <methods>;
}
