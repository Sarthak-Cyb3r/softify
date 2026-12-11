# Softify Architecture

> Living reference derived from `PLAN.md` Section 3. Keep aligned with actual workspace crates as phases progress.

## 1. High-Level Layers

```text
Compose Multiplatform UI (Kotlin: commonMain / androidMain / desktopMain)
        |  UniFFI (SoftifyCore commands in, CoreEventListener events/snapshots out)
        v
Rust Core (softify_core cdylib via sfy-ffi)
   ├── sfy-app      (command bus, event bus, state projections, ProviderRouter)
   ├── sfy-library  (playlists, queue, history, favorites)
   ├── sfy-quality  (tier-based StreamCandidate selector)
   ├── sfy-audio    (HTTP Range source, Symphonia+Opus decode, rubato, mixer, rtrb -> cpal)
   ├── sfy-dsp      (Effect trait chain, lock-free ArcSwap params)
   ├── sfy-lyrics   (LyricsSource, LRC parser/matcher, cache)
   ├── sfy-import   (PlaylistSource runner, track matcher, resumable state machine)
   └── sfy-ports    (traits: MusicProvider, LyricsSource, PlaylistSource, Store, AudioOutput, PlatformServices)
        ^
        |  wired ONLY in sfy-ffi (composition root)
        ├── Providers: sfy-prov-saavn, sfy-prov-ytmusic, sfy-prov-local, ...
        ├── Importers: sfy-imp-spotify
        ├── Store:     sfy-store (SQLite via rusqlite)
        └── Platform:  sfy-plat-linux (MPRIS/zbus), sfy-plat-android
```

## 2. Hard Boundary Rules (CI-Enforced)

1. `sfy-domain`, `sfy-ports`, `sfy-quality`, `sfy-dsp`, `sfy-lyrics`, `sfy-library`, `sfy-audio`, and `sfy-app` must **never** depend on any concrete provider, importer, store, platform, or UI crate.
2. Only `sfy-ffi` (composition root) wires concrete providers and platform crates into `sfy-app`.
3. Android-specific code never appears in Linux crates and vice versa.
4. Kotlin UI communicates **only** with `sfy-ffi` (`CoreClient` wrapping `SoftifyCore` into `StateFlow`/`SharedFlow`).
5. CI runs a `cargo metadata` boundary check and `cargo-deny` on every push.

## 3. Concurrency & Real-Time Audio Model

- **Async orchestration:** `tokio` runtime for networking, provider resolution, and app bus.
- **Playback engine:** Single actor owning its state, driven via command channel (no shared mutable state).
- **Audio callback:** Strictly real-time safe — **no heap allocations, no locks, no IO**. Drains a wait-free `rtrb` ring buffer.
- **DSP updates:** Rebuilt off the audio thread and swapped via atomics / `ArcSwap`.
- **State flow:** Read-only snapshots pushed over UniFFI callback to Kotlin `StateFlow`.

## 4. UniFFI Surface Design

- Single `SoftifyCore` object (`new(config)`, command methods, `CoreEventListener` callback interface).
- Small, paginated serializable records; no large object graphs.
- Errors cross FFI as typed enums; FFI entry points catch panics and emit error events rather than crashing the process.
