# SOFTIFY: plan.md

> Builder brief for Antigravity (Gemini 4 Hydrogen, Medium effort).
> Read this whole file before doing anything. Re-read the "Operating Rules" at the start of every session.

---

## 0. Operating Rules (mandatory)

1. **One phase per session.** Never start the next phase until the current phase's gate is passed and the human (Sarthak, Director) has approved.
2. **Small steps.** Work in tasks of roughly 1 to 3 files. After each task: build, run tests, fix, then move on. No giant code dumps.
3. **Never claim something works without running it.** Report real command output (pass/fail counts), not expectations.
4. **No placeholders presented as features.** If something is stubbed, mark it `// STUB` in code, list it in the report under "Not done", and never show it in the UI as working.
5. **No fake data in quality reporting.** The UI may only show bitrate/codec/sample rate that came from the actual stream (see Section 5).
6. **Ask before big decisions.** A new dependency with a non-trivial license, a change to crate boundaries, or a change to scope needs a short written proposal (problem, options, recommendation) and human approval.
7. **Dependency policy.** Before adding any crate or library: check license (must be GPL-3.0 compatible: MIT, Apache-2.0, BSD, MPL-2.0, LGPL-dynamic OK; proprietary NOT OK), maintenance (recent releases), and Android + Linux support. Record it in `docs/dependencies.md` (name, version, license, why needed).
8. **If you are unsure a fact is current** (an API shape, an endpoint, a crate's status), mark it `[VERIFY]` in your report and check it with a small test or by reading the source. Do not invent.
9. **The human cannot use adb.** Therefore every phase must keep (a) a GitHub Actions workflow that builds a installable APK and the Linux build, and (b) an in-app **Diagnostics screen** that shows the live log, provider results, stream details, and last errors. Debugging relies on this.
10. **Every phase ends with the Report** (Section 12 format) and a **manual test checklist** for the human to run on a physical Android phone and on Linux.

---

## 1. Project Identity

| | |
|---|---|
| Name | **Softify** |
| What | Free, open-source, ad-free, cross-platform music streaming client |
| License | **GPL-3.0** (all dependencies must be compatible) |
| Platforms | **Android 13+ (minSdk 33)** and **Linux desktop**. No iOS, no Windows, no macOS. |
| Core language | **Rust** (all business logic, providers, audio engine, DSP, lyrics, persistence, import) |
| UI | **Compose Multiplatform** (Kotlin): one shared UI codebase for Android and Linux Desktop (JVM) |
| Bridge | **UniFFI** (Rust to Kotlin). Keep the bridge surface small and stable. |
| Privacy | No telemetry, no tracking, no analytics. No backend required. |
| Pricing | Free forever. No paywalls. |

Roles: Claude = CEO/Prompter (product direction), Sarthak = Director, **Antigravity = Builder (you)**.
You may challenge requirements when there is a technically better option, but do not silently change the product vision.

---

## 2. Product Priorities (in order)

1. Reliable playback (no crashes, no stalls, no wrong songs).
2. Audio quality honesty and fidelity (Section 5).
3. Modularity: providers, DSP effects, lyrics sources, and UI must each be replaceable without touching unrelated code.
4. Performance and battery.
5. A polished, modern UI (Section 9).
6. Secondary features.

---

## 3. Architecture

### 3.1 Layers

```
Compose Multiplatform UI (Kotlin)          <- shared: Android + Linux Desktop
        |  UniFFI (commands in, events/state out)
Rust core  (softify_core cdylib)
   app layer (command bus, event bus, state projections)
   library / queue / history | lyrics | import | quality | audio engine + DSP
   ports (traits)  <--  providers (saavn, ytmusic, local), importers (spotify), store (sqlite)
        |
Platform shells
   Android: Kotlin PlaybackService (foreground service, MediaSession, notification, audio focus)
   Linux:   MPRIS (Rust, zbus), media keys, XDG paths
```

### 3.2 Rust workspace (proposed; you may refine, but justify changes)

```
softify/
  crates/
    sfy-domain/        pure types: Track, Album, Artist, Quality, StreamCandidate, IDs, errors. No IO.
    sfy-ports/         traits: MusicProvider, LyricsSource, PlaylistSource, Store, AudioOutput, PlatformServices
    sfy-quality/       stream selection policy (pure, heavily tested)
    sfy-audio/         playback engine: HTTP source, decode, mixer, gapless/crossfade, output
    sfy-dsp/           Effect trait + effects
    sfy-lyrics/        sources, LRC parser, matcher, cache orchestration
    sfy-store/         SQLite implementation + migrations
    sfy-library/       playlists, queue, history, favorites
    sfy-import/        PlaylistSource runner, track matcher, resumable job state machine
    sfy-app/           command bus, event bus, state projections, ProviderRouter
    sfy-ffi/           UniFFI surface (the ONLY crate Kotlin sees)
    providers/ sfy-prov-saavn, sfy-prov-ytmusic, sfy-prov-local
    importers/ sfy-imp-spotify
    platform/  sfy-plat-linux (MPRIS etc.), sfy-plat-android (small JNI helpers if needed)
    testing/   sfy-testkit (fake provider, fake output, provider contract suite)
  app/                 Kotlin Gradle project (Compose Multiplatform: androidMain, desktopMain, commonMain)
  docs/                adr/, dependencies.md, provider-matrix.md, architecture.md
  .github/workflows/
```

### 3.3 Hard boundary rules (enforce in CI)

- `sfy-domain`, `sfy-ports`, `sfy-quality`, `sfy-dsp`, `sfy-lyrics`, `sfy-library`, `sfy-audio`, `sfy-app` must **not** depend on any concrete provider, platform, or UI crate.
- Only `sfy-ffi` (composition root) wires concrete providers and platform crates into `sfy-app`.
- Android-specific code never appears in Linux crates and vice versa.
- The Kotlin UI never talks to providers, the DB, or the audio engine directly. It only calls `sfy-ffi`.
- Add a CI script that fails when a forbidden dependency edge appears (use `cargo metadata` + a small check, plus `cargo-deny` for licenses and advisories).

### 3.4 Concurrency model

- `tokio` runtime for networking and orchestration.
- The playback engine is a **single actor** owning its state; it receives commands over a channel. No shared mutable state around it.
- The audio callback is real-time: **no allocation, no locks, no IO**. It only drains a wait-free ring buffer (`rtrb`).
- DSP parameters are changed via atomics / `ArcSwap`, never mutexes in the audio path.
- State flows out as read-only snapshots (`StateFlow` on the Kotlin side). The UI never mutates core state directly.

### 3.5 FFI design (UniFFI)

- One `SoftifyCore` object: `new(config)`, command methods (`play`, `pause`, `seek`, `enqueue`, `search`, ...), and a **callback interface** `CoreEventListener` for events/state pushes.
- Pass small serializable records, not huge object graphs. Paginate lists.
- Errors cross the boundary as typed enums, never panics. Wrap the FFI entry points so a Rust panic becomes an error event, not a process crash.
- Kotlin wraps the callback into `StateFlow`/`SharedFlow` in a thin `CoreClient` class in `commonMain`.
- Android: `cargo-ndk` builds `.so` files into `jniLibs`. Desktop: the native library is bundled into the desktop distribution and loaded at startup.

---

## 4. Provider System

### 4.1 Contract

```rust
#[async_trait]
pub trait MusicProvider: Send + Sync {
    fn id(&self) -> ProviderId;
    fn capabilities(&self) -> ProviderCapabilities; // honest: max known bitrate, lossless, radio, stability
    async fn search(&self, q: &SearchQuery) -> Result<SearchPage, ProviderError>;
    async fn track(&self, id: &ProviderTrackId) -> Result<TrackMeta, ProviderError>;
    async fn album(&self, id: &ProviderAlbumId) -> Result<AlbumMeta, ProviderError>;
    async fn artist(&self, id: &ProviderArtistId) -> Result<ArtistMeta, ProviderError>;
    async fn playlist(&self, id: &ProviderPlaylistId, cursor: Cursor) -> Result<Page<TrackMeta>, ProviderError>;
    /// Return ALL available streams with their real attributes. Selection is NOT the provider's job.
    async fn resolve_streams(&self, id: &ProviderTrackId) -> Result<Vec<StreamCandidate>, ProviderError>;
}
```

`StreamCandidate` must carry: `url`, `expires_at`, `codec`, `container`, `bitrate_kbps` (Option), `bitrate_source` (Measured | Declared | Unknown), `sample_rate`, `bit_depth` (Option), `headers`, `needs_refresh`.

Typed errors: `NotFound`, `RateLimited`, `Blocked`, `UpstreamChanged`, `Network`, `Unsupported`.

### 4.2 Provider ranking (product decision)

**JioSaavn = primary.** Default order: `JioSaavn -> YouTube Music -> Local -> future providers`. The order is user-reorderable in Settings.

`ProviderRouter` (in `sfy-app`):
- **Search**: query all enabled providers in parallel, merge and de-duplicate, order by provider priority.
- **Playback**: resolve through the priority list. Try the top provider. If there is no **confident match** or the stream fails, fall back to the next provider automatically.
- **Confident match** = normalized title + artist agree AND duration within about 3 seconds. Never silently play a different version (live, remix, karaoke, slowed/sped up) unless the original track is that version.
- Optional setting "prefer highest quality across providers" (off by default) overrides priority using the quality tiers in Section 5.

### 4.3 Unofficial providers: treat as unstable

JioSaavn and YouTube Music have no official third-party APIs. Therefore:
- Isolate each in its own crate. A break in one must never crash the app or affect other providers.
- Record network fixtures (sanitized JSON) so contract tests run offline in CI. Live tests run only in a manual workflow.
- Keep all endpoint specifics, parameters, and parsing in the provider crate, behind the trait.
- Stream URLs expire. The audio source must **re-resolve and retry transparently** on 403/410/expiry.
- Research what endpoints currently work and report findings in the Phase 0 report. Mark anything uncertain `[VERIFY]`.

### 4.4 Optional remote provider config (small, optional)

A signed JSON file (ed25519 signature, public key embedded in the app) fetched at most once per day from a GitHub raw URL can override provider parameters. It must have a built-in default, a **Settings toggle to disable it**, and send no identifiers. Implement this only in Phase 9, after everything else works.

---

## 5. Audio Quality (end-to-end, honesty rules)

Hard rules:
- **Never label a stream with a quality it doesn't have.** The bitrate/codec badge is derived from the actual `StreamCandidate` (and, if possible, verified from the decoded stream's real parameters).
- No fake upscaling or re-encoding. Avoid transcoding. Preserve the source stream.
- If bitrate is unknown or estimated, the UI says so.
- Graceful fallback when the preferred stream is unavailable.

