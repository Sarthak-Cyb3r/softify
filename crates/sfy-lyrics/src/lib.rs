//! Lyrics sources, LRC/TTML parser, matcher, and cache orchestration (Phase 4).

use async_trait::async_trait;
use serde::{Deserialize, Serialize};
use sfy_domain::{TrackId, TrackMeta};
use sfy_ports::{CachedLyrics, Store};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum LyricsError {
    #[error("http error: {0}")]
    Http(String),
    #[error("parse error: {0}")]
    Parse(String),
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LyricLine {
    pub start_ms: u64,
    pub end_ms: Option<u64>,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LyricsDocument {
    pub source: String,
    pub lines: Vec<LyricLine>,
    pub plain_text: Option<String>,
    pub synced_lrc: Option<String>,
    pub offset_ms: i64,
    pub user_corrected: bool,
}

impl LyricsDocument {
    pub fn from_cached(cached: &CachedLyrics) -> Self {
        let lines = cached
            .synced_lrc
            .as_deref()
            .map(parse_lrc)
            .filter(|v| !v.is_empty())
            .unwrap_or_else(|| {
                cached
                    .plain_text
                    .as_deref()
                    .map(plain_lines)
                    .unwrap_or_default()
            });
        Self {
            source: cached.source.clone(),
            lines,
            plain_text: cached.plain_text.clone(),
            synced_lrc: cached.synced_lrc.clone(),
            offset_ms: cached.offset_ms,
            user_corrected: cached.user_corrected,
        }
    }

    pub fn is_synced(&self) -> bool {
        self.synced_lrc.is_some() && !self.lines.is_empty()
    }
}

fn plain_lines(text: &str) -> Vec<LyricLine> {
    text.lines()
        .map(str::trim)
        .filter(|l| !l.is_empty())
        .map(|l| LyricLine {
            start_ms: 0,
            end_ms: None,
            text: l.to_string(),
        })
        .collect()
}

/// Parse standard LRC (`[mm:ss.xx]`, `[mm:ss.xxx]`, `[mm:ss]`) including multi-timestamp lines.
pub fn parse_lrc(lrc: &str) -> Vec<LyricLine> {
    let mut out = Vec::new();
    for raw_line in lrc.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        let mut rest = line;
        let mut timestamps = Vec::new();
        while rest.starts_with('[') {
            let Some(close_idx) = rest.find(']') else {
                break;
            };
            let tag = &rest[1..close_idx];
            if let Some(ms) = parse_lrc_timestamp(tag) {
                timestamps.push(ms);
                rest = &rest[close_idx + 1..];
            } else {
                // Metadata tag like [ar:...], [ti:...], [offset:...]
                rest = "";
                break;
            }
        }
        if timestamps.is_empty() {
            continue;
        }
        let text = rest.trim().to_string();
        for ts in timestamps {
            out.push(LyricLine {
                start_ms: ts,
                end_ms: None,
                text: text.clone(),
            });
        }
    }
    out.sort_by_key(|l| l.start_ms);
    for i in 0..out.len().saturating_sub(1) {
        let next_start = out[i + 1].start_ms;
        out[i].end_ms = Some(next_start);
    }
    out
}

fn parse_lrc_timestamp(tag: &str) -> Option<u64> {
    let (mins_str, sec_part) = tag.split_once(':')?;
    let mins: u64 = mins_str.trim().parse().ok()?;
    let (secs_str, frac_ms) = if let Some((s, f)) = sec_part.split_once('.') {
        let f_trim = f.trim();
        let frac = match f_trim.len() {
            0 => 0,
            1 => f_trim.parse::<u64>().ok()? * 100,
            2 => f_trim.parse::<u64>().ok()? * 10,
            _ => f_trim[..3].parse::<u64>().ok()?,
        };
        (s, frac)
    } else {
        (sec_part, 0)
    };
    let secs: u64 = secs_str.trim().parse().ok()?;
    Some(mins * 60_000 + secs * 1_000 + frac_ms)
}

/// Parse TTML `<p begin="..." end="...">...</p>` blocks into timed `LyricLine`s.
pub fn parse_ttml(xml: &str) -> Vec<LyricLine> {
    let mut out = Vec::new();
    let mut cursor = xml;
    while let Some(p_start) = cursor.find("<p") {
        let after_p = &cursor[p_start..];
        let Some(open_end) = after_p.find('>') else {
            break;
        };
        let attrs = &after_p[..open_end];
        let body_start = &after_p[open_end + 1..];
        let Some(close_idx) = body_start.find("</p>") else {
            break;
        };
        let inner = &body_start[..close_idx];
        cursor = &body_start[close_idx + 4..];

        let begin = extract_attr(attrs, "begin").and_then(parse_ttml_time);
        let end = extract_attr(attrs, "end").and_then(parse_ttml_time);
        if let Some(start_ms) = begin {
            let text = strip_xml_tags(inner).trim().to_string();
            if !text.is_empty() {
                out.push(LyricLine {
                    start_ms,
                    end_ms: end,
                    text,
                });
            }
        }
    }
    out.sort_by_key(|l| l.start_ms);
    out
}

fn extract_attr<'a>(attrs: &'a str, name: &str) -> Option<&'a str> {
    let needle = format!("{name}=\"");
    let idx = attrs.find(&needle)?;
    let rest = &attrs[idx + needle.len()..];
    let end = rest.find('"')?;
    Some(&rest[..end])
}

fn parse_ttml_time(raw: &str) -> Option<u64> {
    let s = raw.trim();
    if let Some(ms_str) = s.strip_suffix("ms") {
        return ms_str.parse::<f64>().ok().map(|v| v.max(0.0) as u64);
    }
    if let Some(sec_str) = s.strip_suffix('s') {
        return sec_str
            .parse::<f64>()
            .ok()
            .map(|v| (v.max(0.0) * 1000.0).round() as u64);
    }
    let parts: Vec<&str> = s.split(':').collect();
    match parts.len() {
        1 => parts[0]
            .parse::<f64>()
            .ok()
            .map(|v| (v.max(0.0) * 1000.0).round() as u64),
        2 => {
            let m: f64 = parts[0].parse().ok()?;
            let sec: f64 = parts[1].parse().ok()?;
            Some(((m * 60.0 + sec).max(0.0) * 1000.0).round() as u64)
        }
        3 => {
            let h: f64 = parts[0].parse().ok()?;
            let m: f64 = parts[1].parse().ok()?;
            let sec: f64 = parts[2].parse().ok()?;
            Some(((h * 3600.0 + m * 60.0 + sec).max(0.0) * 1000.0).round() as u64)
        }
        _ => None,
    }
}

