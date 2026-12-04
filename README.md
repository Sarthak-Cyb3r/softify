<div align="center">

<img src="assets/logo/logo.png" alt="Softify Logo" width="128" height="128" />

# Softify

**An ad-free music streaming and local audio platform built with a Native Rust Engine, Kotlin Multiplatform + Material 3 UI, a React Web Client, and a Pure-Rust Axum Fleet Server.**

[![Rust](https://img.shields.io/badge/Rust-Engine%20%2B%20Axum-000000?style=for-the-badge&logo=rust&logoColor=white)](rust/Cargo.toml)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-2.5.0%20KMP-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Compose Multiplatform](https://img.shields.io/badge/Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](composeApp/src/commonMain/kotlin/com/softify/app/App.kt)
[![Web](https://img.shields.io/badge/Web-React%2019%20%2B%20Vite-61DAFB?style=for-the-badge&logo=react&logoColor=black)](web/package.json)
[![Platforms](https://img.shields.io/badge/Platforms-Android%20%7C%20Linux%20Desktop%20%7C%20Web-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#-architecture)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg?style=for-the-badge)](LICENSE)
[![Code of Conduct](https://img.shields.io/badge/Contributor%20Covenant-2.1-4baaaa.svg?style=for-the-badge)](CODE_OF_CONDUCT.md)

</div>

---

> [!IMPORTANT]
> **This project is built for educational purposes and personal use. It is not affiliated with, endorsed by, or connected to Spotify, YouTube, or JioSaavn. No copyrighted content is hosted on this repository.**

---

## Overview

Softify has migrated away from Flutter/Dart to a multi-platform architecture centered around shared Rust native libraries, Kotlin Multiplatform business logic, Compose Material 3 apps, a React web player, and a Rust fleet controller:

- **Native Rust Core (`rust/`)**: `softify_native` (`cdylib` + `staticlib` + `rlib`) providing JNI bindings (`Java_com_softify_shared_engine_SoftifyRustBridge_*`) for DES-ECB media URL decryption, 10-band RBJ biquad DSP & EBU R128 loudness limiting, `quick-xml` TTML + LRC lyrics parsing, search normalization/intent routing/reranking, logistic regression recommendations & MMR diversity, M3U8 playlist round-tripping, and Rayon-parallel local directory audio scanning.
- **KMP Shared Runtime (`shared/`)**: Kotlin Multiplatform (`desktop` JVM + Android library) layer backed by SQLDelight (`SoftifyDatabase.sq`), Ktor HTTP clients (`SaavnStreamResolver`, `PipedStreamResolver`, `HybridStreamResolver`, `CompositeLyricsProvider`, `SpotifyImporter`, `SoftifyConnectClient`, `GithubUpdateChecker`), `AudioPlayerEngine` (`mpv` JSON IPC on Linux Desktop; Media3 ExoPlayer on Android), and reactive `SoftifyAppController` state management.
- **Material 3 UI (`composeApp/` & `androidApp/`)**: Compose Multiplatform adaptive shell (`NavigationBar`, `NavigationRail`, `PermanentNavigationDrawer`) with `HomeScreen`, `SearchScreen`, `LibraryScreen`, `EqualizerScreen`, `NowPlayingPane`, and `SettingsScreen`, Flaticon icon assets, plus `androidApp` (`MainActivity`, `SoftifyMediaService` `MediaSessionService`, and per-ABI `jniLibs`).
- **Web Player (`web/`)**: React 19 + TypeScript + Vite + `shadcn/ui` + `react-useanimations` + Material 3 CSS tokens with a live Web Audio API 10-band `BiquadFilterNode` equalizer, local file playback, iTunes search previews, and LRCLIB synced lyrics.
- **Device Control Server (`server/`)**: Pure-Rust Axum server (`server/rust/app` + `server/rust/resolver-rs`) alongside `server/server.js` and `server/resolver.js` for device telemetry, heartbeats, remote commands, and admin fleet management.

---

## Architecture

```text
softify/
├── rust/                # Core native engine (softify_native crate + JNI bridge)
├── shared/              # Kotlin Multiplatform shared domain, SQLDelight DB, Ktor clients, audio engines
├── composeApp/          # Compose Multiplatform Material 3 UI + Flaticon drawable resources
├── androidApp/          # Android application module (AGP 9.1.1, Media3, MainActivity, jniLibs)
├── web/                 # React 19 + TypeScript + Vite + shadcn/ui Web Audio SPA
├── server/              # Fleet control backend (Node.js/Express + Pure-Rust Axum port in server/rust/)
└── .github/workflows/   # CI verification, Linux desktop release, and Android APK release builds
```

---

## Linux Quick Install & Update

Install or update **Softify** on Linux (`x86_64`) with a single command:

```bash
# Install
curl -fsSL https://raw.githubusercontent.com/Sarthak-Cyb3r/softify/main/install.sh | bash

# Update existing installation
curl -fsSL https://raw.githubusercontent.com/Sarthak-Cyb3r/softify/main/install.sh | bash -s -- --update
```

> [!NOTE]
> `v5.0.0` is currently published as a **Pre-Release** (`v5.0.0`). In-app GitHub updates track stable `/releases/latest` only and ignore pre-releases.

---

## Building & Running

### Prerequisites
- **Rust** (stable toolchain with `rustfmt`, `clippy`, and for Android releases: `cargo-ndk` + targets `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`)
- **JDK 21+** (or JDK 17+) & **Gradle 9.3.1** (or Android SDK 36 + NDK 28 for APK builds)
- **Node.js 22+** & **npm** (for `web/` and Node server reference)
- **mpv** (for Linux Desktop audio playback via Unix-socket IPC)

### 1. Rust Native Core (`rust/`)
```bash
cd rust
cargo fmt --check
cargo clippy -- -D warnings
cargo test
cargo build --release
```
This builds `rust/target/release/libsoftify_native.so` used by Desktop KMP tests and runtime.

### 2. KMP Desktop App & Tests (`shared/` & `composeApp/`)
Ensure `libsoftify_native.so` is compiled first (step 1), then run:
```bash
./gradlew :shared:desktopTest :composeApp:compileKotlinDesktop
```
To package the Linux Desktop distributable:
```bash
./gradlew :composeApp:createDistributable
```

### 3. Android Release APK (`androidApp/`)
Requires Android SDK (`ANDROID_HOME`) and Android NDK (`ANDROID_NDK_HOME`):
```bash
cd rust
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ../androidApp/src/main/jniLibs build --release
cd ..
./gradlew :androidApp:assembleRelease
```
Automated signed/debug APK builds are configured in [android_release.yml](.github/workflows/android_release.yml) (triggered on `v*` tag pushes or manual `workflow_dispatch`).

### 4. Web Client (`web/`)
```bash
cd web
npm ci
npm run typecheck
npm run build
npm run dev
```
See [web/README.md](web/README.md) for details.

### 5. Fleet Backend (`server/`)
Run tests and lint the Pure-Rust Axum backend:
```bash
cargo test --manifest-path server/rust/resolver-rs/Cargo.toml
cargo test --manifest-path server/rust/app/Cargo.toml
cargo clippy --manifest-path server/rust/app/Cargo.toml -- -D warnings
```
See [server/README.md](server/README.md) for running either the Rust server or `node server.js`.

---

## CI/CD Workflows

- [ci.yml](.github/workflows/ci.yml) — Runs on pushes/PRs to `main` and `workflow_dispatch`: verifies Rust core (`fmt`, `clippy`, `cargo test`), pure-Rust server crates, KMP Desktop tests + compilation, and `web/` TypeScript/Vite build.
- [android_release.yml](.github/workflows/android_release.yml) — Cross-compiles `rust/` with `cargo-ndk` (`arm64-v8a`, `armeabi-v7a`, `x86_64`), builds `:androidApp:assembleRelease`, verifies signing, generates `SHA256SUMS.txt`, and uploads/releases `Softify-<ref>-Android.apk`.
- [linux_release.yml](.github/workflows/linux_release.yml) — Builds `libsoftify_native.so`, runs `:shared:desktopTest` and `:composeApp:createDistributable`, and packages `Softify-Linux-x64.tar.gz`.

---

## Release History & Governance

- Full historical notes and migration updates are tracked in [CHANGELOG.md](CHANGELOG.md).
- Licensed under [GNU General Public License v3.0 (GPL-3.0)](LICENSE).
- Community standards follow the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md).