`sfy-quality` ranks candidates by tier, **not raw kbps**:
1. Lossless (FLAC/ALAC), if offered.
2. 320 kbps MP3/AAC.
3. Highest remaining, compared with a documented codec-efficiency table (for example, Opus ~160 kbps is roughly comparable to AAC ~256 kbps). The table lives in one file and is easy to adjust.
4. Lower-quality fallback only when needed.

User preference setting: `Max quality | 320-preferred | Data saver`. 320 kbps is always preferred **when the provider legitimately offers it**.

Keep these concepts separate in the code and the diagnostics screen: source bitrate, encoded format, sample rate, bit depth, decoded PCM (internal f32), and actual device output format. Show whether resampling happened.

**Getting 320 kbps streams is the Your responsibility.** Your job: Use REA Skill to retrieve 320 kbps streams

---

## 6. Audio Engine

Pipeline:

```
Provider streams -> StreamSelector -> HTTP Range source (+cache, retry, URL refresh)
 -> demux/decode (Symphonia; libopus binding for Opus) -> resample if needed (rubato)
 -> mixer (gapless/crossfade) -> DSP chain (f32) -> limiter -> ring buffer -> cpal output
```

- Output: `cpal` (Oboe/AAudio on Android, ALSA/PipeWire-compatible on Linux). Evaluate and report if a different backend is clearly better.
- Seekable HTTP source with bounded read-ahead, retry with backoff, and automatic **stream URL refresh**.
- Accurate playback position derived from samples actually delivered, not wall-clock time.
- Gapless: trim encoder delay/padding where metadata exists; pre-decode the next track. Guaranteed for local files, best-effort for streams (document the limits honestly).
- Crossfade: equal-power curves, two decoder instances, interacts correctly with gapless.
- Recovery: network drop, 403/expiry, decoder error, output device change. Each must have a test with fault injection.
- Persistent playback state (queue, position, repeat/shuffle) saved often so the app resumes after being killed.