fn strip_xml_tags(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut in_tag = false;
    for ch in input.chars() {
        match ch {
            '<' => in_tag = true,
            '>' => in_tag = false,
            _ if !in_tag => out.push(ch),
            _ => {}
        }
    }
    out.replace("&amp;", "&")
        .replace("&apos;", "'")
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

pub fn format_lrc(lines: &[LyricLine]) -> String {
    let mut out = String::new();
    for line in lines {
        let mins = line.start_ms / 60_000;
        let secs = (line.start_ms % 60_000) / 1_000;
        let centis = (line.start_ms % 1_000) / 10;
        out.push_str(&format!(
            "[{:02}:{:02}.{:02}] {}\n",
            mins, secs, centis, line.text
        ));
    }
    out
}

/// Binary-search active lyric line for `position_ms` + `offset_ms`.
pub fn active_line_index(lines: &[LyricLine], position_ms: u64, offset_ms: i64) -> Option<usize> {
    if lines.is_empty() {
        return None;
    }
    let effective = (position_ms as i64).saturating_add(offset_ms);
    if effective < 0 {
        return None;
    }
    let target = effective as u64;
    if target < lines[0].start_ms {
        return None;
    }
    let idx = lines.partition_point(|l| l.start_ms <= target);
    idx.checked_sub(1)
}

#[derive(Debug, Clone)]
pub struct LyricsCandidate {
    pub source: String,
    pub track_name: String,
    pub artist_name: String,
    pub album_name: Option<String>,
    pub duration_secs: Option<f64>,
    pub synced_lrc: Option<String>,
    pub plain_lyrics: Option<String>,
    pub ttml: Option<String>,
}

fn normalize_text(s: &str) -> String {
    s.to_lowercase()
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() { c } else { ' ' })
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

/// Score a lyrics candidate against `TrackMeta` (title + artist + album + duration).
pub fn score_candidate(meta: &TrackMeta, cand: &LyricsCandidate) -> i32 {
    let mut score = 0i32;
    let target_title = normalize_text(&clean_track_title(&meta.title));
    let cand_title = normalize_text(&clean_track_title(&cand.track_name));
    if !target_title.is_empty() && target_title == cand_title {
        score += 50;
    } else if !target_title.is_empty()
        && (cand_title.contains(&target_title) || target_title.contains(&cand_title))
    {
        score += 25;
    } else {
        score -= 40;
    }

    let cand_artist = normalize_text(&cand.artist_name);
    let any_target_artist = meta
        .artists
        .iter()
        .map(|a| normalize_text(&a.name))
        .filter(|a| !a.is_empty())
        .collect::<Vec<_>>();
    if !any_target_artist.is_empty() {
        let primary_match = cand_artist.contains(&any_target_artist[0]);
        let any_match = any_target_artist.iter().any(|a| cand_artist.contains(a));
        if primary_match {
            score += 35;
        } else if any_match {
            score += 25;
        } else {
            score -= 35;
        }
    }

    if let (Some(a1), Some(a2)) = (&meta.album, &cand.album_name) {
        let na1 = normalize_text(a1);
        let na2 = normalize_text(a2);
        if !na1.is_empty() && na1 == na2 {
            score += 15;
        }
    }

    if let (Some(d_ms), Some(c_sec)) = (meta.duration_ms, cand.duration_secs) {
        let d_sec = d_ms as f64 / 1000.0;
        let diff = (d_sec - c_sec).abs();
        if diff <= 2.0 {
            score += 30;
        } else if diff <= 5.0 {
            score += 15;
        } else if diff > 15.0 {
            score -= 50;
        }
    }

    if cand
        .synced_lrc
        .as_deref()
        .is_some_and(|s| !s.trim().is_empty())
        || cand.ttml.as_deref().is_some_and(|s| !s.trim().is_empty())
    {
        score += 20;
    }
    score
}

#[async_trait]
pub trait LyricsSource: Send + Sync {
    fn id(&self) -> &'static str;
    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError>;
}

pub struct LrcLibSource {
    client: reqwest::Client,
    base_url: String,
}

impl Default for LrcLibSource {
    fn default() -> Self {
        Self::new("https://lrclib.net")
    }
}

impl LrcLibSource {
    pub fn new(base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .user_agent("Softify/5.0.0 (https://github.com/Sarthak-Cyb3r/softify)")
            .timeout(Duration::from_secs(6))
            .build()
            .unwrap_or_default();
        Self {
            client,
            base_url: base_url.into(),
        }
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct LrcLibRecord {
    track_name: Option<String>,
    artist_name: Option<String>,
    album_name: Option<String>,
    duration: Option<f64>,
    synced_lyrics: Option<String>,
    plain_lyrics: Option<String>,
    instrumental: Option<bool>,
}

impl LrcLibRecord {
    fn into_candidate(
        self,
        fallback_title: &str,
        fallback_artist: &str,
    ) -> Option<LyricsCandidate> {
        if self.instrumental.unwrap_or(false) {
            return None;
        }
        let has_synced = self
            .synced_lyrics
            .as_deref()
            .is_some_and(|s| !s.trim().is_empty());
        let has_plain = self
            .plain_lyrics
            .as_deref()
            .is_some_and(|s| !s.trim().is_empty());
        if !has_synced && !has_plain {
            return None;
        }
        Some(LyricsCandidate {
            source: "lrclib".into(),
            track_name: self
                .track_name
                .unwrap_or_else(|| fallback_title.to_string()),
            artist_name: self
                .artist_name
                .unwrap_or_else(|| fallback_artist.to_string()),
            album_name: self.album_name,
            duration_secs: self.duration,
            synced_lrc: self.synced_lyrics,
            plain_lyrics: self.plain_lyrics,
            ttml: None,
        })
    }
}

#[async_trait]
impl LyricsSource for LrcLibSource {
    fn id(&self) -> &'static str {
        "lrclib"
    }

    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        let artist = meta
            .artists
            .first()
            .map(|a| a.name.as_str())
            .unwrap_or_default();
        if meta.title.trim().is_empty() || artist.trim().is_empty() {
            return Ok(None);
        }

        let mut params = vec![
            ("track_name", meta.title.clone()),
            ("artist_name", artist.to_string()),
        ];
        if let Some(album) = &meta.album {
            if !album.trim().is_empty() {
                params.push(("album_name", album.clone()));
            }
        }
        if let Some(dur_ms) = meta.duration_ms {
            params.push(("duration", ((dur_ms + 500) / 1000).to_string()));
        }

        let get_url = format!("{}/api/get", self.base_url.trim_end_matches('/'));
        if let Ok(resp) = self.client.get(&get_url).query(&params).send().await {
            if resp.status().is_success() {
                if let Ok(rec) = resp.json::<LrcLibRecord>().await {
                    if let Some(cand) = rec.into_candidate(&meta.title, artist) {
                        if score_candidate(meta, &cand) >= 35 {
                            return Ok(Some(cand));
                        }
                    }
                }
            }
        }

        let search_url = format!("{}/api/search", self.base_url.trim_end_matches('/'));
        let resp = self
            .client
            .get(&search_url)
            .query(&[("track_name", meta.title.as_str()), ("artist_name", artist)])
            .send()
            .await
            .map_err(|e| LyricsError::Http(e.to_string()))?;
        if !resp.status().is_success() {
            return Ok(None);
        }
        let records: Vec<LrcLibRecord> = resp
            .json()
            .await
            .map_err(|e| LyricsError::Parse(e.to_string()))?;
        let best = records
            .into_iter()
            .filter_map(|r| r.into_candidate(&meta.title, artist))
            .map(|c| {
                let s = score_candidate(meta, &c);
                (s, c)
            })
            .filter(|(s, _)| *s >= 35)
            .max_by_key(|(s, _)| *s)
            .map(|(_, c)| c);
        Ok(best)
    }
}

pub struct BetterLyricsSource {
    client: reqwest::Client,
    base_url: String,
}

impl Default for BetterLyricsSource {
    fn default() -> Self {
        Self::new("https://lyrics-api.boidu.dev")
    }
}

impl BetterLyricsSource {
    pub fn new(base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .user_agent("Softify/5.0.0")
            .timeout(Duration::from_secs(6))
            .build()
            .unwrap_or_default();
        Self {
            client,
            base_url: base_url.into(),
        }
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct BetterLyricsResponse {
    ttml: Option<String>,
    lrc: Option<String>,
    synced_lyrics: Option<String>,
    plain_lyrics: Option<String>,
    lyrics: Option<String>,
}

#[async_trait]
impl LyricsSource for BetterLyricsSource {
    fn id(&self) -> &'static str {
        "betterlyrics"
    }

    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        let artist = meta
            .artists
            .first()
            .map(|a| a.name.as_str())
            .unwrap_or_default();
        if meta.title.trim().is_empty() || artist.trim().is_empty() {
            return Ok(None);
        }
        let url = format!("{}/getLyrics", self.base_url.trim_end_matches('/'));
        let mut req = self
            .client
            .get(&url)
            .query(&[("s", meta.title.as_str()), ("a", artist)]);
        if let Some(dur_ms) = meta.duration_ms {
            req = req.query(&[("d", ((dur_ms + 500) / 1000).to_string())]);
        }
        let resp = req
            .send()
            .await
            .map_err(|e| LyricsError::Http(e.to_string()))?;
        if !resp.status().is_success() {
            return Ok(None);
        }
        let body: BetterLyricsResponse = resp
            .json()
            .await
            .map_err(|e| LyricsError::Parse(e.to_string()))?;
        let ttml = body.ttml.filter(|s| !s.trim().is_empty());
        let lrc = body
            .synced_lyrics
            .or(body.lrc)
            .filter(|s| !s.trim().is_empty());
        let plain = body
            .plain_lyrics
            .or(body.lyrics)
            .filter(|s| !s.trim().is_empty());
        if ttml.is_none() && lrc.is_none() && plain.is_none() {
            return Ok(None);
        }
        Ok(Some(LyricsCandidate {
            source: "betterlyrics".into(),
            track_name: meta.title.clone(),
            artist_name: artist.to_string(),
            album_name: meta.album.clone(),
            duration_secs: meta.duration_ms.map(|d| d as f64 / 1000.0),
            synced_lrc: lrc,
            plain_lyrics: plain,
            ttml,
        }))
    }
}

pub struct NetEaseLyricsSource {
    client: reqwest::Client,
    base_url: String,
}

impl Default for NetEaseLyricsSource {
    fn default() -> Self {
        Self::new("https://music.163.com")
    }
}

impl NetEaseLyricsSource {
    pub fn new(base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .user_agent("Softify/5.0.0 (https://github.com/Sarthak-Cyb3r/softify)")
            .timeout(Duration::from_secs(6))
            .build()
            .unwrap_or_default();
        Self {
            client,
            base_url: base_url.into(),
        }
    }
}

#[derive(Debug, Deserialize)]
struct NetEaseSearchResponse {
    result: Option<NetEaseSearchResult>,
}

#[derive(Debug, Deserialize)]
struct NetEaseSearchResult {
    #[serde(default)]
    songs: Vec<NetEaseSong>,
}

#[derive(Debug, Deserialize)]
struct NetEaseSong {
    id: u64,
    #[serde(default)]
    name: String,
    #[serde(default)]
    artists: Vec<NetEaseArtist>,
    album: Option<NetEaseAlbum>,
    duration: Option<u64>,
}

#[derive(Debug, Deserialize)]
struct NetEaseArtist {
    #[serde(default)]
    name: String,
}

#[derive(Debug, Deserialize)]
struct NetEaseAlbum {
    #[serde(default)]
    name: String,
}

#[derive(Debug, Deserialize)]
struct NetEaseLyricResponse {
    lrc: Option<NetEaseLyricBlock>,
}

#[derive(Debug, Deserialize)]
struct NetEaseLyricBlock {
    lyric: Option<String>,
}

#[async_trait]
impl LyricsSource for NetEaseLyricsSource {
    fn id(&self) -> &'static str {
        "netease"
    }

    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        let artist = meta
            .artists
            .first()
            .map(|a| a.name.as_str())
            .unwrap_or_default();
        if meta.title.trim().is_empty() || artist.trim().is_empty() {
            return Ok(None);
        }

        let base = self.base_url.trim_end_matches('/');
        let search_url = format!("{base}/api/search/get/web");
        let query = format!("{} {}", meta.title.trim(), artist.trim());
        let resp = self
            .client
            .get(&search_url)
            .header("Referer", "https://music.163.com/")
            .query(&[("s", query.as_str()), ("type", "1"), ("limit", "3")])
            .send()
            .await
            .map_err(|e| LyricsError::Http(e.to_string()))?;

        if !resp.status().is_success() {
            return Ok(None);
        }

        let search: NetEaseSearchResponse = resp
            .json()
            .await
            .map_err(|e| LyricsError::Parse(e.to_string()))?;
        let songs = search.result.map(|r| r.songs).unwrap_or_default();
        if songs.is_empty() {
            return Ok(None);
        }

        let mut scored_songs: Vec<(i32, NetEaseSong)> = songs
            .into_iter()
            .map(|song| {
                let song_artist = song
                    .artists
                    .iter()
                    .map(|a| a.name.as_str())
                    .filter(|s| !s.is_empty())
                    .collect::<Vec<_>>()
                    .join(", ");
                let probe = LyricsCandidate {
                    source: "netease".into(),
                    track_name: song.name.clone(),
                    artist_name: song_artist,
                    album_name: song.album.as_ref().map(|a| a.name.clone()),
                    duration_secs: song.duration.map(|ms| ms as f64 / 1000.0),
                    synced_lrc: None,
                    plain_lyrics: None,
                    ttml: None,
                };
                (score_candidate(meta, &probe), song)
            })
            .collect();
        scored_songs.sort_by_key(|a| std::cmp::Reverse(a.0));

        for (_base_score, song) in scored_songs {
            let lyric_url = format!("{base}/api/song/lyric");
            let id_str = song.id.to_string();
            let lyric_resp = match self
                .client
                .get(&lyric_url)
                .header("Referer", "https://music.163.com/")
                .query(&[("id", id_str.as_str()), ("lv", "1"), ("tv", "-1")])
                .send()
                .await
            {
                Ok(r) if r.status().is_success() => r,
                _ => continue,
            };

            let Ok(lyric_body) = lyric_resp.json::<NetEaseLyricResponse>().await else {
                continue;
            };
            let Some(raw_lyric) = lyric_body
                .lrc
                .and_then(|b| b.lyric)
                .filter(|s| !s.trim().is_empty())
            else {
                continue;
            };

            let has_synced = !parse_lrc(&raw_lyric).is_empty();
            let song_artist = song
                .artists
                .iter()
                .map(|a| a.name.as_str())
                .filter(|s| !s.is_empty())
                .collect::<Vec<_>>()
                .join(", ");
            let cand = LyricsCandidate {
                source: "netease".into(),
                track_name: if song.name.is_empty() {
                    meta.title.clone()
                } else {
                    song.name
                },
                artist_name: if song_artist.is_empty() {
                    artist.to_string()
                } else {
                    song_artist
                },
                album_name: song.album.map(|a| a.name).filter(|s| !s.is_empty()),
                duration_secs: song.duration.map(|ms| ms as f64 / 1000.0),
                synced_lrc: if has_synced {
                    Some(raw_lyric.clone())
                } else {
                    None
                },
                plain_lyrics: if has_synced { None } else { Some(raw_lyric) },
                ttml: None,
            };
            if score_candidate(meta, &cand) >= 35 {
                return Ok(Some(cand));
            }
        }

        Ok(None)
    }
}

