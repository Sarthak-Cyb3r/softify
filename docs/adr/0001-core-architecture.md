# ADR-0001: Core Architecture & Stack

- **Status:** Accepted
- **Date:** 2026-12-09
- **Deciders:** Sarthak (Director), Claude (Product Direction)

## Context

Softify targets Android 13+ (minSdk 33) and Linux Desktop under GPL-3.0 with high audio fidelity, strict provider isolation, and a single shared UI codebase.

## Options Considered

1. **Rust core + UniFFI + Compose Multiplatform** — shared business logic, audio/DSP, SQLite, and providers in Rust; shared Kotlin UI for Android & Desktop.
2. **Kotlin Multiplatform core + platform audio** — duplicates audio/DSP and native decoding logic across platforms.

## Decision

Use **Rust** (`softify_core` via `sfy-ffi` + UniFFI) for all business logic, providers, audio engine, DSP, lyrics, persistence, and import; use **Compose Multiplatform** (Kotlin) for the shared UI, with minimal platform shells (Android `PlaybackService` < 300 lines; Linux MPRIS via `zbus`).

## Consequences

- Strict crate boundary rules enforced in CI (`cargo metadata` + `cargo-deny`).
- Android builds require `cargo-ndk` in CI; debugging relies on an in-app Diagnostics screen because `adb` is unavailable.
- All dependencies must be GPL-3.0 compatible and support both Android 13+ and Linux Desktop.
