# Softify (`v5.0.0` Pre-Release)

Free, open-source, ad-free, telemetry-free music streaming client for **Android 13+ (minSdk 33)** and **Linux Desktop**.

> **Status:** `v5.0.0` Pre-Release (Phases 0–3 complete). Core playback, SQLite persistence, and the Compose Multiplatform UI shell are implemented; Lyrics (Phase 4), Spotify/CSV Importer (Phase 5), DSP/Spatial Engine (Phases 6–8), and Local Library/Release Hardening (Phase 9) are upcoming.

---

## Architecture

- **Rust Core (`crates/`):** Business logic, provider routing, quality selection, HTTP Range audio engine (`Symphonia` + `rubato` + `rtrb` + `cpal`), SQLite store (`rusqlite` bundled + FTS5 + WAL + backup recovery), and Linux MPRIS (`zbus`).
- **UniFFI Bridge (`sfy-ffi`):** Panic-safe boundary exposing `SoftifyCore` and `CoreEventListener` to Kotlin.
- **UI (`app/`):** Shared **Compose Multiplatform** UI (`androidMain` + `desktopMain` + `commonMain`) with a minimal Android `PlaybackService` (`MediaSessionCompat`, audio focus, becoming-noisy, `POST_NOTIFICATIONS`).
- **Boundary Enforcement:** CI runs `scripts/check-boundaries.py` (`cargo metadata`) and `cargo-deny` on every push. See [docs/architecture.md](docs/architecture.md).

## Honest Provider & Quality Disclosure

- **Audio Quality Truthfulness:** Softify never fabricates bitrates or upscales audio. Stream badges display the real codec, bitrate, bitrate source (`Declared` / `Measured` / `Unknown`), and whether resampling occurred.
- **JioSaavn (`sfy-prov-saavn`):** Primary provider. Resolves up to **320 kbps AAC** (`.mp4` container — **lossy**, not lossless FLAC/ALAC).
- **YouTube Music (`sfy-prov-ytmusic`):** Fallback provider (`WEB_REMIX` search + `player` + optional user cookie/Piped fallback). Unauthenticated InnerTube `player` requests are frequently gated (`LOGIN_REQUIRED`).
- **No DRM Circumvention:** Softify does not bypass DRM or paywalls.

## Implemented in `v5.0.0` Pre-Release

- Tiered stream quality selector (`sfy-quality`: Lossless > 320 kbps > perceptual codec-efficiency table)
- `ProviderRouter` with parallel search, confident-match filtering, and automatic `JioSaavn -> YouTube Music` fallback
- Recoverable HTTP Range audio engine with `403`/`410` URL refresh, `rubato` resampling, and sample-accurate position tracking
- SQLite user database with FTS5 search, migrations, `VACUUM INTO` backups, and automatic corruption restore
- Playlists, favorites, listening history, and persistent queue/playback settings across relaunch
- Adaptive Mobile & Desktop Compose UI (Home, Search, Library, Playlist Detail, Now Playing, Queue, Settings with **Reduce Effects**, and **Diagnostics**)

## Building & Verification

```bash
# Rust checks & tests
cargo fmt --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
python3 scripts/check-boundaries.py
```

Android Debug APK (`cargo-ndk` + Gradle) and Linux Desktop UberJar artifacts are built automatically by [GitHub Actions](.github/workflows/ci.yml).

## License

Licensed under **GPL-3.0-only**. All workspace dependencies are audited for GPL-3.0 compatibility in [docs/dependencies.md](docs/dependencies.md).
