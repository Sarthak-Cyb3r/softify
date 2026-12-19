//! YouTube Music `MusicProvider` (fallback provider).
//! Supports `WEB_REMIX` search, InnerTube `player` (with optional user cookie/auth),
//! and optional Piped instance fallback when InnerTube returns `LOGIN_REQUIRED`.

use async_trait::async_trait;
use reqwest::Client;
use serde_json::{json, Value};
use sfy_domain::{
    AlbumMeta, ArtistMeta, ArtistRef, BitrateSource, Codec, Container, Cursor, Page,
    ProviderAlbumId, ProviderArtistId, ProviderCapabilities, ProviderError, ProviderId,
    ProviderPlaylistId, ProviderTrackId, SearchPage, SearchQuery, StreamCandidate, TrackMeta,
};
use sfy_ports::MusicProvider;

#[derive(Debug, Clone, Default)]
pub struct YtMusicConfig {
    /// Optional user-provided Cookie header for authenticated YouTube Music playback/library.
    pub cookie: Option<String>,
    /// Optional Piped API base URLs used as fallback when unauthenticated InnerTube returns `LOGIN_REQUIRED`.
    pub piped_instances: Vec<String>,
}

pub struct YtMusicProvider {
    client: Client,
    config: YtMusicConfig,
    stream_cache: std::sync::Mutex<
        std::collections::HashMap<String, (std::time::Instant, Vec<StreamCandidate>)>,
    >,
}

impl Default for YtMusicProvider {
    fn default() -> Self {
        Self::new(YtMusicConfig::default())
    }
}

impl YtMusicProvider {
    pub fn new(config: YtMusicConfig) -> Self {
        let client = Client::builder()
            .user_agent(
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/125.0.0.0 Safari/537.36",
            )
            .build()
            .expect("reqwest client");
        Self {
            client,
            config,
            stream_cache: std::sync::Mutex::new(std::collections::HashMap::new()),
        }
    }

    async fn post_innertube(&self, path: &str, body: &Value) -> Result<Value, ProviderError> {
        let url = format!("https://music.youtube.com/youtubei/v1/{path}?prettyPrint=false");
        let mut req = self
            .client
            .post(url)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .json(body);
        if let Some(cookie) = &self.config.cookie {
            if !cookie.trim().is_empty() {
                req = req.header("Cookie", cookie.trim());
            }
        }
        let resp = req
            .send()
            .await
            .map_err(|e| ProviderError::Network(e.to_string()))?;
        let status = resp.status().as_u16();
        if status == 429 {
            return Err(ProviderError::RateLimited);
        }
        if status == 403 {
            return Err(ProviderError::Blocked);
        }
        if !(200..300).contains(&status) {
            return Err(ProviderError::Network(format!("HTTP {status}")));
        }
        resp.json::<Value>()
            .await
            .map_err(|e| ProviderError::UpstreamChanged(e.to_string()))
    }
}

fn parse_duration_text(text: &str) -> Option<u64> {
    let parts: Vec<u64> = text
        .trim()
        .split(':')
        .map(|p| p.trim().parse::<u64>().ok())
        .collect::<Option<Vec<_>>>()?;
    let secs = match parts.as_slice() {
        [m, s] => m * 60 + s,
        [h, m, s] => h * 3600 + m * 60 + s,
        _ => return None,
    };
    Some(secs * 1000)
}

fn collect_renderers<'a>(v: &'a Value, out: &mut Vec<&'a Value>) {
    match v {
        Value::Object(map) => {
            if let Some(r) = map.get("musicResponsiveListItemRenderer") {
                out.push(r);
            }
            for val in map.values() {
                collect_renderers(val, out);
            }
        }
        Value::Array(arr) => {
            for val in arr {
                collect_renderers(val, out);
            }
        }
        _ => {}
    }
}

