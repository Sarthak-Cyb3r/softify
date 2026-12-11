# Softify Provider Matrix

> Tracks all `MusicProvider` and `PlaylistSource` integrations, capabilities, stream attributes, and verification status.
> Priority order (default, user-reorderable): `JioSaavn -> YouTube Music -> Local -> [upcoming providers]`.

## Music Providers

| Provider | Crate | Priority | Auth / Access | Max Known Quality | Stream Formats | URL Expiry / Refresh | Confident Match Notes | Status |
|---|---|---|---|---|---|---|---|---|
| **JioSaavn** | `sfy-prov-saavn` | 1 (Primary) | Unofficial web API (`encrypted_media_url` DES-ECB) `[VERIFY]` | 320 kbps **AAC** in MP4 (lossy, **not** lossless FLAC) `[VERIFY]` | AAC / MP4 (`_12`, `_48`, `_96`, `_160`, `_320.mp4`) `[VERIFY]` | `[VERIFY]` | Primary reference | Phase 0 (S3) |
| **YouTube Music** | `sfy-prov-ytmusic` | 2 (Fallback) | Unofficial InnerTube `[VERIFY]` | `[VERIFY]` (Opus ~128–160 / AAC ~256) | `[VERIFY]` | Yes, short-lived URLs + PO/sig `[VERIFY]` | Normalized title + artist + duration (±3s), penalize live/remix/slowed | Phase 0 (S4) |
| **Piped (YT Proxy)** | `sfy-prov-ytmusic` (alt) | Fallback | Open-source public instances (`GET {host}/streams/{videoId}`) `[VERIFY]` | ~128–160 kbps Opus/M4A `[VERIFY]` | M4A / WebM (`audioStreams`) | Yes (YouTube CDN expiry) | Pairs with YouTube `videoId` when InnerTube returns `LOGIN_REQUIRED` | `[VERIFY]` |
| **Audius** | `sfy-prov-audius` (optional) | Fallback (Indie) | Open REST (`api.audius.co`, `app_name=Softify`, no auth) | Up to 320 kbps MP3 `[VERIFY]` | MP3 (HTTP 302 + Range) | Direct / CDN | Independent/electronic catalog; strict confident match | `[VERIFY]` |
| **Local Files** | `sfy-prov-local` | 3 | Filesystem / MediaStore | Lossless (FLAC/ALAC/WAV) | MP3, AAC, FLAC, Opus, OGG | None | Embedded tags + duration | Phase 9 |

## Metadata & Lyrics Sources

| Source | Crate | Role | Auth / Policy Notes | Data Provided | Status |
|---|---|---|---|---|---|
| **Spotify** | `sfy-imp-spotify` | `PlaylistSource` / Metadata & Artwork (NO audio) | Official Web API Dev Mode requires Premium owner, 5-user cap, restricted deep metadata; Extended Quota requires business + 250k+ MAU. CSV/file import needs no login. | Playlists, track/album/artist metadata, artwork URLs | Phase 5 (`[VERIFY]` access method) |
| **Deezer Public API** | `sfy-app` / metadata | Metadata & Artwork Fallback | Open, **no auth** (`GET https://api.deezer.com/search/track?q=...`) | Track/album/artist metadata + `cover_xl` artwork | `[VERIFY]` |
| **iTunes Search API** | `sfy-app` / metadata | Metadata & Artwork Fallback | Open, **no auth** (`GET https://itunes.apple.com/search?term=...&entity=song`) | Track/album metadata + `600x600bb.jpg` artwork | `[VERIFY]` |
| **MusicBrainz + CAA** | `sfy-app` / metadata | Open Metadata & Cover Scans | Open, **no auth** (`User-Agent` required; `musicbrainz.org/ws/2/recording/` + `coverartarchive.org/release/{MBID}`) | Canonical MBIDs, ISRCs, uncompressed cover art | `[VERIFY]` |
| **Apple Music** | `[VERIFY]` | Metadata & Artwork (NO audio/lyrics) | Official REST API (`https://api.music.apple.com/v1/*`) requires Apple Developer JWT (`Developer Token`) | Catalog search, ISRC, `{w}x{h}bb.{ext}` artwork URLs, `hasLyrics` flag (no lyrics text) | `[VERIFY]` (Needs Developer Token) |
| **Last.fm** | `[VERIFY]` | Metadata + Scrobbling | `https://ws.audioscrobbler.com/2.0/` (`api_key` for reads; `auth.getSession` + MD5 `api_sig` for `track.scrobble`) | `track.getInfo`, `artist.getInfo`, tags, scrobbling | `[VERIFY]` |
| **LRCLIB** | `sfy-lyrics` | `LyricsSource` (Primary) | Open, no API key; requires `User-Agent` (or `X-User-Agent` / `Lrclib-Client`) header | `plainLyrics` & `syncedLyrics` (LRC) via `/api/get` & `/api/search` (duration ±2s) | Phase 4 |
| **Better Lyrics** | `sfy-lyrics` | `LyricsSource` (Word/TTML) | Open-source (`better-lyrics/api`, `GET /getLyrics?a={artist}&s={song}`) `[VERIFY]` | Word/syllable-synced TTML lyrics | Phase 4 (`[VERIFY]` host/limits) |
| **NetEase Cloud Music** | `sfy-lyrics` | `LyricsSource` (Fallback) | Unofficial mobile/web endpoints `[VERIFY]` | Synced LRC / word-timed YRC fallback | Phase 4 (`[VERIFY]`) |
| **Spotify Provided Lyrics** | `—` | `LyricsSource` (Blocked / Auth-gated) | Private `color-lyrics` endpoint requires authenticated Spotify session; **no** credential bypass/spoofing | Synced lyrics (gated; requires user-supplied official/authorized session if ever supported) | Not planned without sanctioned auth |

## Playlist Importers (`PlaylistSource` — metadata only)

| Source | Crate | Access Method | Pagination (100+ tracks) | Offline / No-Login Path | Status |
|---|---|---|---|---|---|
| **Spotify** | `sfy-imp-spotify` | `[VERIFY]` (Director to decide API method) | Required | CSV / file import path | Phase 5 |

## Provider Contract Checklist (per new provider)

- [ ] Isolated in `crates/providers/sfy-prov-<name>` behind `MusicProvider` trait
- [ ] Honest `ProviderCapabilities` and `StreamCandidate` (`bitrate_source`, `codec`, `container`, `expires_at`, `needs_refresh`)
- [ ] Typed `ProviderError` mapping (`NotFound`, `RateLimited`, `Blocked`, `UpstreamChanged`, `Network`, `Unsupported`)
- [ ] Sanitized JSON fixtures recorded for offline `sfy-testkit` contract tests
- [ ] Added to `docs/dependencies.md` if any new crate is introduced