pub struct LyricsOvhSource {
    client: reqwest::Client,
    base_url: String,
}

impl Default for LyricsOvhSource {
    fn default() -> Self {
        Self::new("https://api.lyrics.ovh")
    }
}

impl LyricsOvhSource {
    pub fn new(base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .user_agent("Softify/5.0.0 (https://github.com/Sarthak-Cyb3r/softify)")
            .timeout(Duration::from_secs(6))
            .build()
            .unwrap_or_default();
        Self {
            client,
            base_url: base_url.into(),
        }
    }
}

#[derive(Debug, Deserialize)]
struct LyricsOvhResponse {
    lyrics: Option<String>,
}

#[async_trait]
impl LyricsSource for LyricsOvhSource {
    fn id(&self) -> &'static str {
        "lyricsovh"
    }

    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        let artist = meta
            .artists
            .first()
            .map(|a| a.name.as_str())
            .unwrap_or_default()
            .trim();
        let title = meta.title.trim();
        if title.is_empty() || artist.is_empty() {
            return Ok(None);
        }

        let base = format!("{}/v1", self.base_url.trim_end_matches('/'));
        let mut url = reqwest::Url::parse(&base).map_err(|e| LyricsError::Http(e.to_string()))?;
        {
            let mut segments = url
                .path_segments_mut()
                .map_err(|_| LyricsError::Http("invalid base url".into()))?;
            segments.push(artist);
            segments.push(title);
        }

        let resp = self
            .client
            .get(url)
            .send()
            .await
            .map_err(|e| LyricsError::Http(e.to_string()))?;
        if !resp.status().is_success() {
            return Ok(None);
        }
        let body: LyricsOvhResponse = resp
            .json()
            .await
            .map_err(|e| LyricsError::Parse(e.to_string()))?;
        let Some(lyrics) = body
            .lyrics
            .map(|s| s.replace("\r\n", "\n").trim().to_string())
            .filter(|s| !s.is_empty())
        else {
            return Ok(None);
        };

        Ok(Some(LyricsCandidate {
            source: "lyricsovh".into(),
            track_name: title.to_string(),
            artist_name: artist.to_string(),
            album_name: meta.album.clone(),
            duration_secs: meta.duration_ms.map(|d| d as f64 / 1000.0),
            synced_lrc: None,
            plain_lyrics: Some(lyrics),
            ttml: None,
        }))
    }
}