fn run_text(renderer: &Value, col_idx: usize) -> Vec<String> {
    renderer
        .pointer(&format!(
            "/flexColumns/{col_idx}/musicResponsiveListItemFlexColumnRenderer/text/runs"
        ))
        .and_then(|v| v.as_array())
        .map(|runs| {
            runs.iter()
                .filter_map(|r| r.get("text").and_then(|t| t.as_str()).map(str::to_string))
                .collect()
        })
        .unwrap_or_default()
}

pub fn parse_search_results(v: &Value, limit: usize) -> Vec<TrackMeta> {
    let mut renderers = Vec::new();
    collect_renderers(v, &mut renderers);
    let mut tracks = Vec::new();

    for r in renderers {
        if tracks.len() >= limit {
            break;
        }
        let video_id = r
            .pointer("/playlistItemData/videoId")
            .or_else(|| {
                r.pointer("/overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint/videoId")
            })
            .and_then(|v| v.as_str())
            .map(str::to_string);
        let Some(video_id) = video_id else {
            continue;
        };

        let title = run_text(r, 0).into_iter().next().unwrap_or_default();
        if title.is_empty() {
            continue;
        }
        let meta_runs = run_text(r, 1);
        let mut segments: Vec<String> = Vec::new();
        let mut current = String::new();
        for token in &meta_runs {
            let trimmed = token.trim();
            if trimmed == "•" {
                let seg = current.trim().to_string();
                if !seg.is_empty() && seg != "Song" && seg != "Video" {
                    segments.push(seg);
                }
                current.clear();
            } else {
                current.push_str(token);
            }
        }
        let tail = current.trim().to_string();
        if !tail.is_empty() && tail != "Song" && tail != "Video" {
            segments.push(tail);
        }

        let mut artists = Vec::new();
        let mut album = None;
        let mut duration_ms = None;
        for seg in segments {
            if let Some(d) = parse_duration_text(&seg) {
                duration_ms = Some(d);
            } else if artists.is_empty() {
                for part in seg.split([',', '&']) {
                    let name = part.trim();
                    if !name.is_empty() {
                        artists.push(ArtistRef {
                            id: None,
                            name: name.to_string(),
                        });
                    }
                }
            } else if album.is_none() {
                album = Some(seg);
            }
        }

        let artwork_url = r
            .pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails")
            .and_then(|v| v.as_array())
            .and_then(|arr| arr.last())
            .and_then(|t| t.get("url"))
            .and_then(|u| u.as_str())
            .map(str::to_string);

        tracks.push(TrackMeta {
            provider: ProviderId("ytmusic".into()),
            provider_track_id: ProviderTrackId(video_id),
            title,
            artists,
            album,
            album_id: None,
            duration_ms,
            artwork_url,
            explicit: false,
            isrc: None,
        });
    }
    tracks
}

fn parse_mime_codec(mime: &str) -> (Codec, Container) {
    let lower = mime.to_lowercase();
    let container = if lower.contains("audio/webm") {
        Container::Webm
    } else if lower.contains("audio/mp4") {
        Container::Mp4
    } else {
        Container::Unknown
    };
    let codec = if lower.contains("opus") {
        Codec::Opus
    } else if lower.contains("mp4a") {
        Codec::Aac
    } else if lower.contains("vorbis") {
        Codec::Vorbis
    } else {
        Codec::Unknown
    };
    (codec, container)
}

fn extract_expire_param(url: &str) -> Option<u64> {
    url.split(['?', '&'])
        .find_map(|kv| kv.strip_prefix("expire="))
        .and_then(|v| v.parse::<u64>().ok())
}

fn collect_panel_renderers<'a>(v: &'a Value, out: &mut Vec<&'a Value>) {
    match v {
        Value::Object(map) => {
            if let Some(r) = map.get("playlistPanelVideoRenderer") {
                out.push(r);
            }
            for val in map.values() {
                collect_panel_renderers(val, out);
            }
        }
        Value::Array(arr) => {
            for val in arr {
                collect_panel_renderers(val, out);
            }
        }
        _ => {}
    }
}

