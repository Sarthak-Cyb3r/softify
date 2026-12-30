//! Pure domain types for Softify. No IO, no concrete providers, no platform code.

pub mod client_health;
pub mod matcher;

use serde::{Deserialize, Serialize};
use thiserror::Error;

/// Canonical track identifier (provider-agnostic).
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct TrackId(pub String);

/// Identifier of a music provider (e.g. "jiosaavn", "ytmusic", "local").
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct ProviderId(pub String);

#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct ProviderTrackId(pub String);

#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct ProviderAlbumId(pub String);

#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct ProviderArtistId(pub String);

#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct ProviderPlaylistId(pub String);

#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct PlaylistId(pub String);

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Cursor(pub Option<String>);

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Codec {
    Aac,
    Mp3,
    Flac,
    Alac,
    Opus,
    Vorbis,
    Pcm,
    Unknown,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Container {
    Mp4,
    Mp3,
    Flac,
    Webm,
    Ogg,
    Wav,
    Unknown,
}

/// How a stream's bitrate was determined (truthfulness rule, Section 5).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum BitrateSource {
    Measured,
    Declared,
    Unknown,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum QualityPreference {
    MaxQuality,
    #[default]
    Prefer320,
    DataSaver,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StreamCandidate {
    pub url: String,
    pub expires_at_unix: Option<u64>,
    pub codec: Codec,
    pub container: Container,
    pub bitrate_kbps: Option<u32>,
    pub bitrate_source: BitrateSource,
    pub sample_rate_hz: Option<u32>,
    pub bit_depth: Option<u8>,
    pub headers: Vec<(String, String)>,
    pub needs_refresh: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ArtistRef {
    pub id: Option<ProviderArtistId>,
    pub name: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TrackMeta {
    pub provider: ProviderId,
    pub provider_track_id: ProviderTrackId,
    pub title: String,
    pub artists: Vec<ArtistRef>,
    pub album: Option<String>,
    pub album_id: Option<ProviderAlbumId>,
    pub duration_ms: Option<u64>,
    pub artwork_url: Option<String>,
    pub explicit: bool,
    pub isrc: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AlbumMeta {
    pub provider: ProviderId,
    pub provider_album_id: ProviderAlbumId,
    pub title: String,
    pub artists: Vec<ArtistRef>,
    pub year: Option<u16>,
    pub artwork_url: Option<String>,
    pub tracks: Vec<TrackMeta>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ArtistMeta {
    pub provider: ProviderId,
    pub provider_artist_id: ProviderArtistId,
    pub name: String,
    pub artwork_url: Option<String>,
    pub top_tracks: Vec<TrackMeta>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SearchQuery {
    pub text: String,
    pub limit: u32,
    pub cursor: Cursor,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Page<T> {
    pub items: Vec<T>,
    pub next: Cursor,
}

pub type SearchPage = Page<TrackMeta>;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ProviderCapabilities {
    pub max_known_bitrate_kbps: Option<u32>,
    pub supports_lossless: bool,
    pub supports_radio: bool,
    pub stable: bool,
}

#[derive(Debug, Error, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum ProviderError {
    #[error("item not found")]
    NotFound,
    #[error("rate limited by upstream")]
    RateLimited,
    #[error("request blocked by upstream")]
    Blocked,
    #[error("upstream response schema changed: {0}")]
    UpstreamChanged(String),
    #[error("network failure: {0}")]
    Network(String),
    #[error("operation unsupported by provider")]
    Unsupported,
}

#[derive(Debug, Error, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum StoreError {
    #[error("database corruption detected: {0}")]
    Corrupted(String),
    #[error("migration failed: {0}")]
    Migration(String),
    #[error("storage error: {0}")]
    Backend(String),
}