fn now_epoch_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

fn is_rate_limited(cooldown_until: &AtomicU64) -> bool {
    cooldown_until.load(Ordering::Relaxed) > now_epoch_secs()
}

fn update_rate_limit(cooldown_until: &AtomicU64, resp: &reqwest::Response) {
    if resp.status().as_u16() == 429 {
        let retry_secs = resp
            .headers()
            .get("retry-after")
            .and_then(|v| v.to_str().ok())
            .and_then(|s| s.trim().parse::<u64>().ok())
            .unwrap_or(60)
            .clamp(5, 300);
        cooldown_until.store(now_epoch_secs() + retry_secs, Ordering::Relaxed);
        return;
    }
    let remaining = resp
        .headers()
        .get("x-ratelimit-remaining")
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.trim().parse::<u64>().ok());
    if remaining == Some(0) {
        let reset = resp
            .headers()
            .get("x-ratelimit-reset")
            .and_then(|v| v.to_str().ok())
            .and_then(|s| s.trim().parse::<u64>().ok())
            .unwrap_or_else(|| now_epoch_secs() + 60);
        cooldown_until.store(reset.max(now_epoch_secs() + 5), Ordering::Relaxed);
    }
}

pub struct LyricsPlusSource {
    client: reqwest::Client,
    base_url: String,
    cooldown_until: AtomicU64,
}

