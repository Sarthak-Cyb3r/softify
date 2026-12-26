//! Port traits for Softify. Concrete providers, stores, and platform adapters implement these.

use async_trait::async_trait;
use sfy_domain as domain;

use domain::{
    AlbumMeta, ArtistMeta, Cursor, Page, PlaylistId, ProviderAlbumId, ProviderArtistId,
    ProviderCapabilities, ProviderError, ProviderId, ProviderPlaylistId, ProviderTrackId,
    SearchPage, SearchQuery, StoreError, StreamCandidate, TrackId, TrackMeta,
};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PlaylistSummary {
    pub id: PlaylistId,
    pub name: String,
    pub track_count: u32,
    pub artwork_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct SavedPlaybackState {
    pub queue: Vec<TrackMeta>,
    pub current_index: Option<usize>,
    pub position_ms: u64,
    pub repeat_mode: String,
    pub shuffle: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CachedLyrics {
    pub track_id: TrackId,
    pub source: String,
    pub synced_lrc: Option<String>,
    pub plain_text: Option<String>,
    pub offset_ms: i64,
    pub user_corrected: bool,
}

#[async_trait]
pub trait MusicProvider: Send + Sync {
    fn id(&self) -> ProviderId;
    fn capabilities(&self) -> ProviderCapabilities;
    async fn search(&self, q: &SearchQuery) -> Result<SearchPage, ProviderError>;
    async fn track(&self, id: &ProviderTrackId) -> Result<TrackMeta, ProviderError>;
    async fn album(&self, id: &ProviderAlbumId) -> Result<AlbumMeta, ProviderError>;
    async fn artist(&self, id: &ProviderArtistId) -> Result<ArtistMeta, ProviderError>;
    async fn playlist(
        &self,
        id: &ProviderPlaylistId,
        cursor: Cursor,
    ) -> Result<Page<TrackMeta>, ProviderError>;
    /// Return ALL available streams with their real attributes. Selection is NOT the provider's job.
    async fn resolve_streams(
        &self,
        id: &ProviderTrackId,
    ) -> Result<Vec<StreamCandidate>, ProviderError>;
    /// Return provider-native "Up Next" / Song Radio recommendations for a track.
    async fn recommendations(
        &self,
        _id: &ProviderTrackId,
    ) -> Result<Vec<TrackMeta>, ProviderError> {
        Ok(Vec::new())
    }
}

#[async_trait]
pub trait LyricsSource: Send + Sync {
    fn name(&self) -> &'static str;
    async fn fetch_lyrics(
        &self,
        title: &str,
        artist: &str,
        album: Option<&str>,
        duration_ms: Option<u64>,
    ) -> Result<Option<String>, ProviderError>;
}

#[async_trait]
pub trait PlaylistSource: Send + Sync {
    fn name(&self) -> &'static str;
    async fn fetch_playlist(
        &self,
        external_id: &str,
        cursor: Cursor,
    ) -> Result<Page<TrackMeta>, ProviderError>;
}

pub trait Store: Send + Sync {
    fn schema_version(&self) -> Result<u32, StoreError>;
    fn save_track(&self, canonical_id: &TrackId, meta: &TrackMeta) -> Result<(), StoreError>;
    fn search_tracks(
        &self,
        query: &str,
        limit: u32,
    ) -> Result<Vec<(TrackId, TrackMeta)>, StoreError>;

    fn create_playlist(&self, id: &PlaylistId, name: &str) -> Result<(), StoreError>;
    fn rename_playlist(&self, _id: &PlaylistId, _new_name: &str) -> Result<(), StoreError> {
        Ok(())
    }
    fn delete_playlist(&self, _id: &PlaylistId) -> Result<(), StoreError> {
        Ok(())
    }
    fn list_playlists(&self) -> Result<Vec<PlaylistSummary>, StoreError>;
    fn add_to_playlist(
        &self,
        playlist_id: &PlaylistId,
        track_id: &TrackId,
    ) -> Result<(), StoreError>;
    fn remove_from_playlist(
        &self,
        _playlist_id: &PlaylistId,
        _track_id: &TrackId,
    ) -> Result<(), StoreError> {
        Ok(())
    }
    fn list_playlist_tracks(&self, playlist_id: &PlaylistId) -> Result<Vec<TrackId>, StoreError>;
    fn list_playlist_track_metas(
        &self,
        playlist_id: &PlaylistId,
    ) -> Result<Vec<TrackMeta>, StoreError>;

    fn set_favorite(
        &self,
        track_id: &TrackId,
        meta: &TrackMeta,
        liked: bool,
    ) -> Result<(), StoreError>;
    fn is_favorite(&self, track_id: &TrackId) -> Result<bool, StoreError>;
    fn list_favorites(&self, limit: u32) -> Result<Vec<TrackMeta>, StoreError>;

    fn record_history(&self, track_id: &TrackId, meta: &TrackMeta) -> Result<(), StoreError>;
    fn list_history(&self, limit: u32) -> Result<Vec<TrackMeta>, StoreError>;

    fn save_playback_state(&self, state: &SavedPlaybackState) -> Result<(), StoreError>;
    fn load_playback_state(&self) -> Result<SavedPlaybackState, StoreError>;

    fn get_setting(&self, key: &str) -> Result<Option<String>, StoreError>;
    fn set_setting(&self, key: &str, value: &str) -> Result<(), StoreError>;

    fn get_lyrics(&self, track_id: &TrackId) -> Result<Option<CachedLyrics>, StoreError>;
    fn save_lyrics(&self, entry: &CachedLyrics) -> Result<(), StoreError>;
}

pub trait AudioOutput: Send + Sync {
    fn device_name(&self) -> String;
    fn sample_rate_hz(&self) -> u32;
}

pub trait PlatformServices: Send + Sync {
    fn data_dir(&self) -> String;
    fn cache_dir(&self) -> String;
}
