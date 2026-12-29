<div align="center">

<img src="assets/logo/logo.png" alt="Softify Logo" width="120" height="120" />

# Softify (`v5.0.0-pre.1`)

**Ad-free, paywall-free, open-source music streaming client built with Flutter, Clean Architecture, and a native Rust helper engine (`native_core`).**

[![Flutter](https://img.shields.io/badge/Flutter-3.19%2B-02569B?style=for-the-badge&logo=flutter&logoColor=white)](https://flutter.dev)
[![Rust](https://img.shields.io/badge/Rust-native__core-DEA584?style=for-the-badge&logo=rust&logoColor=black)](native_core/)
[![Release](https://img.shields.io/badge/Pre--Release-v5.0.0--pre.1-orange?style=for-the-badge)](https://github.com/Sarthak-Cyb3r/softify/releases/tag/v5.0.0-pre.1)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg?style=for-the-badge)](LICENSE)

</div>

---

> [!NOTE]
> **Pre-Release (`v5.0.0-pre.1`)**: Softify v5 is currently published as a **pre-release** built on the clean Flutter + Rust foundation. Expect rapid iteration.

---

## Linux Installation (One-Line)

Run this command in your terminal to automatically fetch the latest Softify release (including pre-releases), install it, and set up desktop integration:

```bash
curl -fsSL https://raw.githubusercontent.com/Sarthak-Cyb3r/softify/main/install.sh | bash
```

### Installer Options
```bash
# Pin a specific version
curl -fsSL https://raw.githubusercontent.com/Sarthak-Cyb3r/softify/main/install.sh | SOFTIFY_VERSION=v5.0.0-pre.1 bash

# Build locally from source (low-RAM safe)
./install.sh --build

# System-wide install (/opt/softify + /usr/local/bin)
./install.sh --system

# Uninstall cleanly
./install.sh --uninstall
```

---

## Project Structure

```text
softify/
├── lib/                    # Flutter Clean Architecture app
│   ├── core/               # Native FFI bridge & core utilities
│   ├── domain/             # Entities & port interfaces
│   ├── data/               # Drift SQLite DB, lyrics, resolvers, recommendations, updater
│   ├── features/           # Podcasts, QoL, YouTube features
│   ├── presentation/       # UI screens, players, widgets, themes
│   └── services/           # App-level services
├── native_core/            # Native Rust crate (libsoftify_native.so)
├── android/                # Android project
├── linux/                  # Linux desktop runner (CMake + GTK3)
├── ios/                    # iOS runner
├── assets/                 # Logos, fonts, static assets
├── test/                   # Automated unit & widget tests
├── install.sh              # One-line Linux installer (supports pre-releases)
└── .github/workflows/      # CI, Linux, Android, and iOS build workflows
```

---

## Credits & Acknowledgments

- **[Mochy Music](https://github.com/realidkroo/Mochy-Music)** (`GPL-3.0`) — Crossmix transition math, 8-comb/4-allpass stereo Freeverb, constant-power 8D panner, 5 ms lookahead bass-hold peak limiter, and modular architecture reference ([wiki](https://mochy.fun/wiki/#devs)).
- **[mochy-deepmix](https://github.com/realidkroo/mochy-deepmix)** (`GPL-3.0`) — On-demand INT8 ONNX beat/bar/vocal analysis using **Beat This!** (CPJKU, `MIT`) and **Open-Unmix UMX-HQ** (Inria, `MIT`).
- **[mochy-innertube](https://github.com/realidkroo/mochy-innertube)** & **[mochypck](https://github.com/realidkroo/mochypck)** (`GPL-3.0`) — 2026 InnerTube client matrix, `AdaptiveClientHealth` circuit breaker, and multi-signal `TrackMatcher`.
- **[Vivi-music](https://github.com/vivizzz007/vivi-music)** — Original base app foundation.
- **[Metrolist](https://github.com/MetrolistGroup/Metrolist)** — Base framework inspiration.
- **[ArchiveTune](https://github.com/rukamori/ArchiveTune)** — Design and UI inspiration.
- **[Monochrome](https://github.com/monochrome-music/monochrome)** ([website](https://monochrome.st/)) — FLAC streaming reference.
- **[AutoEq](https://autoeq.app/)** — Equalizer measurement & target database.
- **[InnerTubeX](https://github.com/MetrolistGroup/innertubex)** — YouTube stream extraction reference.
- **[Kurl](https://github.com/johnshields/kurl)** — Music link resolver reference.
- **[Redomi](https://github.com/acszo/Redomi)** — Cross-service track matching reference.

### Lyrics Ecosystem
- **[SimpMusic](https://github.com/maxrave-dev/SimpMusic)** · **[LRCLib](https://github.com/tranxuanthang/lrclib)** ([lrclib.net](https://lrclib.net/)) · **[lrc.red](https://lrc.red/)** · **[LyricsPlus](https://github.com/ibratabian17/LyricsPlus)** · **[Better Lyrics API](https://github.com/better-lyrics/api)** · **[Unison Lyrics](https://github.com/better-lyrics/unison)**

---

## License

Licensed under **GPL-3.0-only**. See [LICENSE](LICENSE).