pub fn parse_next_radio(v: &Value, seed_video_id: &str) -> Vec<TrackMeta> {
    let mut renderers = Vec::new();
    collect_panel_renderers(v, &mut renderers);
    let mut out = Vec::new();
    for r in renderers {
        let Some(video_id) = r.get("videoId").and_then(|s| s.as_str()) else {
            continue;
        };
        if video_id == seed_video_id {
            continue;
        }
        let title = r
            .pointer("/title/runs/0/text")
            .and_then(|s| s.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if title.is_empty() {
            continue;
        }
        let artist_name = r
            .pointer("/longBylineText/runs/0/text")
            .or_else(|| r.pointer("/shortBylineText/runs/0/text"))
            .and_then(|s| s.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        let duration_ms = r
            .pointer("/lengthText/runs/0/text")
            .and_then(|s| s.as_str())
            .and_then(parse_duration_text);
        let artwork_url = r
            .pointer("/thumbnail/thumbnails")
            .and_then(|a| a.as_array())
            .and_then(|arr| arr.last())
            .and_then(|t| t.get("url"))
            .and_then(|u| u.as_str())
            .map(str::to_string);
        out.push(TrackMeta {
            provider: ProviderId("ytmusic".into()),
            provider_track_id: ProviderTrackId(video_id.to_string()),
            title,
            artists: if artist_name.is_empty() {
                vec![]
            } else {
                vec![ArtistRef {
                    id: None,
                    name: artist_name,
                }]
            },
            album: None,
            album_id: None,
            duration_ms,
            artwork_url,
            explicit: false,
            isrc: None,
        });
    }
    out
}

pub fn parse_player_response(v: &Value) -> Result<Vec<StreamCandidate>, ProviderError> {
    let status = v
        .pointer("/playabilityStatus/status")
        .and_then(|s| s.as_str())
        .unwrap_or("UNKNOWN");
    if status == "LOGIN_REQUIRED" {
        return Err(ProviderError::Blocked);
    }
    if status == "ERROR" || status == "UNPLAYABLE" {
        return Err(ProviderError::NotFound);
    }

    let formats = v
        .pointer("/streamingData/adaptiveFormats")
        .and_then(|f| f.as_array())
        .ok_or_else(|| {
            ProviderError::UpstreamChanged("missing streamingData.adaptiveFormats".into())
        })?;

    let mut out = Vec::new();
    for f in formats {
        let mime = f.get("mimeType").and_then(|m| m.as_str()).unwrap_or("");
        if !mime.starts_with("audio/") {
            continue;
        }
        let Some(url) = f.get("url").and_then(|u| u.as_str()) else {
            continue;
        };
        let (codec, container) = parse_mime_codec(mime);
        let bitrate_kbps = f
            .get("bitrate")
            .and_then(|b| b.as_u64())
            .map(|b| (b / 1000) as u32);
        let sample_rate_hz = f
            .get("audioSampleRate")
            .and_then(|s| s.as_str())
            .and_then(|s| s.parse::<u32>().ok());
        out.push(StreamCandidate {
            url: url.to_string(),
            expires_at_unix: extract_expire_param(url),
            codec,
            container,
            bitrate_kbps,
            bitrate_source: if bitrate_kbps.is_some() {
                BitrateSource::Declared
            } else {
                BitrateSource::Unknown
            },
            sample_rate_hz,
            bit_depth: None,
            headers: vec![
                (
                    "User-Agent".into(),
                    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36".into(),
                ),
                ("Referer".into(), "https://music.youtube.com/".into()),
                ("Origin".into(), "https://music.youtube.com".into()),
            ],
            needs_refresh: true,
        });
    }

    if out.is_empty() {
        return Err(ProviderError::Blocked);
    }
    Ok(out)
}

pub fn parse_piped_streams(v: &Value) -> Result<Vec<StreamCandidate>, ProviderError> {
    let arr = v
        .get("audioStreams")
        .and_then(|a| a.as_array())
        .ok_or_else(|| ProviderError::UpstreamChanged("missing audioStreams".into()))?;
    let mut out = Vec::new();
    for s in arr {
        let Some(url) = s.get("url").and_then(|u| u.as_str()) else {
            continue;
        };
        let mime = s.get("mimeType").and_then(|m| m.as_str()).unwrap_or("");
        let (codec, container) = parse_mime_codec(mime);
        let bitrate_kbps = s
            .get("bitrate")
            .and_then(|b| b.as_u64())
            .map(|b| (b / 1000) as u32);
        out.push(StreamCandidate {
            url: url.to_string(),
            expires_at_unix: extract_expire_param(url),
            codec,
            container,
            bitrate_kbps,
            bitrate_source: if bitrate_kbps.is_some() {
                BitrateSource::Declared
            } else {
                BitrateSource::Unknown
            },
            sample_rate_hz: None,
            bit_depth: None,
            headers: vec![],
            needs_refresh: true,
        });
    }
    if out.is_empty() {
        return Err(ProviderError::NotFound);
    }
    Ok(out)
}

#[async_trait]
impl MusicProvider for YtMusicProvider {
    fn id(&self) -> ProviderId {
        ProviderId("ytmusic".into())
    }

    fn capabilities(&self) -> ProviderCapabilities {
        ProviderCapabilities {
            max_known_bitrate_kbps: Some(256),
            supports_lossless: false,
            supports_radio: true,
            stable: false,
        }
    }

    async fn search(&self, q: &SearchQuery) -> Result<SearchPage, ProviderError> {
        let body = json!({
            "context": {
                "client": {
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20240610.01.00",
                    "hl": "en",
                    "gl": "IN"
                }
            },
            "query": q.text,
            "params": "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D"
        });
        let val = self.post_innertube("search", &body).await?;
        let mut items = parse_search_results(&val, q.limit.clamp(1, 50) as usize);
        if items.is_empty() {
            let fallback_body = json!({
                "context": {
                    "client": {
                        "clientName": "WEB_REMIX",
                        "clientVersion": "1.20240610.01.00",
                        "hl": "en",
                        "gl": "IN"
                    }
                },
                "query": q.text
            });
            if let Ok(fb_val) = self.post_innertube("search", &fallback_body).await {
                items = parse_search_results(&fb_val, q.limit.clamp(1, 50) as usize);
            }
        }
        Ok(Page {
            items,
            next: Cursor(None),
        })
    }

    async fn track(&self, id: &ProviderTrackId) -> Result<TrackMeta, ProviderError> {
        let body = json!({
            "context": {
                "client": {
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20240610.01.00",
                    "hl": "en",
                    "gl": "IN"
                }
            },
            "videoId": id.0
        });
        let val = self.post_innertube("player", &body).await?;
        let vd = val.get("videoDetails").ok_or(ProviderError::NotFound)?;
        let title = vd
            .get("title")
            .and_then(|v| v.as_str())
            .ok_or(ProviderError::NotFound)?
            .to_string();
        let author = vd
            .get("author")
            .and_then(|v| v.as_str())
            .map(|a| {
                vec![ArtistRef {
                    id: None,
                    name: a.to_string(),
                }]
            })
            .unwrap_or_default();
        let duration_ms = vd
            .get("lengthSeconds")
            .and_then(|v| v.as_str())
            .and_then(|s| s.parse::<u64>().ok())
            .map(|s| s * 1000);
        let artwork_url = vd
            .pointer("/thumbnail/thumbnails")
            .and_then(|v| v.as_array())
            .and_then(|arr| arr.last())
            .and_then(|t| t.get("url"))
            .and_then(|u| u.as_str())
            .map(str::to_string);

        Ok(TrackMeta {
            provider: self.id(),
            provider_track_id: id.clone(),
            title,
            artists: author,
            album: None,
            album_id: None,
            duration_ms,
            artwork_url,
            explicit: false,
            isrc: None,
        })
    }

    async fn album(&self, _id: &ProviderAlbumId) -> Result<AlbumMeta, ProviderError> {
        Err(ProviderError::Unsupported)
    }

    async fn artist(&self, _id: &ProviderArtistId) -> Result<ArtistMeta, ProviderError> {
        Err(ProviderError::Unsupported)
    }

    async fn playlist(
        &self,
        _id: &ProviderPlaylistId,
        _cursor: Cursor,
    ) -> Result<Page<TrackMeta>, ProviderError> {
        Err(ProviderError::Unsupported)
    }

    async fn resolve_streams(
        &self,
        id: &ProviderTrackId,
    ) -> Result<Vec<StreamCandidate>, ProviderError> {
        if let Ok(cache) = self.stream_cache.lock() {
            if let Some((ts, cands)) = cache.get(&id.0) {
                if ts.elapsed().as_secs() < 15 {
                    return Ok(cands.clone());
                }
            }
        }

        #[cfg(not(target_os = "android"))]
        if self.config.cookie.is_none() && self.config.piped_instances.is_empty() {
            if let Ok(cands) = resolve_via_ytdlp(&id.0).await {
                if let Ok(mut cache) = self.stream_cache.lock() {
                    cache.insert(id.0.clone(), (std::time::Instant::now(), cands.clone()));
                }
                return Ok(cands);
            }
        }

        let body = json!({
            "context": {
                "client": {
                    "clientName": "ANDROID_VR",
                    "clientVersion": "1.56.21",
                    "androidSdkVersion": 33,
                    "hl": "en",
                    "gl": "IN"
                }
            },
            "videoId": id.0,
            "contentCheckOk": true,
            "racyCheckOk": true
        });
        let last_err;
        match self.post_innertube("player", &body).await {
            Ok(v) => match parse_player_response(&v) {
                Ok(cands) => return Ok(cands),
                Err(err) => {
                    tracing::debug!(?err, "InnerTube player blocked/empty; trying fallbacks");
                    last_err = err;
                }
            },
            Err(err) => {
                tracing::debug!(?err, "InnerTube request failed; trying fallbacks");
                last_err = err;
            }
        }

        for base in &self.config.piped_instances {
            let url = format!("{}/streams/{}", base.trim_end_matches('/'), id.0);
            if let Ok(resp) = self.client.get(&url).send().await {
                if resp.status().is_success() {
                    if let Ok(v) = resp.json::<Value>().await {
                        if let Ok(cands) = parse_piped_streams(&v) {
                            return Ok(cands);
                        }
                    }
                }
            }
        }

        #[cfg(not(target_os = "android"))]
        if let Ok(cands) = resolve_via_ytdlp(&id.0).await {
            if let Ok(mut cache) = self.stream_cache.lock() {
                cache.insert(id.0.clone(), (std::time::Instant::now(), cands.clone()));
            }
            return Ok(cands);
        }

        Err(last_err)
    }

    async fn recommendations(&self, id: &ProviderTrackId) -> Result<Vec<TrackMeta>, ProviderError> {
        let body = json!({
            "context": {
                "client": {
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20240724.01.00",
                    "hl": "en",
                    "gl": "IN"
                }
            },
            "videoId": id.0,
            "playlistId": format!("RDAMVM{}", id.0)
        });
        let v = self.post_innertube("next", &body).await?;
        Ok(parse_next_radio(&v, &id.0))
    }
}

#[cfg(not(target_os = "android"))]
async fn resolve_via_ytdlp(video_id: &str) -> Result<Vec<StreamCandidate>, ProviderError> {
    let vid = video_id.to_string();
    tokio::task::spawn_blocking(move || {
        let watch_url = format!("https://music.youtube.com/watch?v={vid}");
        let output = std::process::Command::new("yt-dlp")
            .args([
                "-f",
                "140/251/bestaudio[ext=m4a]/bestaudio[acodec=opus]/bestaudio",
                "--extractor-args",
                "youtube:player_client=android_vr,web_music,mweb",
                "--print",
                "%(ext)s\t%(acodec)s\t%(abr)s\t%(asr)s\t%(url)s",
                "--no-playlist",
                "--no-warnings",
                &watch_url,
            ])
            .output()
            .map_err(|_| ProviderError::Blocked)?;
        if !output.status.success() {
            return Err(ProviderError::Blocked);
        }
        let line = String::from_utf8_lossy(&output.stdout);
        let parts: Vec<&str> = line.trim().split('\t').collect();
        if parts.len() < 5 {
            return Err(ProviderError::Blocked);
        }
        let ext = parts[0];
        let acodec = parts[1];
        let bitrate_kbps = parts[2].parse::<f64>().ok().map(|b| b.round() as u32);
        let sample_rate_hz = parts[3].parse::<u32>().ok();
        let url = parts[4].trim();
        if !url.starts_with("http") {
            return Err(ProviderError::Blocked);
        }
        let container = match ext {
            "webm" => Container::Webm,
            "m4a" | "mp4" => Container::Mp4,
            _ => Container::Unknown,
        };
        let codec = if acodec.contains("opus") {
            Codec::Opus
        } else if acodec.contains("mp4a") {
            Codec::Aac
        } else if acodec.contains("vorbis") {
            Codec::Vorbis
        } else {
            Codec::Unknown
        };
        Ok(vec![StreamCandidate {
            url: url.to_string(),
            expires_at_unix: extract_expire_param(url),
            codec,
            container,
            bitrate_kbps,
            bitrate_source: if bitrate_kbps.is_some() {
                BitrateSource::Declared
            } else {
                BitrateSource::Unknown
            },
            sample_rate_hz,
            bit_depth: None,
            headers: vec![
                (
                    "User-Agent".into(),
                    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36".into(),
                ),
                ("Referer".into(), "https://music.youtube.com/".into()),
                ("Origin".into(), "https://music.youtube.com".into()),
            ],
            needs_refresh: true,
        }])
    })
    .await
    .map_err(|_| ProviderError::Blocked)?
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn offline_fixtures_parse_search_player_and_piped() {
        let search: Value =
            serde_json::from_str(include_str!("../tests/fixtures/search.json")).unwrap();
        let tracks = parse_search_results(&search, 10);
        assert_eq!(tracks.len(), 1);
        assert_eq!(tracks[0].provider_track_id.0, "BciS5krYL80");
        assert_eq!(tracks[0].duration_ms, Some(391_000));

        let player_ok: Value =
            serde_json::from_str(include_str!("../tests/fixtures/player_ok.json")).unwrap();
        let streams = parse_player_response(&player_ok).unwrap();
        assert_eq!(streams.len(), 2);
        assert_eq!(streams[0].codec, Codec::Opus);
        assert_eq!(streams[0].container, Container::Webm);
        assert_eq!(streams[0].bitrate_kbps, Some(165));
        assert_eq!(streams[0].expires_at_unix, Some(1796800000));

        let login_req: Value =
            serde_json::from_str(include_str!("../tests/fixtures/player_login_required.json"))
                .unwrap();
        assert_eq!(
            parse_player_response(&login_req),
            Err(ProviderError::Blocked)
        );

        let piped: Value =
            serde_json::from_str(include_str!("../tests/fixtures/piped_streams.json")).unwrap();
        let p_streams = parse_piped_streams(&piped).unwrap();
        assert_eq!(p_streams[0].codec, Codec::Aac);
        assert_eq!(p_streams[0].bitrate_kbps, Some(128));
    }

    #[tokio::test]
    #[ignore]
    async fn live_resolve_tere_liye() {
        let p = YtMusicProvider::new(YtMusicConfig::default());
        let res = p
            .resolve_streams(&ProviderTrackId("5U5Ru0nTiUM".into()))
            .await;
        println!("LIVE YTMUSIC RESOLVE: {res:?}");
        assert!(res.is_ok(), "expected ok, got {res:?}");
    }
}
