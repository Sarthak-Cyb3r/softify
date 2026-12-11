# Softify Dependency Ledger

> Required by `PLAN.md` Operating Rule 7.
> Every crate or library must be **GPL-3.0 compatible** (MIT, Apache-2.0, BSD, MPL-2.0, LGPL-dynamic OK; proprietary NOT OK), actively maintained, and support **Android 13+ (minSdk 33)** and **Linux Desktop**.
>
> **Status legend:** `Proposed` (from `PLAN.md`, not yet added) · `Active` (in `Cargo.toml` / Gradle) · `Rejected`

## Rust Crates (Core & Workspace)

| Crate | Version | License | Android + Linux | Target Crate(s) | Purpose | Status |
|---|---|---|---|---|---|---|
| `tokio` | `1` | MIT | Yes | `sfy-app`, `sfy-audio`, `sfy-ffi`, `sfy-testkit` | Async runtime for networking and orchestration | Active |
| `uniffi` | `0.28` | MPL-2.0 | Yes | `sfy-ffi` | Rust-to-Kotlin FFI bindings & callback interface | Active |
| `rtrb` | `0.3` | MIT / Apache-2.0 | Yes | `sfy-audio` | Wait-free SPSC ring buffer for real-time audio callback | Active |
| `arc-swap` | `[VERIFY]` | MIT / Apache-2.0 | Yes | `sfy-audio`, `sfy-dsp` | Lock-free atomic swaps for DSP chain/params | Proposed |
| `symphonia` | `0.5` | MPL-2.0 | Yes | `sfy-audio` | Demuxing and decoding (MP3, AAC, FLAC, Vorbis, WAV) | Active |
| `rubato` | `0.16` | MIT | Yes | `sfy-audio` | High-quality audio resampling | Active |
| `cpal` | `0.15` (feature `cpal-out`) | Apache-2.0 | Yes (Oboe / ALSA / PipeWire) | `sfy-audio` | Cross-platform audio output backend | Active |
| `reqwest` | `0.12` (`rustls-tls`) | MIT / Apache-2.0 | Yes | `sfy-audio`, `sfy-prov-*` | Async & blocking HTTP Range/API client | Active |
| `des` / `ecb` / `cipher` / `base64` | `0.8` / `0.1` / `0.4` / `0.22` | MIT / Apache-2.0 | Yes | `sfy-prov-saavn` | DES-ECB decryption for JioSaavn media URLs | Active |
| `rusqlite` | `0.32` (bundled + FTS5) | MIT | Yes | `sfy-store` | Embedded SQLite database with WAL & FTS5 | Active |
| `serde` / `serde_json` | `1.0` | MIT / Apache-2.0 | Yes | Workspace | Serialization for domain types, APIs & DB JSON columns | Active |
| `thiserror` | `2.0` | MIT / Apache-2.0 | Yes | `sfy-domain`, `sfy-audio`, `sfy-ffi` | Typed error enums | Active |
| `async-trait` | `0.1` | MIT / Apache-2.0 | Yes | `sfy-ports`, `sfy-prov-*`, `sfy-testkit` | Async trait support for provider/lyrics/importer ports | Active |
| `tracing` | `0.1` | MIT | Yes | `sfy-store`, `sfy-app`, `sfy-audio` | Structured diagnostics logging | Active |
| `zbus` | `4` | MIT | Linux only | `sfy-plat-linux` | D-Bus / MPRIS2 media controls on Linux | Active |
| `ebur128` | `[VERIFY]` | MIT | Yes | `sfy-dsp` | Loudness normalization / ReplayGain | Proposed |
| `ed25519-dalek` | `[VERIFY]` | BSD-3-Clause | Yes | `sfy-app` | Verify signed remote provider config (Phase 9) | Proposed |

## Kotlin / Compose Multiplatform Libraries

| Library | Version | License | Android + Linux | Purpose | Status |
|---|---|---|---|---|---|
| Compose Multiplatform | `[VERIFY]` | Apache-2.0 | Yes (Android + JVM Desktop) | Shared declarative UI | Proposed |
| AndroidX Media3 (`media3-session`) | `[VERIFY]` | Apache-2.0 | Android only | `MediaSession` & `PlaybackService` | Proposed |

## Tooling & CI

| Tool | License | Purpose | Status |
|---|---|---|---|
| `cargo-ndk` | MIT / Apache-2.0 | Build Android `.so` targets into `jniLibs` | Proposed |
| `cargo-deny` | MIT / Apache-2.0 | License & security advisory enforcement in CI | Proposed |
| `cargo-about` | MIT / Apache-2.0 | Third-party license attribution bundle (Phase 9) | Proposed |
