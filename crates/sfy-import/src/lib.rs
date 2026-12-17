//! Resumable playlist importer and track matcher (Phase 5).
//!
//! Imports public Spotify playlists without Developer API keys or rate limits
//! (via embed `__NEXT_DATA__` with HTML metadata fallback) and Exportify/Spotify
//! CSV exports, then scores candidate `TrackMeta` matches deterministically.

use std::collections::HashSet;

use async_trait::async_trait;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use sfy_domain::{ArtistRef, Cursor, Page, ProviderError, ProviderId, ProviderTrackId, TrackMeta};
use sfy_ports::PlaylistSource;

const SPOTIFY_ID_LEN: usize = 22;
const DEFAULT_USER_AGENT: &str =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

/// A track parsed from an external playlist source (Spotify embed, HTML, or CSV).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ImportedTrack {
    pub title: String,
    pub artists: Vec<String>,
    pub album: Option<String>,
    pub duration_ms: Option<u64>,
    pub isrc: Option<String>,
}

/// Lifecycle state of an asynchronous playlist import job.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ImportJobStatus {
    Queued,
    Fetching,
    Matching,
    Review,
    Done,
}

/// Confidence tier produced by `pick_best_match`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum MatchConfidence {
    AutoAccepted,
    NeedsReview,
    Failed,
}

/// Extracts a 22-character Spotify playlist ID from a URL, `spotify:playlist:` URI, or raw ID.
pub fn parse_spotify_playlist_id(input: &str) -> Option<String> {
    let trimmed = input.trim();
    if trimmed.is_empty() {
        return None;
    }

    let candidate = if let Some(rest) = trimmed.strip_prefix("spotify:playlist:") {
        rest.split(['?', '#']).next().unwrap_or("")
    } else if let Some(idx) = trimmed.find("/playlist/") {
        let after = &trimmed[idx + "/playlist/".len()..];
        after.split(['?', '#', '/']).next().unwrap_or("")
    } else {
        trimmed
    };

    if is_valid_spotify_id(candidate) {
        Some(candidate.to_string())
    } else {
        None
    }
}

fn is_valid_spotify_id(s: &str) -> bool {
    s.len() == SPOTIFY_ID_LEN && s.chars().all(|c| c.is_ascii_alphanumeric())
}

/// Public Spotify playlist importer that requires no Developer API keys or OAuth tokens.
///
/// Fetches `https://open.spotify.com/embed/playlist/<id>` and parses `__NEXT_DATA__`,
/// falling back to `https://open.spotify.com/playlist/<id>` HTML metadata extraction.
#[derive(Debug, Clone)]
pub struct SpotifyPublicImporter {
    client: reqwest::Client,
}

impl Default for SpotifyPublicImporter {
    fn default() -> Self {
        Self::new()
    }
}

impl SpotifyPublicImporter {
    pub fn new() -> Self {
        let client = reqwest::Client::builder()
            .user_agent(DEFAULT_USER_AGENT)
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self { client }
    }

    pub fn with_client(client: reqwest::Client) -> Self {
        Self { client }
    }

    /// Fetches a public Spotify playlist by URL, URI, or ID, returning `(playlist_title, tracks)`.
    pub async fn fetch_playlist(
        &self,
        input: &str,
    ) -> Result<(String, Vec<ImportedTrack>), String> {
        let id = parse_spotify_playlist_id(input)
            .ok_or_else(|| format!("invalid Spotify playlist identifier: {input}"))?;

        if let Some((title, tracks)) = self.fetch_via_web_player_pagination(&id).await {
            if !tracks.is_empty() {
                return Ok((title, tracks));
            }
        }

        let embed_url = format!("https://open.spotify.com/embed/playlist/{id}");
        if let Ok(resp) = self.client.get(&embed_url).send().await {
            if resp.status().is_success() {
                if let Ok(html) = resp.text().await {
                    if let Ok((title, tracks)) = parse_spotify_embed_html(&html) {
                        if !tracks.is_empty() {
                            return Ok((title, tracks));
                        }
                    }
                }
            }
        }

        let page_url = format!("https://open.spotify.com/playlist/{id}");
        let resp = self
            .client
            .get(&page_url)
            .send()
            .await
            .map_err(|e| format!("failed to fetch Spotify playlist page: {e}"))?;

        if !resp.status().is_success() {
            return Err(format!(
                "Spotify playlist page returned HTTP {}",
                resp.status()
            ));
        }

        let html = resp
            .text()
            .await
            .map_err(|e| format!("failed to read Spotify playlist HTML: {e}"))?;

        parse_spotify_playlist_html(&html)
    }

