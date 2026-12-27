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

- **[Mochy Music](https://github.com/realidkroo/Mochy-Music)** (`GPL-3.0`) — DSP & Crossmix architecture adapted for Softify's Audio Lab:
  - Crossmix equal-power transition math, overlap headroom protection (`1 / √(a² + b²)`), and vocal-yield curve design.
  - 8-comb / 4-allpass Freeverb room reverb with 12 ms pre-delay and 180 Hz bass low-cut.
  - Constant-power equal-power 8D orbital panning (`cos/sin`).
  - 5 ms lookahead peak limiter with 25 ms bass-cycle hold, 150 ms release, and -1 dB soft knee.

---

## License

Licensed under **GPL-3.0-only**. See [LICENSE](LICENSE).
