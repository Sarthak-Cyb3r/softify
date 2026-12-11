---
name: provider-research
description: >-
  Research, design, and integrate a new MusicProvider or PlaylistSource for Softify.
  Use when investigating an unofficial or official music/playlist API, recording
  sanitized fixtures, verifying StreamCandidate attributes, or adding a new provider
  crate and updating docs/provider-matrix.md.
---

# Softify Provider Research & Integration

Use this workflow whenever researching or integrating a music provider (`MusicProvider`) or metadata importer (`PlaylistSource`).

## Rules

- **Strict isolation:** Put all endpoint URLs, headers, auth/cipher logic, and JSON structs inside `crates/providers/sfy-prov-<name>` (or `crates/importers/sfy-imp-<name>`). Never leak provider-specific types into `sfy-domain`, `sfy-ports`, `sfy-quality`, or `sfy-app`.
- **Honest streams:** Return *all* available `StreamCandidate`s with real `codec`, `container`, `bitrate_kbps`, `bitrate_source` (`Measured | Declared | Unknown`), `sample_rate`, `bit_depth`, `expires_at`, and `needs_refresh`. Never hardcode or fake bitrates, and never select streams inside the provider.
- **No silent fallbacks:** Map failures cleanly to `ProviderError` (`NotFound`, `RateLimited`, `Blocked`, `UpstreamChanged`, `Network`, `Unsupported`).
- **Mark uncertainty:** Tag any unverified endpoint behavior, token lifetime, or rate limit with `[VERIFY]`.

## Steps

1. **Research & Probe (Spike / Script)**
   - Inspect search, track/album/artist/playlist metadata, and stream-resolution endpoints.
   - Verify whether stream URLs expire, require specific HTTP headers (`Referer`, `User-Agent`, `Range`), or need signature/PO-token handling.
   - Measure on a representative test corpus (e.g., 20 tracks across languages/variants): found rate, confident-match rate (normalized title + artist + duration within ~3s, excluding unintended live/remix/slowed/karaoke), real bitrates/codecs, and time-to-first-audio.

2. **Record Offline Fixtures**
   - Save sanitized JSON responses (strip any personal cookies/tokens) under the provider crate's `tests/fixtures/` directory so `sfy-testkit` contract tests run 100% offline in CI.
   - Keep live network tests gated behind an explicit `#[ignore]` or manual workflow flag.

3. **Implement & Wire**
   - Implement `MusicProvider` (or `PlaylistSource` — metadata only, never assume playable audio for importers).
   - Wire the concrete provider **only** in `sfy-ffi` (and update `ProviderRouter` priority config if applicable).
   - Update [docs/provider-matrix.md](../../../docs/provider-matrix.md) with capabilities, stream formats, expiry behavior, and `[VERIFY]` notes.

4. **Verify**
   - Run provider fixture/contract tests (`cargo test -p sfy-prov-<name>`).
   - Run the workspace boundary check to confirm no forbidden dependency edges were introduced.
