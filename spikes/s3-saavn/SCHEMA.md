# JioSaavn Sanitized API Contract (`spikes/s3-saavn`)

Offline fixtures in `fixtures/`:
- `search.json` — `search.getResults` (`api_version=4`, `ctx=web6dot0`)
- `song.json` — `song.getDetails` (`pids=<id>`)
- `album.json` — `content.getAlbumDetails` (`albumid=<id>`)

## Sanitization Rules Applied
- HTML entities decoded (`&quot;`, `&amp;` → UTF-8).
- Stripped UI/promo/DRM/session bloat: `button_tooltip_info`, `pro_hva_campaigns`, `modules`, `encrypted_drm_cache_url`, `encrypted_drm_media_url`, `encrypted_cache_url`, `request_jiotune_flag`, `triller_available`, `has_trivia`, `trivia`, `vcode`, `vlink`, and any auth/session keys.

## Domain Mapping (`sfy-prov-saavn`)
- **TrackMeta:** `id`, `title`, `more_info.duration` (seconds), `more_info.album_id`, `more_info.album`, `more_info.artistMap.primary_artists`, `image` (replace `150x150` → `500x500` for high-res artwork), `explicit_content == "1"`.
- **StreamCandidate resolution:**
  1. Base64-decode `more_info.encrypted_media_url` and decrypt with **DES-ECB** (`key = b"38346591"`, PKCS7).
  2. Emit all available `StreamCandidate`s (never select inside the provider):
     - `320 kbps AAC/MP4` (`_320.mp4`) when `more_info.320kbps == "true"` (`bitrate_source: Declared`)
     - `160 kbps AAC/MP4` (`_160.mp4`) (`bitrate_source: Declared`)
     - `96 kbps AAC/MP4` (`_96.mp4`) (`bitrate_source: Declared`)