Android shell (Kotlin, **keep it under about 300 lines, no business logic**): foreground `PlaybackService` (type `mediaPlayback`), `MediaSession`, notification controls, lock-screen controls, audio focus, becoming-noisy handling, `POST_NOTIFICATIONS` permission, and calling Rust via UniFFI. Its only job is to host the core and forward system events and commands.

Linux: MPRIS (`zbus`), media keys, device selection.

---

## 7. DSP (modular, `sfy-dsp`)

```rust
pub trait Effect: Send {
    fn id(&self) -> EffectId;
    fn prepare(&mut self, fmt: StreamFormat);      // allocate here, never in process()
    fn process(&mut self, buf: &mut AudioBlock);   // real-time safe
    fn set_params(&mut self, p: &ParamSnapshot);   // lock-free handoff
    fn latency_samples(&self) -> usize { 0 }
    fn reset(&mut self);
}
```

- Adding an effect = adding one file implementing `Effect`. No edits to other effects.
- The chain is rebuilt off the audio thread and swapped atomically. Bypassed effects cost nothing.
- Default order: preamp -> 14-band EQ -> spatial/8D -> reverb -> balance/mono -> limiter.
- Effects: **14-band EQ** (biquad peaking filters, presets, custom presets, preamp, persistence), **3D/stereo widening** (mid/side + crossfeed), **8D** (rotating virtual source, speed and depth), **reverb** (Freeverb or Dattorro, presets), loudness normalization / ReplayGain (`ebur128`), limiter, balance, mono downmix.
- **Dolby Atmos:** do **not** claim it. Our effects are labeled "3D / Spatial effects". On Android 13+, query the platform `Spatializer` and *display* device spatial-audio availability only. No proprietary decoding.
- Tests: impulse/frequency-response assertions, silence, NaN/denormal safety, golden files, toggle-without-glitch tests.