impl Default for LyricsPlusSource {
    fn default() -> Self {
        Self::new("https://lyricsplus.prjktla.my.id")
    }
}

impl LyricsPlusSource {
    pub fn new(base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .user_agent("Softify/5.0.0 (https://github.com/Sarthak-Cyb3r/softify)")
            .timeout(Duration::from_secs(6))
            .build()
            .unwrap_or_default();
        Self {
            client,
            base_url: base_url.into(),
            cooldown_until: AtomicU64::new(0),
        }
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct LyricsPlusResponse {
    #[serde(rename = "type")]
    kind: Option<String>,
    #[serde(default)]
    lyrics: Vec<LyricsPlusLine>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct LyricsPlusLine {
    start_time: Option<u64>,
    #[allow(dead_code)]
    end_time: Option<u64>,
    #[serde(default)]
    text: String,
}

#[async_trait]
impl LyricsSource for LyricsPlusSource {
    fn id(&self) -> &'static str {
        "lyricsplus"
    }

    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        if is_rate_limited(&self.cooldown_until) {
            return Ok(None);
        }
        let artist = meta
            .artists
            .first()
            .map(|a| a.name.as_str())
            .unwrap_or_default()
            .trim();
        let title = meta.title.trim();
        if title.is_empty() || artist.is_empty() {
            return Ok(None);
        }
        let url = format!("{}/v2/lyrics/get", self.base_url.trim_end_matches('/'));
        let mut req = self
            .client
            .get(&url)
            .query(&[("title", title), ("artist", artist)]);
        if let Some(album) = &meta.album {
            if !album.trim().is_empty() {
                req = req.query(&[("album", album.as_str())]);
            }
        }
        if let Some(dur_ms) = meta.duration_ms {
            req = req.query(&[("duration", ((dur_ms + 500) / 1000).to_string())]);
        }
        if let Some(isrc) = &meta.isrc {
            if !isrc.trim().is_empty() {
                req = req.query(&[("isrc", isrc.as_str())]);
            }
        }
        let resp = req
            .send()
            .await
            .map_err(|e| LyricsError::Http(e.to_string()))?;
        update_rate_limit(&self.cooldown_until, &resp);
        if !resp.status().is_success() {
            return Ok(None);
        }
        let body: LyricsPlusResponse = resp
            .json()
            .await
            .map_err(|e| LyricsError::Parse(e.to_string()))?;
        if body.lyrics.is_empty() {
            return Ok(None);
        }
        let is_unsync = body
            .kind
            .as_deref()
            .is_some_and(|k| k.eq_ignore_ascii_case("UNSYNC"));
        let plain = body
            .lyrics
            .iter()
            .map(|l| l.text.trim())
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join("\n");
        let synced_lrc = if is_unsync {
            None
        } else {
            let timed: Vec<LyricLine> = body
                .lyrics
                .iter()
                .filter_map(|l| {
                    let start_ms = l.start_time?;
                    let text = l.text.trim().to_string();
                    if text.is_empty() {
                        return None;
                    }
                    Some(LyricLine {
                        start_ms,
                        end_ms: l.end_time,
                        text,
                    })
                })
                .collect();
            if timed.is_empty() {
                None
            } else {
                Some(format_lrc(&timed))
            }
        };
        if synced_lrc.is_none() && plain.is_empty() {
            return Ok(None);
        }
        Ok(Some(LyricsCandidate {
            source: "lyricsplus".into(),
            track_name: title.to_string(),
            artist_name: artist.to_string(),
            album_name: meta.album.clone(),
            duration_secs: meta.duration_ms.map(|d| d as f64 / 1000.0),
            synced_lrc,
            plain_lyrics: if plain.is_empty() { None } else { Some(plain) },
            ttml: None,
        }))
    }
}

pub struct LrcRedSource {
    client: reqwest::Client,
    base_url: String,
    cooldown_until: AtomicU64,
}

impl Default for LrcRedSource {
    fn default() -> Self {
        Self::new("https://lrc.red")
    }
}

impl LrcRedSource {
    pub fn new(base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .user_agent("Softify/5.0.0 (https://github.com/Sarthak-Cyb3r/softify)")
            .timeout(Duration::from_secs(6))
            .build()
            .unwrap_or_default();
        Self {
            client,
            base_url: base_url.into(),
            cooldown_until: AtomicU64::new(0),
        }
    }
}

#[async_trait]
impl LyricsSource for LrcRedSource {
    fn id(&self) -> &'static str {
        "lrcred"
    }

    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        if is_rate_limited(&self.cooldown_until) {
            return Ok(None);
        }
        let Some(isrc) = meta
            .isrc
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
        else {
            return Ok(None);
        };
        let url = format!("{}/s/{isrc}.ttml", self.base_url.trim_end_matches('/'));
        let resp = self
            .client
            .get(&url)
            .send()
            .await
            .map_err(|e| LyricsError::Http(e.to_string()))?;
        update_rate_limit(&self.cooldown_until, &resp);
        if !resp.status().is_success() {
            return Ok(None);
        }
        let ttml = resp
            .text()
            .await
            .map_err(|e| LyricsError::Parse(e.to_string()))?;
        if parse_ttml(&ttml).is_empty() {
            return Ok(None);
        }
        let artist = meta
            .artists
            .first()
            .map(|a| a.name.clone())
            .unwrap_or_default();
        Ok(Some(LyricsCandidate {
            source: "lrcred".into(),
            track_name: meta.title.clone(),
            artist_name: artist,
            album_name: meta.album.clone(),
            duration_secs: meta.duration_ms.map(|d| d as f64 / 1000.0),
            synced_lrc: None,
            plain_lyrics: None,
            ttml: Some(ttml),
        }))
    }
}

pub struct UnisonSource {
    client: reqwest::Client,
    base_url: String,
    cooldown_until: AtomicU64,
}

impl Default for UnisonSource {
    fn default() -> Self {
        Self::new("https://unison.betterlyrics.org")
    }
}

impl UnisonSource {
    pub fn new(base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .user_agent("Softify/5.0.0 (https://github.com/Sarthak-Cyb3r/softify)")
            .timeout(Duration::from_secs(6))
            .build()
            .unwrap_or_default();
        Self {
            client,
            base_url: base_url.into(),
            cooldown_until: AtomicU64::new(0),
        }
    }
}

