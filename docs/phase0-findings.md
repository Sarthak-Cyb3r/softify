# Phase 0 Findings (`spikes/`)

> Gate deliverable for Phase 0 (`PLAN.md` Section 11).
> Fill each section only with observed measurements and command outputs. Mark any unverified external detail `[VERIFY]`.

## Summary & Plan Change Recommendations

*(To be completed after S1–S6.)*

---

## S1: Audio Pipeline (`Range-HTTP -> Symphonia + Opus -> cpal`)

- **Linux Desktop result (headless decode):** `spikes/s1-audio` built with `--no-default-features` and decoded `10.01s` (`441,344` frames, `44100 Hz`, stereo AAC in MP4 `CodecType(4100)`) from a live JioSaavn `_320.mp4` URL over `HttpRangeSource` + `rtrb` in `2915 ms` (`probe_ms=1010`).
- **Linux `cpal` output:** `alsa-lib-devel` (`alsa.pc`) is not installed on the local Fedora host (`sudo: no`); `cpal-out` is enabled by default in `spikes/s1-audio/Cargo.toml` and verified in CI (`S6`).
- **Android 13+ result:** Pending CI APK + device test (`[VERIFY]`).
- **Opus support:** Deferred `libopus` C binding in S1 spike due to missing local `opus-devel` / `cmake`; will verify Android NDK build in CI before Phase 2.

---

## S2: UniFFI Bridge (`Rust -> Compose Multiplatform`)

- **Rust crate (`spikes/s2-bridge/rust`):** `SoftifySpike` + `SpikeListener` callback interface (`uniffi 0.28`), plus `uniffi-bindgen` binary.
- **Compose Multiplatform (`spikes/s2-bridge/composeApp`):** `DesktopBridge` (`desktopMain`) + `AndroidBridge` (`androidMain`) wrapping `CoreEventListener` into `StateFlow`.
- **CI build (`S6`):** Generates Kotlin bindings, bundles `libsoftify_spike.so` (`linux-x86-64` and Android `arm64-v8a`/`x86_64` via `cargo-ndk`).

---

## S3: JioSaavn Resolver (20-Track Corpus)

- **Spike:** [spikes/s3-saavn](file:///home/sarthak/Desktop/Projects/Softify/spikes/s3-saavn/src/main.rs)
- **Endpoint / Access method:** `GET https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0` + DES-ECB (`38346591`) decryption of `encrypted_media_url`
- **Corpus summary:** `20 / 20` found (`100%`), `20 / 20` returned `"320kbps": "true"` and served `HTTP 206 Partial Content` on `_320.mp4` (`Range: bytes=0-65535`), `17 / 20` within ±5s of estimated corpus duration, **median TTFA: `250 ms`** (range `163–538 ms`)
- **Codec / Container reality:** `Content-Type: audio/mp4` (320 kbps **AAC** in MP4 container — **not** lossless FLAC/ALAC).
- **Expiry:** No `Cache-Control` header observed on CDN `206` responses; URLs are direct CDN paths.

---

## S4: YouTube Music Resolver (20-Track Corpus)

- **Spike:** [spikes/s4-ytmusic](file:///home/sarthak/Desktop/Projects/Softify/spikes/s4-ytmusic/src/main.rs)
- **Endpoint / Access method:** `POST https://music.youtube.com/youtubei/v1/search` (`WEB_REMIX`) + `POST https://music.youtube.com/youtubei/v1/player`
- **Corpus summary:**
  - **Search (`WEB_REMIX`):** `20 / 20` found (`100%`), though 2 tracks returned alternate versions (`Pasoori Nu`, `Tera Ban Jaunga Reprise`) — confirming `PLAN.md` Section 4.2's strict confident-match filtering is essential.
  - **Stream resolution (unauthenticated `ANDROID_VR`):** `1 / 20` (`Hotel California`, `audio/webm ~165kbps`, HTTP `206`, TTFA `1750 ms`); `19 / 20` returned `LOGIN_REQUIRED`.
  - **Stream resolution (unauthenticated `IOS`):** `0 / 20` (`NONE(UNKNOWN)`).
- **Risk & Recommendation:** Unauthenticated InnerTube `player` is heavily gated (`LOGIN_REQUIRED` / PO-token / signature deciphering). JioSaavn (`20/20` at `250 ms` median TTFA) is confirmed as the reliable primary provider; YouTube Music fallback requires either user-supplied auth/cookies or a documented `WEB_REMIX` + PO-token/signature strategy `[VERIFY]`.

---

## S5: Compose UI Performance

- **Target:** 500-tile artwork list, blurred album-art backdrop (`Modifier.blur(48.dp)`), animated lyric line with shine sweep, and live FPS / jank (`>20ms` frame) overlay in [App.kt](file:///home/sarthak/Desktop/Projects/Softify/spikes/s2-bridge/composeApp/src/commonMain/kotlin/com/softify/spike/App.kt).
- **Linux Desktop FPS / jank:** Pending CI/local jar run (`gradle` not installed locally).
- **Mid-range Android FPS / jank:** Pending Director test of CI Debug APK (`softify-phase0-spike-apk`).
- **Motion budget recommendations:** Keep `Modifier.blur(...)` confined to the player backdrop and wire the Settings "Reduce effects" toggle in Phase 3.

---

## S6: CI Artifacts (GitHub Actions)

- **Workflow path:** [.github/workflows/phase0.yml](file:///home/sarthak/Desktop/Projects/Softify/.github/workflows/phase0.yml)
- **Linux build artifact:** `softify-phase0-spike-desktop` (Compose Desktop UberJar with bundled `libsoftify_spike.so`) + `rust-spikes-linux` job (`s1-audio`, `s3-saavn`, `s4-ytmusic`, `s2-bridge/rust`).
- **Installable Debug APK artifact:** `softify-phase0-spike-apk` (`assembleDebug` with `cargo-ndk` `arm64-v8a` + `x86_64` `.so`s).
