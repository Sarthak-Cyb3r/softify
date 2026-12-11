---
name: uniffi-android-build
description: >-
  Update the UniFFI boundary (sfy-ffi), regenerate Kotlin bindings, and verify
  native builds for Linux Desktop and Android (cargo-ndk + Gradle APK). Use when
  adding or changing SoftifyCore commands, CoreEventListener events, or native build config.
---

# Softify UniFFI & Cross-Platform Build

Keeps the Rust-to-Kotlin bridge small, panic-safe, and buildable in CI without `adb`.

## Boundary Rules

- `sfy-ffi` is the **only** Rust crate Kotlin sees and the **only** composition root wiring concrete providers and platform crates into `sfy-app`.
- Pass small, paginated serializable records over UniFFI; never pass large object graphs.
- Errors cross the boundary as typed enums. Wrap FFI entry points (`catch_unwind`) so a Rust panic becomes an error event, never a process crash.
- Keep Kotlin's `CoreClient` (in `commonMain`) thin: wrap `CoreEventListener` into `StateFlow` / `SharedFlow`.
- Keep Android's `PlaybackService` under ~300 lines with zero business logic.

## Steps

1. Update the `sfy-ffi` API (`SoftifyCore`, `CoreEventListener`, or UniFFI records/enums) and regenerate Kotlin bindings.
2. Verify Rust compilation for host Linux and Android target(s) (`aarch64-linux-android`, etc. via `cargo-ndk` into `jniLibs`).
3. Confirm C++ STL / `libc++_shared.so` packaging if any native C/C++ dependency (e.g., `oboe`, `libopus`) is linked.
4. Run the FFI smoke test (Kotlin calls `SoftifyCore` and receives an event) and verify both Linux Desktop and Android debug APK builds succeed.