#[async_trait]
impl LyricsSource for UnisonSource {
    fn id(&self) -> &'static str {
        "unison"
    }

    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        if is_rate_limited(&self.cooldown_until) {
            return Ok(None);
        }
        let artist = meta
            .artists
            .first()
            .map(|a| a.name.as_str())
            .unwrap_or_default()
            .trim();
        let title = meta.title.trim();
        if title.is_empty() || artist.is_empty() {
            return Ok(None);
        }
        let url = format!("{}/lyrics", self.base_url.trim_end_matches('/'));
        let mut req = self
            .client
            .get(&url)
            .query(&[("song", title), ("artist", artist)]);
        if let Some(dur_ms) = meta.duration_ms {
            req = req.query(&[("duration", ((dur_ms + 500) / 1000).to_string())]);
        }
        if let Some(isrc) = &meta.isrc {
            if !isrc.trim().is_empty() {
                req = req.query(&[("isrc", isrc.as_str())]);
            }
        }
        let resp = req
            .send()
            .await
            .map_err(|e| LyricsError::Http(e.to_string()))?;
        update_rate_limit(&self.cooldown_until, &resp);
        if !resp.status().is_success() {
            return Ok(None);
        }
        let body: BetterLyricsResponse = resp
            .json()
            .await
            .map_err(|e| LyricsError::Parse(e.to_string()))?;
        let ttml = body.ttml.filter(|s| !s.trim().is_empty());
        let lrc = body
            .synced_lyrics
            .or(body.lrc)
            .filter(|s| !s.trim().is_empty());
        let plain = body
            .plain_lyrics
            .or(body.lyrics)
            .filter(|s| !s.trim().is_empty());
        if ttml.is_none() && lrc.is_none() && plain.is_none() {
            return Ok(None);
        }
        Ok(Some(LyricsCandidate {
            source: "unison".into(),
            track_name: title.to_string(),
            artist_name: artist.to_string(),
            album_name: meta.album.clone(),
            duration_secs: meta.duration_ms.map(|d| d as f64 / 1000.0),
            synced_lrc: lrc,
            plain_lyrics: plain,
            ttml,
        }))
    }
}

pub struct SimpMusicSource {
    client: reqwest::Client,
    base_url: String,
    cooldown_until: AtomicU64,
}

impl Default for SimpMusicSource {
    fn default() -> Self {
        Self::new("https://api-lyrics.simpmusic.org")
    }
}

impl SimpMusicSource {
    pub fn new(base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .user_agent("Softify/5.0.0 (https://github.com/Sarthak-Cyb3r/softify)")
            .timeout(Duration::from_secs(6))
            .build()
            .unwrap_or_default();
        Self {
            client,
            base_url: base_url.into(),
            cooldown_until: AtomicU64::new(0),
        }
    }
}

#[derive(Debug, Deserialize)]
struct SimpMusicResponse {
    #[serde(default)]
    success: bool,
    #[serde(default)]
    data: Vec<SimpMusicRecord>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct SimpMusicRecord {
    song_title: Option<String>,
    artist_name: Option<String>,
    album_name: Option<String>,
    duration_seconds: Option<f64>,
    synced_lyrics: Option<String>,
    plain_lyrics: Option<String>,
    rich_sync_lyrics: Option<String>,
}

#[async_trait]
impl LyricsSource for SimpMusicSource {
    fn id(&self) -> &'static str {
        "simpmusic"
    }

    async fn fetch(&self, meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        if is_rate_limited(&self.cooldown_until) {
            return Ok(None);
        }
        let artist = meta
            .artists
            .first()
            .map(|a| a.name.as_str())
            .unwrap_or_default()
            .trim();
        let title = meta.title.trim();
        if title.is_empty() || artist.is_empty() {
            return Ok(None);
        }
        let url = format!("{}/v1/search", self.base_url.trim_end_matches('/'));
        let q = format!("{title} {artist}");
        let resp = self
            .client
            .get(&url)
            .query(&[("q", q.as_str()), ("limit", "5")])
            .send()
            .await
            .map_err(|e| LyricsError::Http(e.to_string()))?;
        update_rate_limit(&self.cooldown_until, &resp);
        if !resp.status().is_success() {
            return Ok(None);
        }
        let body: SimpMusicResponse = resp
            .json()
            .await
            .map_err(|e| LyricsError::Parse(e.to_string()))?;
        if !body.success || body.data.is_empty() {
            return Ok(None);
        }
        let best = body
            .data
            .into_iter()
            .filter_map(|rec| {
                let synced = rec
                    .rich_sync_lyrics
                    .filter(|s| !s.trim().is_empty() && !parse_lrc(s).is_empty())
                    .or_else(|| rec.synced_lyrics.filter(|s| !s.trim().is_empty()));
                let plain = rec.plain_lyrics.filter(|s| !s.trim().is_empty());
                if synced.is_none() && plain.is_none() {
                    return None;
                }
                let cand = LyricsCandidate {
                    source: "simpmusic".into(),
                    track_name: rec.song_title.unwrap_or_else(|| title.to_string()),
                    artist_name: rec.artist_name.unwrap_or_else(|| artist.to_string()),
                    album_name: rec.album_name,
                    duration_secs: rec.duration_seconds,
                    synced_lrc: synced,
                    plain_lyrics: plain,
                    ttml: None,
                };
                let score = score_candidate(meta, &cand);
                (score >= 35).then_some((score, cand))
            })
            .max_by_key(|(s, _)| *s)
            .map(|(_, c)| c);
        Ok(best)
    }
}

pub struct LyricsService {
    sources: Vec<Arc<dyn LyricsSource>>,
}

impl Default for LyricsService {
    fn default() -> Self {
        Self::new(vec![
            Arc::new(BetterLyricsSource::default()),
            Arc::new(LyricsPlusSource::default()),
            Arc::new(LrcRedSource::default()),
            Arc::new(UnisonSource::default()),
            Arc::new(LrcLibSource::default()),
            Arc::new(SimpMusicSource::default()),
            Arc::new(NetEaseLyricsSource::default()),
            Arc::new(LyricsOvhSource::default()),
        ])
    }
}