---

## 8. Data, Lyrics, Import

### 8.1 Database (SQLite via `rusqlite`, bundled, WAL, FTS5)

Tables (sketch): `track`, `artist`, `album`, `provider_ref` (one canonical track, many provider ids), `playlist`, `playlist_item`, `favorite`, `history`, `lyrics`, `queue_state`, `playback_state`, `settings`, `audio_settings`, `eq_preset`, `import_job`, `import_item`, plus an FTS5 table for search.

- Versioned migrations, each tested from every previous schema.
- Startup `quick_check`; rotating backups via `VACUUM INTO`; automatic restore on corruption with a visible notice.
- Caches (lyrics, artwork, metadata) are rebuildable and kept separate from user data (playlists, favorites, history), and only user data is backed up.
- Everything sits behind `Store` traits in `sfy-ports`.

### 8.2 Lyrics (`sfy-lyrics`)

- `LyricsSource` trait; sources: **LRCLIB** (first), embedded tags for local files, user-supplied. Independent of providers.
- Matcher: normalized artist + title + album + duration (duration delta is the strongest signal), scored. Low score = plain lyrics or "needs confirmation".
- Synced (LRC) and unsynced lyrics; manual text/offset correction stored with `user_corrected` and never overwritten by a refetch; separate cache.
- Sync reads the engine's sample-accurate position. Word-level sync (Enhanced LRC) is a stretch goal.