    async fn fetch_anonymous_token(&self, playlist_id: &str) -> Option<String> {
        // 1. Embed page reliably includes a fresh anonymous accessToken in __NEXT_DATA__
        let embed_url = format!("https://open.spotify.com/embed/playlist/{playlist_id}");
        if let Ok(resp) = self
            .client
            .get(&embed_url)
            .header(
                reqwest::header::USER_AGENT,
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            )
            .send()
            .await
        {
            if resp.status().is_success() {
                if let Ok(html) = resp.text().await {
                    if let Some(idx) = html.find("\"accessToken\":\"") {
                        let rest = &html[idx + "\"accessToken\":\"".len()..];
                        if let Some(end) = rest.find('"') {
                            let tok = &rest[..end];
                            if !tok.is_empty() {
                                return Some(tok.to_string());
                            }
                        }
                    }
                }
            }
        }
        let token_url =
            "https://open.spotify.com/get_access_token?reason=transport&productType=web_player";
        if let Ok(resp) = self.client.get(token_url).send().await {
            if resp.status().is_success() {
                if let Ok(v) = resp.json::<Value>().await {
                    if let Some(tok) = v.get("accessToken").and_then(|t| t.as_str()) {
                        if !tok.is_empty() {
                            return Some(tok.to_string());
                        }
                    }
                }
            }
        }
        let page_url = format!("https://open.spotify.com/playlist/{playlist_id}");
        if let Ok(resp) = self.client.get(&page_url).send().await {
            if resp.status().is_success() {
                if let Ok(html) = resp.text().await {
                    if let Some(idx) = html.find("\"accessToken\":\"") {
                        let rest = &html[idx + "\"accessToken\":\"".len()..];
                        if let Some(end) = rest.find('"') {
                            let tok = &rest[..end];
                            if !tok.is_empty() {
                                return Some(tok.to_string());
                            }
                        }
                    }
                }
            }
        }
        None
    }

    async fn fetch_via_pathfinder_pagination(
        &self,
        playlist_id: &str,
        token: &str,
    ) -> Option<(String, Vec<ImportedTrack>)> {
        const HASH: &str = "b39f62e9b566aa849b1780927de1450f47e02c54abf1e66e513f96e849591e41";
        let mut title = String::from("Imported Spotify Playlist");
        let mut all_tracks = Vec::new();
        let mut offset = 0usize;
        let limit = 100usize;

        while offset < 5000 {
            let variables = serde_json::json!({
                "uri": format!("spotify:playlist:{playlist_id}"),
                "offset": offset,
                "limit": limit,
                "enableWatchFeedEntrypoint": false
            })
            .to_string();
            let extensions = serde_json::json!({
                "persistedQuery": {
                    "version": 1,
                    "sha256Hash": HASH
                }
            })
            .to_string();
            let resp = self
                .client
                .get("https://api-partner.spotify.com/pathfinder/v1/query")
                .query(&[
                    ("operationName", "fetchPlaylist"),
                    ("variables", variables.as_str()),
                    ("extensions", extensions.as_str()),
                ])
                .bearer_auth(token)
                .header(
                    reqwest::header::USER_AGENT,
                    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36",
                )
                .header("App-Platform", "WebPlayer")
                .send()
                .await
                .ok()?;
            if !resp.status().is_success() {
                break;
            }
            let v = resp.json::<Value>().await.ok()?;
            let pl = v.pointer("/data/playlistV2")?;
            if offset == 0 {
                if let Some(n) = pl.get("name").and_then(|x| x.as_str()) {
                    if !n.trim().is_empty() {
                        title = n.trim().to_string();
                    }
                }
            }
            let total_count = pl
                .pointer("/content/totalCount")
                .and_then(|x| x.as_u64())
                .unwrap_or(0) as usize;
            let items = pl.pointer("/content/items").and_then(|x| x.as_array())?;
            if items.is_empty() {
                break;
            }
            for item in items {
                let Some(data) = item.pointer("/itemV2/data") else {
                    continue;
                };
                let Some(name) = data.get("name").and_then(|n| n.as_str()) else {
                    continue;
                };
                if name.trim().is_empty() {
                    continue;
                }
                let mut artists: Vec<String> = data
                    .pointer("/artists/items")
                    .and_then(|a| a.as_array())
                    .map(|arr| {
                        arr.iter()
                            .filter_map(|x| {
                                x.pointer("/profile/name")
                                    .and_then(|n| n.as_str())
                                    .map(String::from)
                            })
                            .collect()
                    })
                    .unwrap_or_default();
                if artists.is_empty() {
                    artists = data
                        .pointer("/albumOfTrack/artists/items")
                        .and_then(|a| a.as_array())
                        .map(|arr| {
                            arr.iter()
                                .filter_map(|x| {
                                    x.pointer("/profile/name")
                                        .and_then(|n| n.as_str())
                                        .map(String::from)
                                })
                                .collect()
                        })
                        .unwrap_or_default();
                }
                let album = data
                    .pointer("/albumOfTrack/name")
                    .and_then(|n| n.as_str())
                    .map(String::from);
                let duration_ms = data
                    .pointer("/trackDuration/totalMilliseconds")
                    .and_then(|d| d.as_u64());
                all_tracks.push(ImportedTrack {
                    title: name.to_string(),
                    artists,
                    album,
                    duration_ms,
                    isrc: None,
                });
            }
            offset += items.len();
            if (total_count > 0 && offset >= total_count) || items.len() < limit {
                break;
            }
        }
        if all_tracks.is_empty() {
            None
        } else {
            Some((title, all_tracks))
        }
    }

