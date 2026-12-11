---
name: dependency-audit
description: >-
  Audit a Rust crate or Kotlin/Gradle library before adding it to Softify.
  Use whenever introducing a new dependency to verify GPL-3.0 license compatibility,
  Android 13+ (minSdk 33) + Linux Desktop support, maintenance health, and to update
  docs/dependencies.md.
---

# Softify Dependency Audit

Follow `PLAN.md` Operating Rules 6 & 7 before adding any new crate or library.

## Gate Criteria

1. **License (GPL-3.0 compatible):**
   - Allowed: `MIT`, `Apache-2.0`, `BSD-2-Clause`, `BSD-3-Clause`, `MPL-2.0`, `ISC`, `Zlib`, dynamic `LGPL`.
   - Rejected: Proprietary, `GPL-2.0-only`, non-commercial/source-available licenses, or unclear licensing.
2. **Platform Support:**
   - Core/audio/DSP/store crates must build on **both** Linux Desktop and **Android 13+ (`minSdk 33` via `cargo-ndk`)**.
   - Platform-specific crates (`zbus` for Linux, AndroidX Media3 for Android) must stay strictly isolated in `sfy-plat-linux` / `sfy-plat-android` / `androidMain`.
3. **Maintenance & Footprint:**
   - Check recent release activity and transitive C/C++ build dependencies (especially NDK/CMake requirements on Android).
   - If a dependency adds a non-trivial license, C toolchain requirement, or changes crate boundaries, write a short proposal (problem, options, recommendation) and ask the Director before adding it.

## Steps

1. Check crate metadata (`cargo search` / `crates.io` / repository `Cargo.toml` & `LICENSE`).
2. Verify target compatibility (e.g., `cargo check` for Linux and Android target triples when workspace exists).
3. Record the approved dependency in [docs/dependencies.md](../../../docs/dependencies.md) (`name`, `version`, `license`, `Android + Linux`, `target crate(s)`, `purpose`, `Status: Active`).
4. Run `cargo deny check` (when configured) and the workspace boundary-check script.