### 8.3 Spotify playlist importer (`sfy-import`, `sfy-imp-spotify`)

- A `PlaylistSource` (metadata only, **never** assume Spotify gives playable audio). Separate from `MusicProvider`.
- Support 100+ track playlists via pagination (no arbitrary limit), plus a **file/CSV import path** that needs no Spotify login. The exact Spotify access method is decided by the Director; research current Spotify API policy and report it `[VERIFY]`.
- Matching: normalize (Unicode, case-fold, strip "feat.", "Remastered", "Official Video", punctuation), search the router's providers in priority order, score by title similarity, artist overlap, album, and duration delta (about 3 s), penalize live/karaoke/cover/slowed/sped-up variants unless the source has them.
- Thresholds: auto-accept / needs review / failed. Duplicate detection, progress reporting, failed-track list, one-tap retry or manual pick, import summary.
- The job is a **resumable state machine** persisted in the DB (`Queued -> Fetching -> Matching -> Review -> Done`). A crash must resume, not restart.

### 8.4 Other

Sleep timer (duration or end-of-track, persisted, cancellable), queue management, repeat/shuffle, favorites, recently played, history, local music library scanner.

---

## 9. UI (Compose Multiplatform)

Direction: modern, premium, dark, card-based, Spotify-inspired familiar layout, artwork-forward, smooth and responsive. Performance first; effects second.

Constraints:
- **No emojis anywhere in the UI.** Use vector icons only.
- Bitrate/codec badge is minimal (small, tasteful) and truthful (Section 5).
- Synced lyrics: current line highlighted with a subtle shine effect; smooth scrolling.
- Effects (blur, glass, shine, transitions) are allowed but follow a **motion budget**: expensive effects (backdrop blur) only on the player screen, and Settings has a "Reduce effects" switch. Must run smoothly on a mid-range Android phone.
- Phone layout: bottom navigation + docked mini-player + full-screen player + queue sheet. Desktop layout: sidebar + persistent player bar. Shared design tokens and components.
- A **Diagnostics screen** (see Rule 9) is a first-class screen, built early.
- Accessibility: content descriptions, adequate contrast, scalable text.
- The Director will provide design references (Stitch screens) before Phase 3 UI work. Until then, build only the functional shell and the Diagnostics screen.

---

## 10. Testing and CI

- Unit tests: domain, quality selector (property tests), normalizers, LRC parser, DSP math.
- Provider contract tests: one shared suite in `sfy-testkit`, run against recorded fixtures in CI; a manual workflow runs it live.
- Playback tests with a `FakeOutput` and fake clock: seek accuracy, gapless, crossfade, recovery, with fault injection in the HTTP source (drop, 403, slow).
- DB: migration up-path tests, corruption-recovery test.
- FFI smoke test: Kotlin calls the core and receives events.
- CI gates on every push: `cargo fmt --check`, `cargo clippy -D warnings`, `cargo test`, `cargo-deny`, boundary-check script, Linux build, **Android APK build** (artifact uploaded so the human can install it).
- Release signing: use a **stable release keystore** stored in GitHub Secrets (CI-generated debug keystores change per build and break updates). Ask the Director when this is needed.

---

## 11. Roadmap and Gates

Each phase: do the tasks, run the tests, produce the Report (Section 12), then **stop and wait for approval**.

### Phase 0: Feasibility spikes (no production code, throwaway allowed in `spikes/`)

Tasks:
- **S1 Audio:** a Rust binary plays a remote URL: Range-HTTP -> Symphonia (MP3/AAC/FLAC) + Opus -> cpal. Linux first, then an Android native test.
- **S2 Bridge:** a minimal UniFFI function + event callback called from Compose on **Android and Desktop**, including the `cargo-ndk` build and desktop native-lib loading.
- **S3 JioSaavn:** research current working access, build a resolver, run a **20-track corpus** (mix of Hindi/Indian and global tracks). Record per track: found?, correct match?, streams returned with real codec/bitrate/expiry, time-to-first-audio.
- **S4 YouTube Music:** same corpus, same measurements.
- **S5 UI performance:** a Compose screen with a 500-tile artwork list, a blurred album-art backdrop, and an animated lyric line, measured on a mid-range Android phone and on Linux Desktop (report fps and any jank).
- **S6 CI:** a GitHub Actions workflow producing a debug APK and a Linux build artifact.