    async fn fetch_via_web_player_pagination(
        &self,
        playlist_id: &str,
    ) -> Option<(String, Vec<ImportedTrack>)> {
        let token = self.fetch_anonymous_token(playlist_id).await?;
        if let Some(res) = self
            .fetch_via_pathfinder_pagination(playlist_id, &token)
            .await
        {
            return Some(res);
        }
        let meta_url = format!("https://api.spotify.com/v1/playlists/{playlist_id}?fields=name");
        let title = match self.client.get(&meta_url).bearer_auth(&token).send().await {
            Ok(resp) if resp.status().is_success() => resp
                .json::<Value>()
                .await
                .ok()
                .and_then(|v| v.get("name").and_then(|n| n.as_str()).map(String::from))
                .unwrap_or_else(|| "Imported Spotify Playlist".into()),
            _ => "Imported Spotify Playlist".into(),
        };

        let mut all_tracks = Vec::new();
        let mut offset = 0usize;
        let limit = 100usize;
        while offset < 2000 {
            let page_url = format!(
                "https://api.spotify.com/v1/playlists/{playlist_id}/tracks?offset={offset}&limit={limit}"
            );
            let resp = self
                .client
                .get(&page_url)
                .bearer_auth(&token)
                .send()
                .await
                .ok()?;
            if !resp.status().is_success() {
                break;
            }
            let v = resp.json::<Value>().await.ok()?;
            let items = v.get("items").and_then(|i| i.as_array())?;
            if items.is_empty() {
                break;
            }
            for item in items {
                let Some(track) = item.get("track") else {
                    continue;
                };
                let Some(name) = track.get("name").and_then(|n| n.as_str()) else {
                    continue;
                };
                if name.trim().is_empty() {
                    continue;
                }
                let artists: Vec<String> = track
                    .get("artists")
                    .and_then(|a| a.as_array())
                    .map(|arr| {
                        arr.iter()
                            .filter_map(|x| {
                                x.get("name").and_then(|n| n.as_str()).map(String::from)
                            })
                            .collect()
                    })
                    .unwrap_or_default();
                let album = track
                    .get("album")
                    .and_then(|a| a.get("name"))
                    .and_then(|n| n.as_str())
                    .map(String::from);
                let duration_ms = track.get("duration_ms").and_then(|d| d.as_u64());
                let isrc = track
                    .get("external_ids")
                    .and_then(|e| e.get("isrc"))
                    .and_then(|s| s.as_str())
                    .map(String::from);
                all_tracks.push(ImportedTrack {
                    title: name.to_string(),
                    artists,
                    album,
                    duration_ms,
                    isrc,
                });
            }
            let has_next = v.get("next").is_some_and(|n| !n.is_null());
            if !has_next || items.len() < limit {
                break;
            }
            offset += limit;
        }

        if all_tracks.is_empty() {
            None
        } else {
            Some((title, all_tracks))
        }
    }
}

#[async_trait]
impl PlaylistSource for SpotifyPublicImporter {
    fn name(&self) -> &'static str {
        "spotify_public"
    }

    async fn fetch_playlist(
        &self,
        external_id: &str,
        _cursor: Cursor,
    ) -> Result<Page<TrackMeta>, ProviderError> {
        let (_title, tracks) = self
            .fetch_playlist(external_id)
            .await
            .map_err(ProviderError::Network)?;

        let items = tracks
            .into_iter()
            .enumerate()
            .map(|(idx, t)| TrackMeta {
                provider: ProviderId("spotify".to_string()),
                provider_track_id: ProviderTrackId(
                    t.isrc
                        .clone()
                        .unwrap_or_else(|| format!("spotify-import-{idx}")),
                ),
                title: t.title,
                artists: t
                    .artists
                    .into_iter()
                    .map(|name| ArtistRef { id: None, name })
                    .collect(),
                album: t.album,
                album_id: None,
                duration_ms: t.duration_ms,
                artwork_url: None,
                explicit: false,
                isrc: t.isrc,
            })
            .collect();

        Ok(Page {
            items,
            next: Cursor(None),
        })
    }
}

