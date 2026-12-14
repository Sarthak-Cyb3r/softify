//! Playlists, favorites/likes, listening history, and persistent queue management.

use sfy_domain::{PlaylistId, StoreError, TrackId, TrackMeta};
use sfy_ports::{PlaylistSummary, SavedPlaybackState, Store};
use std::sync::Arc;

pub fn canonical_track_id(meta: &TrackMeta) -> TrackId {
    TrackId(format!("{}:{}", meta.provider.0, meta.provider_track_id.0))
}

pub struct LibraryService {
    store: Arc<dyn Store>,
}

impl LibraryService {
    pub fn new(store: Arc<dyn Store>) -> Self {
        Self { store }
    }

    pub fn create_playlist(&self, name: &str) -> Result<PlaylistId, StoreError> {
        let slug = name
            .to_lowercase()
            .chars()
            .map(|c| if c.is_alphanumeric() { c } else { '-' })
            .collect::<String>();
        let ts = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0);
        let id = PlaylistId(format!("pl-{slug}-{ts}"));
        self.store.create_playlist(&id, name)?;
        Ok(id)
    }

    pub fn rename_playlist(&self, id: &PlaylistId, new_name: &str) -> Result<(), StoreError> {
        self.store.rename_playlist(id, new_name)
    }

    pub fn delete_playlist(&self, id: &PlaylistId) -> Result<(), StoreError> {
        self.store.delete_playlist(id)
    }

    pub fn list_playlists(&self) -> Result<Vec<PlaylistSummary>, StoreError> {
        self.store.list_playlists()
    }

    pub fn add_to_playlist(
        &self,
        playlist_id: &PlaylistId,
        track: &TrackMeta,
    ) -> Result<(), StoreError> {
        let tid = canonical_track_id(track);
        self.store.save_track(&tid, track)?;
        self.store.add_to_playlist(playlist_id, &tid)
    }

    pub fn remove_from_playlist(
        &self,
        playlist_id: &PlaylistId,
        track: &TrackMeta,
    ) -> Result<(), StoreError> {
        let tid = canonical_track_id(track);
        self.store.remove_from_playlist(playlist_id, &tid)
    }

    pub fn playlist_tracks(&self, playlist_id: &PlaylistId) -> Result<Vec<TrackMeta>, StoreError> {
        self.store.list_playlist_track_metas(playlist_id)
    }

    pub fn toggle_favorite(&self, track: &TrackMeta) -> Result<bool, StoreError> {
        let tid = canonical_track_id(track);
        let currently_liked = self.store.is_favorite(&tid)?;
        let next = !currently_liked;
        self.store.set_favorite(&tid, track, next)?;
        Ok(next)
    }

    pub fn favorites(&self, limit: u32) -> Result<Vec<TrackMeta>, StoreError> {
        self.store.list_favorites(limit)
    }

    pub fn record_play(&self, track: &TrackMeta) -> Result<(), StoreError> {
        let tid = canonical_track_id(track);
        self.store.record_history(&tid, track)
    }

    pub fn history(&self, limit: u32) -> Result<Vec<TrackMeta>, StoreError> {
        self.store.list_history(limit)
    }

    pub fn save_playback_state(&self, state: &SavedPlaybackState) -> Result<(), StoreError> {
        self.store.save_playback_state(state)
    }

    pub fn load_playback_state(&self) -> Result<SavedPlaybackState, StoreError> {
        self.store.load_playback_state()
    }
}
