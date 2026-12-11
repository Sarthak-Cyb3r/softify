//! Softify application layer: command bus, event bus, state projections, diagnostics log.

pub mod router;

use crate::router::{ProviderDiagnostic, ProviderRouter};
use serde::{Deserialize, Serialize};
use sfy_audio::{AudioFormatReport, EngineCommand, EngineHandle, PlaybackSnapshot, PlaybackStatus};
use sfy_domain::{PlaylistId, QualityPreference, TrackMeta};
use sfy_library::LibraryService;
use sfy_ports::{MusicProvider, PlaylistSummary, SavedPlaybackState, Store};
use std::collections::VecDeque;
use std::sync::{Arc, Mutex};
use tokio::sync::broadcast;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AppStateSnapshot {
    pub playback_status: PlaybackStatus,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    pub current_track: Option<TrackMeta>,
    pub active_provider: Option<String>,
    pub queue: Vec<TrackMeta>,
    pub queue_index: Option<usize>,
    pub format_report: Option<AudioFormatReport>,
    pub last_error: Option<String>,
    pub provider_diagnostics: Vec<ProviderDiagnostic>,
    pub logs: Vec<String>,
    pub restored_from_backup: bool,
    pub repeat_mode: String,
    pub shuffle: bool,
    pub reduce_effects: bool,
    pub favorites: Vec<TrackMeta>,
    pub history: Vec<TrackMeta>,
    pub playlists: Vec<PlaylistSummaryDto>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlaylistSummaryDto {
    pub id: String,
    pub name: String,
    pub track_count: u32,
}

impl Default for AppStateSnapshot {
    fn default() -> Self {
        Self {
            playback_status: PlaybackStatus::Stopped,
            position_ms: 0,
            duration_ms: None,
            current_track: None,
            active_provider: None,
            queue: Vec::new(),
            queue_index: None,
            format_report: None,
            last_error: None,
            provider_diagnostics: Vec::new(),
            logs: Vec::new(),
            restored_from_backup: false,
            repeat_mode: "off".into(),
            shuffle: false,
            reduce_effects: false,
            favorites: Vec::new(),
            history: Vec::new(),
            playlists: Vec::new(),
        }
    }
}

struct DiagnosticsRing {
    lines: VecDeque<String>,
    max_lines: usize,
}

impl DiagnosticsRing {
    fn new(max_lines: usize) -> Self {
        Self {
            lines: VecDeque::with_capacity(max_lines),
            max_lines,
        }
    }

    fn push(&mut self, msg: impl Into<String>) {
        if self.lines.len() >= self.max_lines {
            self.lines.pop_front();
        }
        self.lines.push_back(msg.into());
    }

    fn snapshot(&self) -> Vec<String> {
        self.lines.iter().cloned().collect()
    }
}

pub struct SoftifyApp {
    router: Arc<ProviderRouter>,
    engine: EngineHandle,
    store: Arc<dyn Store>,
    library: LibraryService,
    state: Arc<Mutex<AppStateSnapshot>>,
    logs: Arc<Mutex<DiagnosticsRing>>,
    quality_pref: Arc<Mutex<QualityPreference>>,
    events_tx: broadcast::Sender<AppStateSnapshot>,
}

fn to_playlist_dto(p: PlaylistSummary) -> PlaylistSummaryDto {
    PlaylistSummaryDto {
        id: p.id.0,
        name: p.name,
        track_count: p.track_count,
    }
}

impl SoftifyApp {
    pub fn new(
        providers: Vec<Arc<dyn MusicProvider>>,
        priority: Vec<String>,
        engine: EngineHandle,
        store: Arc<dyn Store>,
        restored_from_backup: bool,
    ) -> Arc<Self> {
        let (events_tx, _) = broadcast::channel(64);
        let logs = Arc::new(Mutex::new(DiagnosticsRing::new(200)));
        logs.lock().unwrap().push(format!(
            "Core initialized (DB schema v{})",
            store.schema_version().unwrap_or(0)
        ));

        let library = LibraryService::new(store.clone());
        let saved = library.load_playback_state().unwrap_or_default();
        let current_track = saved
            .current_index
            .and_then(|i| saved.queue.get(i).cloned());
        let reduce_effects = store
            .get_setting("reduce_effects")
            .ok()
            .flatten()
            .map(|v| v == "true")
            .unwrap_or(false);
        let favorites = library.favorites(500).unwrap_or_default();
        let history = library.history(200).unwrap_or_default();
        let playlists = library
            .list_playlists()
            .unwrap_or_default()
            .into_iter()
            .map(to_playlist_dto)
            .collect();

        let initial = AppStateSnapshot {
            restored_from_backup,
            logs: logs.lock().unwrap().snapshot(),
            queue: saved.queue,
            queue_index: saved.current_index,
            current_track,
            position_ms: saved.position_ms,
            repeat_mode: if saved.repeat_mode.is_empty() {
                "off".into()
            } else {
                saved.repeat_mode
            },
            shuffle: saved.shuffle,
            reduce_effects,
            favorites,
            history,
            playlists,
            ..Default::default()
        };

        let app = Arc::new(Self {
            router: Arc::new(ProviderRouter::new(providers, priority)),
            engine: engine.clone(),
            store,
            library,
            state: Arc::new(Mutex::new(initial)),
            logs,
            quality_pref: Arc::new(Mutex::new(QualityPreference::Prefer320)),
            events_tx,
        });

        let app_weak = Arc::downgrade(&app);
        let mut snap_rx = engine.snapshots.clone();
        tokio::spawn(async move {
            while snap_rx.changed().await.is_ok() {
                let Some(app) = app_weak.upgrade() else {
                    break;
                };
                let eng_snap: PlaybackSnapshot = snap_rx.borrow().clone();
                app.apply_engine_snapshot(eng_snap);
            }
        });

        app
    }

    pub fn subscribe(&self) -> broadcast::Receiver<AppStateSnapshot> {
        self.events_tx.subscribe()
    }

    pub fn snapshot(&self) -> AppStateSnapshot {
        self.state.lock().unwrap().clone()
    }

    pub fn set_quality_preference(&self, pref: QualityPreference) {
        *self.quality_pref.lock().unwrap() = pref;
        self.log(format!("Quality preference set to {pref:?}"));
    }

    pub fn set_reduce_effects(&self, enabled: bool) {
        let _ = self
            .store
            .set_setting("reduce_effects", if enabled { "true" } else { "false" });
        let mut st = self.state.lock().unwrap();
        st.reduce_effects = enabled;
        let _ = self.events_tx.send(st.clone());
    }

    pub fn toggle_shuffle(&self) {
        let mut st = self.state.lock().unwrap();
        st.shuffle = !st.shuffle;
        let saved = Self::to_saved_state(&st);
        let _ = self.events_tx.send(st.clone());
        drop(st);
        let _ = self.library.save_playback_state(&saved);
    }

    pub fn cycle_repeat(&self) {
        let mut st = self.state.lock().unwrap();
        st.repeat_mode = match st.repeat_mode.as_str() {
            "off" => "all".into(),
            "all" => "one".into(),
            _ => "off".into(),
        };
        let saved = Self::to_saved_state(&st);
        let _ = self.events_tx.send(st.clone());
        drop(st);
        let _ = self.library.save_playback_state(&saved);
    }

    pub fn toggle_favorite(&self, track: TrackMeta) -> bool {
        let liked = self.library.toggle_favorite(&track).unwrap_or(false);
        let favs = self.library.favorites(500).unwrap_or_default();
        let mut st = self.state.lock().unwrap();
        st.favorites = favs;
        let _ = self.events_tx.send(st.clone());
        liked
    }

    pub fn create_playlist(&self, name: &str) -> Result<String, String> {
        let id = self
            .library
            .create_playlist(name)
            .map_err(|e| e.to_string())?;
        let playlists = self
            .library
            .list_playlists()
            .unwrap_or_default()
            .into_iter()
            .map(to_playlist_dto)
            .collect();
        let mut st = self.state.lock().unwrap();
        st.playlists = playlists;
        let _ = self.events_tx.send(st.clone());
        Ok(id.0)
    }

    pub fn add_to_playlist(&self, playlist_id: &str, track: TrackMeta) -> Result<(), String> {
        self.library
            .add_to_playlist(&PlaylistId(playlist_id.into()), &track)
            .map_err(|e| e.to_string())?;
        let playlists = self
            .library
            .list_playlists()
            .unwrap_or_default()
            .into_iter()
            .map(to_playlist_dto)
            .collect();
        let mut st = self.state.lock().unwrap();
        st.playlists = playlists;
        let _ = self.events_tx.send(st.clone());
        Ok(())
    }

    pub fn playlist_tracks(&self, playlist_id: &str) -> Vec<TrackMeta> {
        self.library
            .playlist_tracks(&PlaylistId(playlist_id.into()))
            .unwrap_or_default()
    }

    fn to_saved_state(st: &AppStateSnapshot) -> SavedPlaybackState {
        SavedPlaybackState {
            queue: st.queue.clone(),
            current_index: st.queue_index,
            position_ms: st.position_ms,
            repeat_mode: st.repeat_mode.clone(),
            shuffle: st.shuffle,
        }
    }

    fn persist_playback_snapshot(&self) {
        let saved = {
            let st = self.state.lock().unwrap();
            Self::to_saved_state(&st)
        };
        let _ = self.library.save_playback_state(&saved);
    }

    fn log(&self, line: impl Into<String>) {
        let msg = line.into();
        tracing::info!("{msg}");
        let mut ring = self.logs.lock().unwrap();
        ring.push(msg);
        let all = ring.snapshot();
        drop(ring);
        let mut st = self.state.lock().unwrap();
        st.logs = all;
        let _ = self.events_tx.send(st.clone());
    }

    fn apply_engine_snapshot(&self, eng: PlaybackSnapshot) {
        let mut st = self.state.lock().unwrap();
        st.playback_status = eng.status;
        st.position_ms = eng.position_ms;
        if eng.duration_ms.is_some() {
            st.duration_ms = eng.duration_ms;
        }
        if eng.format_report.is_some() {
            st.format_report = eng.format_report;
        }
        if eng.last_error.is_some() {
            st.last_error = eng.last_error.clone();
        }
        let _ = self.events_tx.send(st.clone());
    }

    pub async fn search(&self, query: &str, limit: u32) -> Vec<TrackMeta> {
        self.log(format!("Search: '{query}'"));
        let (items, diags) = self.router.search(query, limit).await;
        {
            let mut st = self.state.lock().unwrap();
            st.provider_diagnostics = diags.clone();
            let _ = self.events_tx.send(st.clone());
        }
        for d in diags {
            self.log(format!(
                "Provider {} search: {} ({} items){}",
                d.provider_id,
                d.status,
                d.result_count,
                d.error.map(|e| format!(" err={e}")).unwrap_or_default()
            ));
        }
        items
    }

    pub async fn play_track(&self, track: TrackMeta) -> Result<(), String> {
        {
            let mut st = self.state.lock().unwrap();
            if let Some(pos) = st.queue.iter().position(|t| {
                t.provider_track_id == track.provider_track_id && t.provider == track.provider
            }) {
                st.queue_index = Some(pos);
            } else {
                st.queue.push(track.clone());
                st.queue_index = Some(st.queue.len() - 1);
            }
            st.current_track = Some(track.clone());
            let _ = self.events_tx.send(st.clone());
        }
        self.play_resolved(&track).await
    }

    pub async fn enqueue(&self, track: TrackMeta) {
        {
            let mut st = self.state.lock().unwrap();
            st.queue.push(track.clone());
            let _ = self.events_tx.send(st.clone());
        }
        self.persist_playback_snapshot();
        self.log(format!("Enqueued '{}'", track.title));
    }

    pub async fn next(&self) -> Result<(), String> {
        let next_track = {
            let mut st = self.state.lock().unwrap();
            let next_idx = st.queue_index.map(|i| i + 1).unwrap_or(0);
            if next_idx < st.queue.len() {
                st.queue_index = Some(next_idx);
                let t = st.queue[next_idx].clone();
                st.current_track = Some(t.clone());
                let _ = self.events_tx.send(st.clone());
                Some(t)
            } else {
                None
            }
        };
        if let Some(t) = next_track {
            self.play_resolved(&t).await
        } else {
            Ok(())
        }
    }

    pub async fn prev(&self) -> Result<(), String> {
        let prev_track = {
            let mut st = self.state.lock().unwrap();
            let prev_idx = st.queue_index.unwrap_or(0).saturating_sub(1);
            if !st.queue.is_empty() {
                st.queue_index = Some(prev_idx);
                let t = st.queue[prev_idx].clone();
                st.current_track = Some(t.clone());
                let _ = self.events_tx.send(st.clone());
                Some(t)
            } else {
                None
            }
        };
        if let Some(t) = prev_track {
            self.play_resolved(&t).await
        } else {
            Ok(())
        }
    }

    async fn play_resolved(&self, track: &TrackMeta) -> Result<(), String> {
        let pref = *self.quality_pref.lock().unwrap();
        match self.router.resolve_for_playback(track, pref).await {
            Ok(res) => {
                for note in &res.fallback_notes {
                    self.log(format!("Fallback: {note}"));
                }
                self.log(format!(
                    "Playing '{}' via {} ({:?} {:?} {:?} kbps)",
                    res.track.title,
                    res.provider_id,
                    res.selected.codec,
                    res.selected.container,
                    res.selected.bitrate_kbps
                ));
                let _ = self.library.record_play(&res.track);
                let history = self.library.history(200).unwrap_or_default();
                {
                    let mut st = self.state.lock().unwrap();
                    st.active_provider = Some(res.provider_id.clone());
                    st.last_error = None;
                    st.history = history;
                    let saved = Self::to_saved_state(&st);
                    let _ = self.events_tx.send(st.clone());
                    drop(st);
                    let _ = self.library.save_playback_state(&saved);
                }
                self.engine
                    .send(EngineCommand::LoadAndPlay {
                        candidate: res.selected,
                        duration_ms: res.track.duration_ms,
                        refresher: None,
                    })
                    .await;
                Ok(())
            }
            Err(e) => {
                let err_msg = format!("Playback resolve failed for '{}': {e}", track.title);
                self.log(err_msg.clone());
                let mut st = self.state.lock().unwrap();
                st.playback_status = PlaybackStatus::Error;
                st.last_error = Some(err_msg.clone());
                let _ = self.events_tx.send(st.clone());
                Err(err_msg)
            }
        }
    }

    pub async fn pause(&self) {
        self.engine.send(EngineCommand::Pause).await;
    }

    pub async fn resume(&self) {
        self.engine.send(EngineCommand::Resume).await;
    }

    pub async fn seek(&self, position_ms: u64) {
        self.engine.send(EngineCommand::Seek(position_ms)).await;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use async_trait::async_trait;
    use sfy_domain::{
        AlbumMeta, ArtistMeta, ArtistRef, BitrateSource, Codec, Container, Cursor, Page,
        ProviderAlbumId, ProviderArtistId, ProviderCapabilities, ProviderError, ProviderId,
        ProviderPlaylistId, ProviderTrackId, SearchPage, SearchQuery, StreamCandidate,
    };
    use sfy_ports::Store;

    struct FailingSaavn;
    #[async_trait]
    impl MusicProvider for FailingSaavn {
        fn id(&self) -> ProviderId {
            ProviderId("jiosaavn".into())
        }
        fn capabilities(&self) -> ProviderCapabilities {
            ProviderCapabilities {
                max_known_bitrate_kbps: Some(320),
                supports_lossless: false,
                supports_radio: false,
                stable: false,
            }
        }
        async fn search(&self, _q: &SearchQuery) -> Result<SearchPage, ProviderError> {
            Err(ProviderError::Blocked)
        }
        async fn track(&self, _id: &ProviderTrackId) -> Result<TrackMeta, ProviderError> {
            Err(ProviderError::Blocked)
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
            _c: Cursor,
        ) -> Result<Page<TrackMeta>, ProviderError> {
            Err(ProviderError::Unsupported)
        }
        async fn resolve_streams(
            &self,
            _id: &ProviderTrackId,
        ) -> Result<Vec<StreamCandidate>, ProviderError> {
            Err(ProviderError::Blocked)
        }
    }

    struct WorkingYtm;
    #[async_trait]
    impl MusicProvider for WorkingYtm {
        fn id(&self) -> ProviderId {
            ProviderId("ytmusic".into())
        }
        fn capabilities(&self) -> ProviderCapabilities {
            ProviderCapabilities {
                max_known_bitrate_kbps: Some(160),
                supports_lossless: false,
                supports_radio: true,
                stable: false,
            }
        }
        async fn search(&self, _q: &SearchQuery) -> Result<SearchPage, ProviderError> {
            Ok(Page {
                items: vec![TrackMeta {
                    provider: ProviderId("ytmusic".into()),
                    provider_track_id: ProviderTrackId("yt-1".into()),
                    title: "Kesariya".into(),
                    artists: vec![ArtistRef {
                        id: None,
                        name: "Arijit Singh".into(),
                    }],
                    album: None,
                    album_id: None,
                    duration_ms: Some(268_000),
                    artwork_url: None,
                    explicit: false,
                    isrc: None,
                }],
                next: Cursor(None),
            })
        }
        async fn track(&self, _id: &ProviderTrackId) -> Result<TrackMeta, ProviderError> {
            Err(ProviderError::NotFound)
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
            _c: Cursor,
        ) -> Result<Page<TrackMeta>, ProviderError> {
            Err(ProviderError::Unsupported)
        }
        async fn resolve_streams(
            &self,
            _id: &ProviderTrackId,
        ) -> Result<Vec<StreamCandidate>, ProviderError> {
            Ok(vec![StreamCandidate {
                url: "https://example.invalid/kesariya.webm".into(),
                expires_at_unix: None,
                codec: Codec::Opus,
                container: Container::Webm,
                bitrate_kbps: Some(160),
                bitrate_source: BitrateSource::Declared,
                sample_rate_hz: Some(48_000),
                bit_depth: None,
                headers: vec![],
                needs_refresh: true,
            }])
        }
    }

    struct NullStore;
    impl Store for NullStore {
        fn schema_version(&self) -> Result<u32, sfy_domain::StoreError> {
            Ok(2)
        }
        fn save_track(
            &self,
            _: &sfy_domain::TrackId,
            _: &TrackMeta,
        ) -> Result<(), sfy_domain::StoreError> {
            Ok(())
        }
        fn search_tracks(
            &self,
            _: &str,
            _: u32,
        ) -> Result<Vec<(sfy_domain::TrackId, TrackMeta)>, sfy_domain::StoreError> {
            Ok(vec![])
        }
        fn create_playlist(
            &self,
            _: &sfy_domain::PlaylistId,
            _: &str,
        ) -> Result<(), sfy_domain::StoreError> {
            Ok(())
        }
        fn add_to_playlist(
            &self,
            _: &sfy_domain::PlaylistId,
            _: &sfy_domain::TrackId,
        ) -> Result<(), sfy_domain::StoreError> {
            Ok(())
        }
        fn list_playlist_tracks(
            &self,
            _: &sfy_domain::PlaylistId,
        ) -> Result<Vec<sfy_domain::TrackId>, sfy_domain::StoreError> {
            Ok(vec![])
        }
        fn list_playlists(&self) -> Result<Vec<PlaylistSummary>, sfy_domain::StoreError> {
            Ok(vec![])
        }
        fn list_playlist_track_metas(
            &self,
            _: &sfy_domain::PlaylistId,
        ) -> Result<Vec<TrackMeta>, sfy_domain::StoreError> {
            Ok(vec![])
        }
        fn set_favorite(
            &self,
            _: &sfy_domain::TrackId,
            _: &TrackMeta,
            _: bool,
        ) -> Result<(), sfy_domain::StoreError> {
            Ok(())
        }
        fn is_favorite(&self, _: &sfy_domain::TrackId) -> Result<bool, sfy_domain::StoreError> {
            Ok(false)
        }
        fn list_favorites(&self, _: u32) -> Result<Vec<TrackMeta>, sfy_domain::StoreError> {
            Ok(vec![])
        }
        fn record_history(
            &self,
            _: &sfy_domain::TrackId,
            _: &TrackMeta,
        ) -> Result<(), sfy_domain::StoreError> {
            Ok(())
        }
        fn list_history(&self, _: u32) -> Result<Vec<TrackMeta>, sfy_domain::StoreError> {
            Ok(vec![])
        }
        fn save_playback_state(
            &self,
            _: &SavedPlaybackState,
        ) -> Result<(), sfy_domain::StoreError> {
            Ok(())
        }
        fn load_playback_state(&self) -> Result<SavedPlaybackState, sfy_domain::StoreError> {
            Ok(SavedPlaybackState::default())
        }
        fn get_setting(&self, _: &str) -> Result<Option<String>, sfy_domain::StoreError> {
            Ok(None)
        }
        fn set_setting(&self, _: &str, _: &str) -> Result<(), sfy_domain::StoreError> {
            Ok(())
        }
    }

    #[test]
    fn confident_match_rejects_remix_and_duration_mismatch() {
        let orig = TrackMeta {
            provider: ProviderId("jiosaavn".into()),
            provider_track_id: ProviderTrackId("1".into()),
            title: "Kesariya".into(),
            artists: vec![ArtistRef {
                id: None,
                name: "Arijit Singh".into(),
            }],
            album: None,
            album_id: None,
            duration_ms: Some(268_000),
            artwork_url: None,
            explicit: false,
            isrc: None,
        };
        let mut remix = orig.clone();
        remix.title = "Kesariya (Slowed + Reverb)".into();
        assert!(!router::is_confident_match(&orig, &remix));

        let mut wrong_dur = orig.clone();
        wrong_dur.duration_ms = Some(200_000);
        assert!(!router::is_confident_match(&orig, &wrong_dur));
    }

    #[tokio::test]
    async fn router_falls_back_from_saavn_to_ytmusic() {
        let router = ProviderRouter::new(
            vec![Arc::new(FailingSaavn), Arc::new(WorkingYtm)],
            vec!["jiosaavn".into(), "ytmusic".into()],
        );
        let saavn_track = TrackMeta {
            provider: ProviderId("jiosaavn".into()),
            provider_track_id: ProviderTrackId("s-1".into()),
            title: "Kesariya".into(),
            artists: vec![ArtistRef {
                id: None,
                name: "Arijit Singh".into(),
            }],
            album: None,
            album_id: None,
            duration_ms: Some(268_000),
            artwork_url: None,
            explicit: false,
            isrc: None,
        };
        let resolved = router
            .resolve_for_playback(&saavn_track, QualityPreference::Prefer320)
            .await
            .unwrap();
        assert_eq!(resolved.provider_id, "ytmusic");
        assert_eq!(resolved.selected.codec, Codec::Opus);
        assert!(!resolved.fallback_notes.is_empty());

        let _ = NullStore.schema_version();
    }
}