/// Pure parser for Spotify's `/embed/playlist/<id>` HTML containing `__NEXT_DATA__`.
pub fn parse_spotify_embed_html(html: &str) -> Result<(String, Vec<ImportedTrack>), String> {
    let json_str = extract_next_data_json(html)
        .ok_or_else(|| "missing __NEXT_DATA__ script in Spotify embed HTML".to_string())?;

    let root: Value =
        serde_json::from_str(json_str).map_err(|e| format!("invalid __NEXT_DATA__ JSON: {e}"))?;

    let entity = root
        .get("props")
        .and_then(|v| v.get("pageProps"))
        .and_then(|v| v.get("state"))
        .and_then(|v| v.get("data"))
        .and_then(|v| v.get("entity"))
        .ok_or_else(|| "missing props.pageProps.state.data.entity in __NEXT_DATA__".to_string())?;

    let playlist_title = entity
        .get("name")
        .or_else(|| entity.get("title"))
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or("Spotify Playlist")
        .to_string();

    let track_list = entity
        .get("trackList")
        .and_then(Value::as_array)
        .ok_or_else(|| "missing trackList array in Spotify embed entity".to_string())?;

    let mut tracks = Vec::with_capacity(track_list.len());
    for item in track_list {
        let Some(title) = item
            .get("title")
            .or_else(|| item.get("name"))
            .and_then(Value::as_str)
            .map(str::trim)
            .filter(|s| !s.is_empty())
        else {
            continue;
        };

        let artists = extract_embed_artists(item);
        let album = item
            .get("album")
            .and_then(Value::as_str)
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(ToString::to_string);
        let duration_ms = item
            .get("duration")
            .or_else(|| item.get("duration_ms"))
            .and_then(Value::as_u64);
        let isrc = item
            .get("isrc")
            .and_then(Value::as_str)
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(ToString::to_string);

        tracks.push(ImportedTrack {
            title: title.to_string(),
            artists,
            album,
            duration_ms,
            isrc,
        });
    }

    Ok((playlist_title, tracks))
}

fn extract_next_data_json(html: &str) -> Option<&str> {
    let marker = "id=\"__NEXT_DATA__\"";
    let marker_alt = "id='__NEXT_DATA__'";
    let pos = html.find(marker).or_else(|| html.find(marker_alt))?;
    let after_marker = &html[pos..];
    let gt = after_marker.find('>')?;
    let content_start = &after_marker[gt + 1..];
    let end = content_start.find("</script>")?;
    Some(content_start[..end].trim())
}

fn extract_embed_artists(item: &Value) -> Vec<String> {
    if let Some(arr) = item.get("artists").and_then(Value::as_array) {
        let parsed: Vec<String> = arr
            .iter()
            .filter_map(|a| {
                a.as_str()
                    .or_else(|| a.get("name").and_then(Value::as_str))
                    .map(clean_artist_piece)
            })
            .filter(|s| !s.is_empty())
            .collect();
        if !parsed.is_empty() {
            return parsed;
        }
    }

    if let Some(subtitle) = item.get("subtitle").and_then(Value::as_str) {
        return split_artist_list(subtitle);
    }

    Vec::new()
}

fn parse_spotify_playlist_html(html: &str) -> Result<(String, Vec<ImportedTrack>), String> {
    if let Ok(res) = parse_spotify_embed_html(html) {
        if !res.1.is_empty() {
            return Ok(res);
        }
    }

    let title = extract_meta_content(html, "property", "og:title")
        .or_else(|| extract_html_title(html))
        .unwrap_or_else(|| "Spotify Playlist".to_string());

    let mut tracks = Vec::new();
    for ld_json in extract_ld_json_blocks(html) {
        if let Ok(val) = serde_json::from_str::<Value>(ld_json) {
            if let Some(track_arr) = val.get("track").and_then(Value::as_array) {
                for entry in track_arr {
                    if let Some(name) = entry.get("name").and_then(Value::as_str) {
                        let artists = entry
                            .get("byArtist")
                            .and_then(|b| {
                                b.as_array().map(|arr| {
                                    arr.iter()
                                        .filter_map(|x| x.get("name").and_then(Value::as_str))
                                        .map(clean_artist_piece)
                                        .filter(|s| !s.is_empty())
                                        .collect::<Vec<_>>()
                                })
                            })
                            .unwrap_or_default();
                        tracks.push(ImportedTrack {
                            title: name.trim().to_string(),
                            artists,
                            album: entry
                                .get("inAlbum")
                                .and_then(|a| a.get("name"))
                                .and_then(Value::as_str)
                                .map(|s| s.trim().to_string()),
                            duration_ms: None,
                            isrc: None,
                        });
                    }
                }
            }
        }
    }

    if tracks.is_empty() {
        return Err("could not extract track list from Spotify playlist HTML".to_string());
    }

    Ok((title, tracks))
}

fn extract_meta_content(html: &str, attr: &str, key: &str) -> Option<String> {
    let needle = format!("{attr}=\"{key}\"");
    let pos = html.find(&needle)?;
    let tag_start = html[..pos].rfind('<')?;
    let tag_end = html[pos..].find('>')? + pos;
    let tag = &html[tag_start..=tag_end];
    let content_key = "content=\"";
    let c_pos = tag.find(content_key)? + content_key.len();
    let c_end = tag[c_pos..].find('"')? + c_pos;
    let val = tag[c_pos..c_end].trim();
    if val.is_empty() {
        None
    } else {
        Some(val.to_string())
    }
}