fn is_title_noise_segment(inner: &str) -> bool {
    let lower = inner.trim().to_lowercase();
    if lower.is_empty() {
        return true;
    }
    if lower.starts_with("from ") || lower.starts_with("from\"") || lower.starts_with("from'") {
        return true;
    }
    const MARKERS: &[&str] = &[
        "feat.",
        "feat ",
        "ft.",
        "ft ",
        "featuring",
        "with ",
        "official",
        "remaster",
        "lyric",
        "audio",
        "video",
        "explicit",
        "clean",
        "radio edit",
        "deluxe",
        "bonus",
        "version",
        "live",
        "mono",
        "stereo",
        "hd",
        "4k",
        "soundtrack",
        "motion picture",
        "ost",
        "unplugged",
        "reprise",
    ];
    MARKERS.iter().any(|m| lower.contains(m))
}

fn strip_noise_brackets(input: &str, open: char, close: char) -> String {
    let mut current = input.to_string();
    loop {
        let mut changed = false;
        let mut out = String::with_capacity(current.len());
        let mut idx = 0;
        while let Some(rel_start) = current[idx..].find(open) {
            let start = idx + rel_start;
            let after_open = start + open.len_utf8();
            if let Some(rel_end) = current[after_open..].find(close) {
                let end = after_open + rel_end;
                let inner = &current[after_open..end];
                if is_title_noise_segment(inner) {
                    out.push_str(&current[idx..start]);
                    idx = end + close.len_utf8();
                    changed = true;
                    continue;
                }
            }
            out.push_str(&current[idx..after_open]);
            idx = after_open;
        }
        out.push_str(&current[idx..]);
        current = out;
        if !changed {
            break;
        }
    }
    current
}

