use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum AudioQualityPreset {
    Low,
    #[default]
    Standard,
    High,
    Lossless,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum RepeatMode {
    #[default]
    Off,
    All,
    One,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum LoudnessProfile {
    #[default]
    Normal,
    Loud,
    Quiet,
    Off,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Track {
    pub id: String,
    pub source_id: String,
    pub title: String,
    pub artist: String,
    #[serde(default)]
    pub album: Option<String>,
    pub duration_ms: u64,
    #[serde(default)]
    pub cover_url: Option<String>,
    #[serde(default)]
    pub match_confidence: Option<f64>,
    #[serde(default)]
    pub is_liked: bool,
    #[serde(default)]
    pub is_unavailable: bool,
    #[serde(default)]
    pub is_lyrics_match: bool,
    #[serde(default)]
    pub matched_lyric_snippet: Option<String>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Playlist {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub description: Option<String>,
    #[serde(default)]
    pub is_imported: bool,
    #[serde(default)]
    pub source_url: Option<String>,
    pub created_at_ms: i64,
    #[serde(default)]
    pub track_count: usize,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize, Default)]
pub struct QueueState {
    pub tracks: Vec<Track>,
    pub current_index: usize,
    pub position_ms: u64,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct LyricWord {
    pub start_ms: u64,
    pub duration_ms: Option<u64>,
    pub text: String,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct LyricLine {
    pub timestamp_ms: u64,
    pub text: String,
    #[serde(default)]
    pub words: Option<Vec<LyricWord>>,
    #[serde(default)]
    pub agent: Option<String>,
    #[serde(default)]
    pub is_background: bool,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct SyncedLyrics {
    pub track_id: String,
    pub lines: Vec<LyricLine>,
    pub raw_lrc: String,
    pub plain_lyrics: String,
    pub sync_type: String,
    pub provider_name: String,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SearchIntent {
    Song,
    Artist,
    Mood,
    Genre,
    Mixed,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct SearchCandidate {
    pub track: Track,
    #[serde(default)]
    pub features: HashMap<String, f64>,
    #[serde(default)]
    pub score: f64,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct RecommendationCandidate {
    pub track: Track,
    #[serde(default)]
    pub features: HashMap<String, f64>,
    #[serde(default)]
    pub score: f64,
}