fn extract_html_title(html: &str) -> Option<String> {
    let start = html.find("<title>")? + "<title>".len();
    let end = html[start..].find("</title>")? + start;
    let raw = html[start..end].trim();
    let cleaned = raw
        .strip_suffix("| Spotify")
        .or_else(|| raw.strip_suffix("- Spotify"))
        .unwrap_or(raw)
        .trim();
    if cleaned.is_empty() {
        None
    } else {
        Some(cleaned.to_string())
    }
}

fn extract_ld_json_blocks(html: &str) -> Vec<&str> {
    let mut blocks = Vec::new();
    let marker = "type=\"application/ld+json\"";
    let mut offset = 0;
    while let Some(pos) = html[offset..].find(marker) {
        let abs_pos = offset + pos;
        if let Some(gt) = html[abs_pos..].find('>') {
            let start = abs_pos + gt + 1;
            if let Some(end) = html[start..].find("</script>") {
                blocks.push(html[start..start + end].trim());
                offset = start + end + "</script>".len();
                continue;
            }
        }
        break;
    }
    blocks
}

/// Parses Exportify / Spotify CSV text into `ImportedTrack` items.
///
/// Supports standard headers (`Track Name`, `Artist Name(s)`, `Album Name`, `Duration (ms)`, `ISRC`),
/// UTF-8 BOM, CRLF/LF line endings, and quoted fields containing commas or escaped quotes (`""`).
pub fn parse_spotify_csv(csv_text: &str) -> Vec<ImportedTrack> {
    let text = csv_text.trim_start_matches('\u{feff}');
    let rows = parse_csv_rows(text);
    let Some(headers) = rows.first() else {
        return Vec::new();
    };

    let mut title_idx = None;
    let mut artist_idx = None;
    let mut album_idx = None;
    let mut duration_idx = None;
    let mut isrc_idx = None;

    for (idx, h) in headers.iter().enumerate() {
        let norm = h.trim().to_ascii_lowercase();
        match norm.as_str() {
            "track name" | "title" | "name" => title_idx = Some(idx),
            "artist name(s)" | "artist names" | "artist" | "artists" => artist_idx = Some(idx),
            "album name" | "album" => album_idx = Some(idx),
            "duration (ms)" | "duration_ms" | "duration" => duration_idx = Some(idx),
            "isrc" => isrc_idx = Some(idx),
            _ => {}
        }
    }

    let Some(t_idx) = title_idx else {
        return Vec::new();
    };

    let mut tracks = Vec::new();
    for row in rows.iter().skip(1) {
        let title = row.get(t_idx).map(|s| s.trim()).unwrap_or("");
        if title.is_empty() {
            continue;
        }

        let artists = artist_idx
            .and_then(|i| row.get(i))
            .map(|s| split_artist_list(s))
            .unwrap_or_default();

        let album = album_idx
            .and_then(|i| row.get(i))
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .map(ToString::to_string);

        let duration_ms = duration_idx
            .and_then(|i| row.get(i))
            .and_then(|s| s.trim().parse::<u64>().ok());

        let isrc = isrc_idx
            .and_then(|i| row.get(i))
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .map(ToString::to_string);

        tracks.push(ImportedTrack {
            title: title.to_string(),
            artists,
            album,
            duration_ms,
            isrc,
        });
    }

    tracks
}

fn parse_csv_rows(input: &str) -> Vec<Vec<String>> {
    let mut rows = Vec::new();
    let mut current_row = Vec::new();
    let mut current_field = String::new();
    let mut in_quotes = false;
    let mut chars = input.chars().peekable();

    while let Some(c) = chars.next() {
        if in_quotes {
            if c == '"' {
                if chars.peek() == Some(&'"') {
                    chars.next();
                    current_field.push('"');
                } else {
                    in_quotes = false;
                }
            } else {
                current_field.push(c);
            }
        } else {
            match c {
                '"' => in_quotes = true,
                ',' => {
                    current_row.push(std::mem::take(&mut current_field));
                }
                '\r' => {
                    if chars.peek() == Some(&'\n') {
                        chars.next();
                    }
                    current_row.push(std::mem::take(&mut current_field));
                    if current_row.iter().any(|f| !f.trim().is_empty()) {
                        rows.push(std::mem::take(&mut current_row));
                    } else {
                        current_row.clear();
                    }
                }
                '\n' => {
                    current_row.push(std::mem::take(&mut current_field));
                    if current_row.iter().any(|f| !f.trim().is_empty()) {
                        rows.push(std::mem::take(&mut current_row));
                    } else {
                        current_row.clear();
                    }
                }
                _ => current_field.push(c),
            }
        }
    }

    if !current_field.is_empty() || !current_row.is_empty() {
        current_row.push(current_field);
        if current_row.iter().any(|f| !f.trim().is_empty()) {
            rows.push(current_row);
        }
    }

    rows
}

fn clean_artist_piece(s: &str) -> String {
    s.replace('\u{00a0}', " ").trim().to_string()
}

fn split_artist_list(raw: &str) -> Vec<String> {
    raw.split([',', ';'])
        .map(clean_artist_piece)
        .filter(|s| !s.is_empty())
        .collect()
}