fn clean_track_title(title: &str) -> String {
    let no_parens = strip_noise_brackets(title, '(', ')');
    let no_brackets = strip_noise_brackets(&no_parens, '[', ']');
    let mut cleaned = no_brackets.as_str();
    for sep in [" - ", " – "] {
        if let Some((head, tail)) = cleaned.rsplit_once(sep) {
            if is_title_noise_segment(tail) && !head.trim().is_empty() {
                cleaned = head;
            }
        }
    }
    cleaned.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn dedup_consecutive_lines(lines: Vec<LyricLine>) -> Vec<LyricLine> {
    let mut out: Vec<LyricLine> = Vec::with_capacity(lines.len());
    for line in lines {
        if let Some(prev) = out.last_mut() {
            if prev.start_ms == line.start_ms {
                if prev.text.trim().is_empty() && !line.text.trim().is_empty() {
                    prev.text = line.text;
                }
                continue;
            }
        }
        out.push(line);
    }
    for i in 0..out.len().saturating_sub(1) {
        let next_start = out[i + 1].start_ms;
        out[i].end_ms = Some(next_start);
    }
    out
}

impl LyricsService {
    pub fn new(sources: Vec<Arc<dyn LyricsSource>>) -> Self {
        Self { sources }
    }

    async fn fetch_from_sources(&self, meta: &TrackMeta) -> Option<LyricsDocument> {
        let mut plain_fallback: Option<LyricsDocument> = None;
        for src in &self.sources {
            match src.fetch(meta).await {
                Ok(Some(cand)) => {
                    let mut synced_lrc = cand.synced_lrc.clone();
                    let mut lines = synced_lrc.as_deref().map(parse_lrc).unwrap_or_default();
                    if lines.is_empty() {
                        if let Some(ttml) = &cand.ttml {
                            let ttml_lines = parse_ttml(ttml);
                            if !ttml_lines.is_empty() {
                                lines = ttml_lines;
                            }
                        }
                    }
                    if !lines.is_empty() {
                        // Reject clearly mismatched synced lyrics (wrong recording / movie collision).
                        if let Some(d_ms) = meta.duration_ms {
                            if d_ms > 60_000 {
                                let last_ms = lines.last().map(|l| l.timestamp_ms).unwrap_or(0);
                                if last_ms > d_ms + 45_000 || (last_ms > 0 && last_ms < 20_000) {
                                    continue;
                                }
                            }
                        }
                        lines = dedup_consecutive_lines(lines);
                        synced_lrc = Some(format_lrc(&lines));
                    } else {
                        synced_lrc = None;
                    }
                    let plain_text = cand
                        .plain_lyrics
                        .as_deref()
                        .map(|s| s.replace("\r\n", "\n").trim().to_string())
                        .filter(|s| !s.is_empty())
                        .or_else(|| {
                            if lines.is_empty() {
                                None
                            } else {
                                Some(
                                    lines
                                        .iter()
                                        .map(|l| l.text.as_str())
                                        .collect::<Vec<_>>()
                                        .join("\n"),
                                )
                            }
                        });
                    if lines.is_empty() {
                        if let Some(pt) = &plain_text {
                            lines = plain_lines(pt);
                        }
                    }
                    if !lines.is_empty() || plain_text.is_some() {
                        let doc = LyricsDocument {
                            source: cand.source,
                            lines,
                            plain_text,
                            synced_lrc,
                            offset_ms: 0,
                            user_corrected: false,
                        };
                        if doc.is_synced() {
                            return Some(doc);
                        }
                        if plain_fallback.is_none() {
                            plain_fallback = Some(doc);
                        }
                    }
                }
                Ok(None) => continue,
                Err(err) => {
                    tracing::debug!(source = src.id(), error = %err, "lyrics source failed");
                    continue;
                }
            }
        }
        plain_fallback
    }

    pub async fn fetch_for_track(&self, meta: &TrackMeta) -> Option<LyricsDocument> {
        let primary = self.fetch_from_sources(meta).await;
        if let Some(ref doc) = primary {
            if doc.is_synced() {
                return primary;
            }
        }
        let cleaned = clean_track_title(&meta.title);
        if !cleaned.is_empty() && cleaned != meta.title.trim() {
            let mut fallback = meta.clone();
            fallback.title = cleaned;
            if let Some(cleaned_doc) = self.fetch_from_sources(&fallback).await {
                if cleaned_doc.is_synced() || primary.is_none() {
                    return Some(cleaned_doc);
                }
            }
        }
        primary
    }

    pub async fn get_or_fetch(
        &self,
        store: &dyn Store,
        track_id: &TrackId,
        meta: &TrackMeta,
    ) -> Option<LyricsDocument> {
        let cached_doc = store
            .get_lyrics(track_id)
            .ok()
            .flatten()
            .map(|c| LyricsDocument::from_cached(&c));
        // Return immediately if cached lyrics are user-corrected or already time-synced.
        if let Some(ref doc) = cached_doc {
            if doc.user_corrected || doc.is_synced() {
                return cached_doc;
            }
        }
        // Plain-only cached lyrics should attempt a live upgrade to synced lyrics.
        if let Some(live) = self.fetch_for_track(meta).await {
            if live.is_synced() || cached_doc.is_none() {
                let _ = store.save_lyrics(&CachedLyrics {
                    track_id: track_id.clone(),
                    source: live.source.clone(),
                    synced_lrc: live.synced_lrc.clone(),
                    plain_text: live.plain_text.clone(),
                    offset_ms: live.offset_ms,
                    user_corrected: live.user_corrected,
                });
                return Some(live);
            }
        }
        cached_doc
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use sfy_domain::{ArtistRef, ProviderId, ProviderTrackId};

    #[test]
    fn parse_lrc_handles_multi_timestamps_and_centiseconds() {
        let raw = "\
[ar:Arijit Singh]
[ti:Kesariya]
[00:12.34][01:05.50] Kesariya tera ishq hai piya
[00:16.5] Rang jaaun jo main haath lagaaun
[00:20.123] Din beete saara teri fikr mein
";
        let lines = parse_lrc(raw);
        assert_eq!(lines.len(), 4);
        assert_eq!(lines[0].start_ms, 12_340);
        assert_eq!(lines[0].end_ms, Some(16_500));
        assert_eq!(lines[0].text, "Kesariya tera ishq hai piya");
        assert_eq!(lines[1].start_ms, 16_500);
        assert_eq!(lines[2].start_ms, 20_123);
        assert_eq!(lines[3].start_ms, 65_500);
        assert_eq!(lines[3].text, "Kesariya tera ishq hai piya");
    }

    #[test]
    fn parse_ttml_extracts_timed_lines() {
        let ttml = r#"
<tt><body><div>
  <p begin="00:00:12.340" end="00:00:16.000"><span>Kesariya</span> tera ishq</p>
  <p begin="16.5s" end="20.0s">Rang jaaun</p>
</div></body></tt>
"#;
        let lines = parse_ttml(ttml);
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0].start_ms, 12_340);
        assert_eq!(lines[0].end_ms, Some(16_000));
        assert_eq!(lines[0].text, "Kesariya tera ishq");
        assert_eq!(lines[1].start_ms, 16_500);
        assert_eq!(lines[1].end_ms, Some(20_000));
    }

    #[test]
    fn active_line_index_within_100ms_and_applies_offset() {
        let lines = parse_lrc("[00:10.00] Line 1\n[00:20.00] Line 2\n[00:30.00] Line 3\n");
        assert_eq!(active_line_index(&lines, 9_900, 0), None);
        assert_eq!(active_line_index(&lines, 10_000, 0), Some(0));
        assert_eq!(active_line_index(&lines, 10_050, 0), Some(0));
        assert_eq!(active_line_index(&lines, 19_950, 0), Some(0));
        assert_eq!(active_line_index(&lines, 20_000, 0), Some(1));
        // Positive offset shifts lyrics earlier (effective = 19_600 + 500 = 20_100 -> Line 2)
        assert_eq!(active_line_index(&lines, 19_600, 500), Some(1));
        // Negative offset delays lyrics (effective = 20_200 - 500 = 19_700 -> Line 1)
        assert_eq!(active_line_index(&lines, 20_200, -500), Some(0));
    }

    #[test]
    fn matcher_prefers_duration_and_artist_match() {
        let meta = TrackMeta {
            provider: ProviderId("jiosaavn".into()),
            provider_track_id: ProviderTrackId("1".into()),
            title: "Kesariya".into(),
            artists: vec![ArtistRef {
                id: None,
                name: "Arijit Singh".into(),
            }],
            album: Some("Brahmastra".into()),
            album_id: None,
            duration_ms: Some(268_000),
            artwork_url: None,
            explicit: false,
            isrc: None,
        };
        let exact = LyricsCandidate {
            source: "lrclib".into(),
            track_name: "Kesariya".into(),
            artist_name: "Arijit Singh, Pritam".into(),
            album_name: Some("Brahmastra".into()),
            duration_secs: Some(268.0),
            synced_lrc: Some("[00:01.00] Hi".into()),
            plain_lyrics: None,
            ttml: None,
        };
        let mismatch = LyricsCandidate {
            source: "lrclib".into(),
            track_name: "Kesariya (Lo-Fi Remix)".into(),
            artist_name: "Random DJ".into(),
            album_name: None,
            duration_secs: Some(140.0),
            synced_lrc: None,
            plain_lyrics: Some("Hi".into()),
            ttml: None,
        };
        assert!(score_candidate(&meta, &exact) > score_candidate(&meta, &mismatch));
        assert!(score_candidate(&meta, &exact) >= 100);
        assert!(score_candidate(&meta, &mismatch) < 35);
    }

    #[test]
    fn clean_track_title_strips_noise_markers_and_keeps_clean_titles() {
        assert_eq!(clean_track_title("Kesariya (feat. Pritam)"), "Kesariya");
        assert_eq!(
            clean_track_title("Blinding Lights [Official Audio]"),
            "Blinding Lights"
        );
        assert_eq!(
            clean_track_title("Bohemian Rhapsody - Remastered 2011"),
            "Bohemian Rhapsody"
        );
        assert_eq!(
            clean_track_title("Time (ft. Jon) [Official Video] - 2020 Remaster"),
            "Time"
        );
        assert_eq!(
            clean_track_title("(I Can't Get No) Satisfaction"),
            "(I Can't Get No) Satisfaction"
        );
    }

    #[test]
    fn dedup_consecutive_lines_merges_identical_timestamps() {
        let lines =
            parse_lrc("[00:10.00] First\n[00:10.00] \n[00:10.00] Duplicate\n[00:20.00] Second\n");
        let deduped = dedup_consecutive_lines(lines);
        assert_eq!(deduped.len(), 2);
        assert_eq!(deduped[0].start_ms, 10_000);
        assert_eq!(deduped[0].end_ms, Some(20_000));
        assert_eq!(deduped[0].text, "First");
        assert_eq!(deduped[1].start_ms, 20_000);
        assert_eq!(deduped[1].text, "Second");
        assert_eq!(
            format_lrc(&deduped),
            "[00:10.00] First\n[00:20.00] Second\n"
        );
    }

    #[test]
    fn default_service_registers_all_sources_in_order() {
        let service = LyricsService::default();
        let ids: Vec<&str> = service.sources.iter().map(|s| s.id()).collect();
        assert_eq!(
            ids,
            vec![
                "betterlyrics",
                "lyricsplus",
                "lrcred",
                "unison",
                "lrclib",
                "simpmusic",
                "netease",
                "lyricsovh"
            ]
        );
    }
}