**Gate:** S1 plays 10 minutes without underruns; S2 works on both platforms; S3/S4 report >= 90% correct resolution on the corpus (or an honest explanation and alternatives); S5 sustains smooth scrolling; S6 produces installable artifacts. Deliver `docs/phase0-findings.md` with data, risks, and a recommendation on anything that should change in this plan.

### Phase 1: Foundations
Workspace, `sfy-domain`, `sfy-ports`, error types, `sfy-store` with migrations, logging, CI gates, boundary-check, `sfy-testkit` skeleton, ADR folder, `docs/dependencies.md`.
**Gate:** CI green, boundary check proven to fail on a deliberate violation, migrations tested.

### Phase 2: Playback MVP
`sfy-quality`, `sfy-audio` (HTTP source with recovery, decode, output, actor, queue, seek), `sfy-prov-saavn`, then `sfy-prov-ytmusic` (proves router fallback), `ProviderRouter`, Android `PlaybackService` + MediaSession, Linux MPRIS, minimal UI (search -> play) and the Diagnostics screen.
**Gate:** play/pause/seek/next/prev work on both platforms; URL-refresh recovery test passes; fallback Saavn -> YTM demonstrated; 1 hour background playback on a phone with the screen off; state restored after killing the app.

### Phase 3: Library and UI shell
Playlists, likes, history, recently played, persistent queue, home/search/library/playlist/artist/album screens (using the Director's designs), mini-player and full-screen player.
**Gate:** kill and relaunch restores everything; lists stay smooth with 5,000 tracks.

### Phase 4: Lyrics
`sfy-lyrics` with LRCLIB, matcher, cache, manual correction, synced lyrics UI with the shine highlight.
**Gate:** sync drift under 100 ms in tests; manual edits survive refetch.

### Phase 5: Spotify importer
`sfy-import`, `sfy-imp-spotify`, file/CSV path, review UI.
**Gate:** a 500-track import resumes after a forced kill; match accuracy measured on a hand-labelled sample and reported.

### Phase 6: DSP core
`sfy-dsp` chain, 14-band EQ + presets + preamp, limiter, loudness/ReplayGain, balance, mono, UI controls.
**Gate:** frequency-response tests pass; no audible glitches when toggling effects during playback.

### Phase 7: Gapless and crossfade
**Gate:** zero-gap proof on local files; crossfade has no gap or double-trigger; limits for streams documented.

### Phase 8: Spatial effects
3D widening, 8D, reverb, Spatializer status display, "Reduce effects" integration.
**Gate:** each effect independently toggles; CPU budget measured and reported.

### Phase 9: Local library, sleep timer, remote config, release hardening
Local scanner, sleep timer, optional signed remote provider config, signing, packaging (Linux AppImage; APK), README with honest provider disclosure, third-party licenses (`cargo-about`).
**Gate:** release checklist complete.

---

## 12. Report Format (end of every phase)

1. **Implemented** (what actually works, verified).
2. **Files changed** (list).
3. **Tests run** (commands + real results).
4. **Not done / stubs** (explicit).
5. **Decisions made** (and ADR links).
6. **Risks and technical debt.**
7. **`[VERIFY]` items** still open.
8. **Manual test checklist** for the human (phone + Linux), with exact steps and expected results.
9. **Proposed next step.**

---

## 13. Start Here

Do **only Phase 0** now. First reply with:
1. A short restatement of this plan in your own words (max 15 lines), flagging anything unclear or that you believe is technically wrong.
2. Your task breakdown for S1 to S6 with the order you'll do them in.

Then begin S1. Do not create the production workspace until Phase 0 is approved.