const VARIANT_KEYWORDS: &[&str] = &[
    "live",
    "remix",
    "karaoke",
    "slowed",
    "lofi",
    "lo-fi",
    "reverb",
    "nightcore",
    "sped up",
    "instrumental",
    "cover",
    "mashup",
];

/// Scores how well `candidate` matches `imported` in `[0.0, 1.0]`.
pub fn score_match(imported: &ImportedTrack, candidate: &TrackMeta) -> f64 {
    if let (Some(a), Some(b)) = (&imported.isrc, &candidate.isrc) {
        let a_trim = a.trim();
        let b_trim = b.trim();
        if !a_trim.is_empty() && a_trim.eq_ignore_ascii_case(b_trim) {
            return 1.0;
        }
    }

    let imp_title_norm = normalize_title(&imported.title);
    let cand_title_norm = normalize_title(&candidate.title);
    let title_sim = string_similarity(&imp_title_norm, &cand_title_norm);

    let cand_artists: Vec<String> = candidate.artists.iter().map(|a| a.name.clone()).collect();
    let artist_sim = artist_overlap(&imported.artists, &cand_artists);

    let mut score = match (imported.duration_ms, candidate.duration_ms) {
        (Some(a), Some(b)) => {
            let dur_sim = duration_similarity(a, b);
            0.50 * title_sim + 0.35 * artist_sim + 0.15 * dur_sim
        }
        _ => 0.58 * title_sim + 0.42 * artist_sim,
    };

    if !imported.artists.is_empty() && artist_sim == 0.0 {
        score *= 0.45;
    }

    if has_unrequested_variant(imported, candidate) {
        score -= 0.55;
    }

    score.clamp(0.0, 1.0)
}

/// Picks the best matching `TrackMeta` from `candidates` along with its confidence tier and score.
pub fn pick_best_match(
    imported: &ImportedTrack,
    candidates: &[TrackMeta],
) -> (Option<TrackMeta>, MatchConfidence, f64) {
    let mut best: Option<(&TrackMeta, f64)> = None;

    for cand in candidates {
        let s = score_match(imported, cand);
        match best {
            Some((_, best_s)) if s <= best_s => {}
            _ => best = Some((cand, s)),
        }
    }

    match best {
        None => (None, MatchConfidence::Failed, 0.0),
        Some((cand, s)) if s >= 0.80 => (Some(cand.clone()), MatchConfidence::AutoAccepted, s),
        Some((cand, s)) if s >= 0.50 => (Some(cand.clone()), MatchConfidence::NeedsReview, s),
        Some((_, s)) => (None, MatchConfidence::Failed, s),
    }
}

fn duration_similarity(a_ms: u64, b_ms: u64) -> f64 {
    let delta = a_ms.abs_diff(b_ms);
    if delta <= 3_000 {
        1.0
    } else if delta <= 10_000 {
        0.7
    } else if delta <= 25_000 {
        0.3
    } else {
        0.0
    }
}

fn has_unrequested_variant(imported: &ImportedTrack, candidate: &TrackMeta) -> bool {
    let imp_haystack = format!(
        "{} {}",
        fold_unicode_lower(&imported.title),
        imported
            .album
            .as_deref()
            .map(fold_unicode_lower)
            .unwrap_or_default()
    );
    let cand_haystack = format!(
        "{} {}",
        fold_unicode_lower(&candidate.title),
        candidate
            .album
            .as_deref()
            .map(fold_unicode_lower)
            .unwrap_or_default()
    );

    let imp_tokens: HashSet<String> = tokenize(&imp_haystack).into_iter().collect();
    let cand_tokens: HashSet<String> = tokenize(&cand_haystack).into_iter().collect();

    for kw in VARIANT_KEYWORDS {
        if kw.contains(' ') || kw.contains('-') {
            let kw_norm = kw.replace('-', " ");
            let cand_flat = cand_haystack.replace('-', " ");
            let imp_flat = imp_haystack.replace('-', " ");
            if cand_flat.contains(&kw_norm) && !imp_flat.contains(&kw_norm) {
                return true;
            }
        } else if cand_tokens.contains(*kw) && !imp_tokens.contains(*kw) {
            return true;
        }
    }

    false
}

fn normalize_title(raw: &str) -> String {
    let mut s = fold_unicode_lower(raw);

    // Strip parenthetical / bracketed noise unless it carries a variant keyword.
    s = strip_noise_brackets(&s, '(', ')');
    s = strip_noise_brackets(&s, '[', ']');

    // Strip trailing "feat. ..." / "ft. ..." / "featuring ..."
    for marker in [" feat. ", " feat ", " ft. ", " ft ", " featuring "] {
        if let Some(idx) = s.find(marker) {
            s.truncate(idx);
        }
    }

    // Remove common trailing/standalone release noise words.
    let noise_phrases = [
        "official music video",
        "official video",
        "official audio",
        "lyric video",
        "lyrics",
        "visualizer",
        "remastered",
        "remaster",
        "radio edit",
        "album version",
        "single version",
    ];
    for phrase in noise_phrases {
        s = s.replace(phrase, " ");
    }

    tokenize(&s).join(" ")
}

fn strip_noise_brackets(input: &str, open: char, close: char) -> String {
    let mut out = String::with_capacity(input.len());
    let mut rest = input;

    while let Some(start) = rest.find(open) {
        out.push_str(&rest[..start]);
        let after_open = &rest[start + open.len_utf8()..];
        if let Some(end) = after_open.find(close) {
            let inner = after_open[..end].trim();
            let keep = VARIANT_KEYWORDS.iter().any(|kw| inner.contains(kw));
            if keep {
                out.push(' ');
                out.push_str(inner);
                out.push(' ');
            }
            rest = &after_open[end + close.len_utf8()..];
        } else {
            out.push_str(&rest[start..]);
            rest = "";
            break;
        }
    }
    out.push_str(rest);
    out
}

fn artist_overlap(imported: &[String], candidate: &[String]) -> f64 {
    if imported.is_empty() && candidate.is_empty() {
        return 1.0;
    }
    if imported.is_empty() || candidate.is_empty() {
        return 0.0;
    }

    let imp_norm: Vec<String> = imported
        .iter()
        .map(|a| tokenize(&fold_unicode_lower(a)).join(" "))
        .filter(|s| !s.is_empty())
        .collect();
    let cand_norm: Vec<String> = candidate
        .iter()
        .map(|a| tokenize(&fold_unicode_lower(a)).join(" "))
        .filter(|s| !s.is_empty())
        .collect();

    if imp_norm.is_empty() || cand_norm.is_empty() {
        return 0.0;
    }

    let mut total_best = 0.0;
    for ia in &imp_norm {
        let best = cand_norm
            .iter()
            .map(|ca| string_similarity(ia, ca))
            .fold(0.0_f64, f64::max);
        total_best += best;
    }

    total_best / imp_norm.len() as f64
}

fn string_similarity(a: &str, b: &str) -> f64 {
    if a.is_empty() && b.is_empty() {
        return 1.0;
    }
    if a.is_empty() || b.is_empty() {
        return 0.0;
    }
    if a == b {
        return 1.0;
    }

    let a_tokens: HashSet<String> = tokenize(a).into_iter().collect();
    let b_tokens: HashSet<String> = tokenize(b).into_iter().collect();

    if a_tokens.is_empty() || b_tokens.is_empty() {
        return 0.0;
    }

    let intersection = a_tokens.intersection(&b_tokens).count() as f64;
    let union = a_tokens.union(&b_tokens).count() as f64;
    intersection / union
}

fn tokenize(s: &str) -> Vec<String> {
    s.split(|c: char| !c.is_alphanumeric())
        .filter(|t| !t.is_empty())
        .map(ToString::to_string)
        .collect()
}

fn fold_unicode_lower(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for c in input.chars() {
        let folded = match c {
            'á' | 'à' | 'â' | 'ä' | 'ã' | 'å' | 'Á' | 'À' | 'Â' | 'Ä' | 'Ã' | 'Å' => {
                'a'
            }
            'é' | 'è' | 'ê' | 'ë' | 'É' | 'È' | 'Ê' | 'Ë' => 'e',
            'í' | 'ì' | 'î' | 'ï' | 'Í' | 'Ì' | 'Î' | 'Ï' => 'i',
            'ó' | 'ò' | 'ô' | 'ö' | 'õ' | 'ø' | 'Ó' | 'Ò' | 'Ô' | 'Ö' | 'Õ' | 'Ø' => {
                'o'
            }
            'ú' | 'ù' | 'û' | 'ü' | 'Ú' | 'Ù' | 'Û' | 'Ü' => 'u',
            'ñ' | 'Ñ' => 'n',
            'ç' | 'Ç' => 'c',
            'ý' | 'ÿ' | 'Ý' => 'y',
            '’' | '‘' => '\'',
            '“' | '”' => '"',
            '–' | '—' => '-',
            '\u{00a0}' => ' ',
            other => {
                for lc in other.to_lowercase() {
                    out.push(lc);
                }
                continue;
            }
        };
        out.push(folded);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn make_candidate(
        id: &str,
        title: &str,
        artists: &[&str],
        duration_ms: Option<u64>,
        isrc: Option<&str>,
    ) -> TrackMeta {
        TrackMeta {
            provider: ProviderId("ytmusic".to_string()),
            provider_track_id: ProviderTrackId(id.to_string()),
            title: title.to_string(),
            artists: artists
                .iter()
                .map(|a| ArtistRef {
                    id: None,
                    name: (*a).to_string(),
                })
                .collect(),
            album: None,
            album_id: None,
            duration_ms,
            artwork_url: None,
            explicit: false,
            isrc: isrc.map(ToString::to_string),
        }
    }

    #[test]
    fn test_parse_spotify_playlist_id() {
        assert_eq!(
            parse_spotify_playlist_id(
                "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123"
            ),
            Some("37i9dQZF1DXcBWIGoYBM5M".to_string())
        );
        assert_eq!(
            parse_spotify_playlist_id("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"),
            Some("37i9dQZF1DXcBWIGoYBM5M".to_string())
        );
        assert_eq!(
            parse_spotify_playlist_id("  37i9dQZF1DXcBWIGoYBM5M  "),
            Some("37i9dQZF1DXcBWIGoYBM5M".to_string())
        );
        assert_eq!(parse_spotify_playlist_id("short_id"), None);
        assert_eq!(
            parse_spotify_playlist_id("https://open.spotify.com/track/37i9dQZF1DXcBWIGoYBM5M"),
            None
        );
    }

    #[test]
    fn test_parse_spotify_embed_html() {
        let html = r#"
        <!doctype html>
        <html>
          <head><title>Embed</title></head>
          <body>
            <script id="__NEXT_DATA__" type="application/json">{
              "props": {
                "pageProps": {
                  "state": {
                    "data": {
                      "entity": {
                        "name": "Late Night Coding",
                        "trackList": [
                          {
                            "title": "Midnight City",
                            "subtitle": "M83",
                            "duration": 243960,
                            "album": "Hurry Up, We're Dreaming",
                            "isrc": "FR9W11101122"
                          },
                          {
                            "title": "Resonance",
                            "subtitle": "HOME, Synthwave Collective",
                            "duration": 212000
                          }
                        ]
                      }
                    }
                  }
                }
              }
            }</script>
          </body>
        </html>
        "#;

        let (title, tracks) = parse_spotify_embed_html(html).expect("embed HTML should parse");
        assert_eq!(title, "Late Night Coding");
        assert_eq!(tracks.len(), 2);
        assert_eq!(tracks[0].title, "Midnight City");
        assert_eq!(tracks[0].artists, vec!["M83"]);
        assert_eq!(tracks[0].duration_ms, Some(243960));
        assert_eq!(tracks[0].isrc.as_deref(), Some("FR9W11101122"));
        assert_eq!(tracks[1].artists, vec!["HOME", "Synthwave Collective"]);
    }

    #[test]
    fn test_parse_spotify_csv_with_quotes_and_commas() {
        let csv = "\u{feff}Track URI,Track Name,Artist Name(s),Album Name,Duration (ms),ISRC\r\n\
                   spotify:track:1,\"Hello, World (feat. Someone)\",\"Artist One, Artist Two\",\"Greatest, Hits\",215000,USRC12345678\r\n\
                   spotify:track:2,\"Quoted \"\"Title\"\"\",Solo Artist,Single,180000,\r\n";

        let tracks = parse_spotify_csv(csv);
        assert_eq!(tracks.len(), 2);
        assert_eq!(tracks[0].title, "Hello, World (feat. Someone)");
        assert_eq!(tracks[0].artists, vec!["Artist One", "Artist Two"]);
        assert_eq!(tracks[0].album.as_deref(), Some("Greatest, Hits"));
        assert_eq!(tracks[0].duration_ms, Some(215000));
        assert_eq!(tracks[0].isrc.as_deref(), Some("USRC12345678"));

        assert_eq!(tracks[1].title, "Quoted \"Title\"");
        assert_eq!(tracks[1].artists, vec!["Solo Artist"]);
        assert_eq!(tracks[1].isrc, None);
    }

    #[test]
    fn test_pick_best_match_accepts_clean_and_rejects_remix_or_live() {
        let imported = ImportedTrack {
            title: "Blinding Lights (2020 Remastered)".to_string(),
            artists: vec!["The Weeknd".to_string()],
            album: Some("After Hours".to_string()),
            duration_ms: Some(200_040),
            isrc: None,
        };

        let remix = make_candidate(
            "1",
            "Blinding Lights (Slowed + Reverb Remix)",
            &["The Weeknd"],
            Some(220_000),
            None,
        );
        let live = make_candidate(
            "2",
            "Blinding Lights - Live at Wembley",
            &["The Weeknd"],
            Some(210_000),
            None,
        );
        let clean = make_candidate(
            "3",
            "Blinding Lights (Official Audio)",
            &["The Weeknd"],
            Some(201_500),
            None,
        );

        let (matched, conf, score) =
            pick_best_match(&imported, &[remix.clone(), live.clone(), clean]);
        assert_eq!(conf, MatchConfidence::AutoAccepted);
        assert!(score >= 0.80, "expected score >= 0.80, got {score}");
        assert_eq!(
            matched.as_ref().map(|m| m.provider_track_id.0.as_str()),
            Some("3")
        );

        // When only remix/live variants exist, they should be rejected (Failed).
        let (rejected, rej_conf, rej_score) = pick_best_match(&imported, &[remix, live]);
        assert_eq!(rej_conf, MatchConfidence::Failed);
        assert!(rejected.is_none());
        assert!(
            rej_score < 0.50,
            "expected rejected score < 0.50, got {rej_score}"
        );
    }
}
