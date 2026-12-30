//! Softify application layer: command bus, event bus, state projections, diagnostics log.

pub mod recommend;
pub mod router;

use crate::recommend::{RecommendationEngine, SessionFeedback};
use crate::router::{ProviderDiagnostic, ProviderRouter};
use serde::{Deserialize, Serialize};
use sfy_audio::{AudioFormatReport, EngineCommand, EngineHandle, PlaybackSnapshot, PlaybackStatus};
use sfy_domain::{PlaylistId, QualityPreference, TrackId, TrackMeta};
use sfy_library::LibraryService;
use sfy_lyrics::{parse_lrc, LyricsDocument, LyricsService};
use sfy_ports::{CachedLyrics, MusicProvider, PlaylistSummary, SavedPlaybackState, Store};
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
    pub lyrics: Option<LyricsDocument>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlaylistSummaryDto {
    pub id: String,
    pub name: String,
    pub track_count: u32,
    pub artwork_url: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtistAlbumDto {
    pub title: String,
    pub artwork_url: Option<String>,
    pub track_count: usize,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtistProfileDto {
    pub name: String,
    pub artwork_url: Option<String>,
    pub top_tracks: Vec<TrackMeta>,
    pub albums: Vec<ArtistAlbumDto>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ImportSummaryDto {
    pub playlist_id: String,
    pub playlist_name: String,
    pub total: usize,
    pub matched: usize,
    pub needs_review: usize,
    pub failed: usize,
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
            lyrics: None,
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
    lyrics_service: Arc<LyricsService>,
    feedback: Arc<Mutex<SessionFeedback>>,
    state: Arc<Mutex<AppStateSnapshot>>,
    logs: Arc<Mutex<DiagnosticsRing>>,
    quality_pref: Arc<Mutex<QualityPreference>>,
    events_tx: broadcast::Sender<AppStateSnapshot>,
    play_generation: std::sync::atomic::AtomicU64,
    last_recorded_session_key: Arc<Mutex<Option<String>>>,
    prequeued_next: Arc<Mutex<Option<(usize, TrackMeta)>>>,
    last_seek_at: Arc<Mutex<Option<std::time::Instant>>>,
    last_engine_track_seq: Arc<Mutex<u64>>,
}

fn track_id_for_meta(track: &TrackMeta) -> TrackId {
    TrackId(format!(
        "{}:{}",
        track.provider.0, track.provider_track_id.0
    ))
}

fn session_key_for_meta(track: &TrackMeta) -> String {
    let title = track.title.trim().to_lowercase();
    let artist = track
        .artists
        .first()
        .map(|a| a.name.trim().to_lowercase())
        .unwrap_or_default();
    if title.is_empty() && artist.is_empty() {
        track_id_for_meta(track).0
    } else {
        format!("{title}::{artist}")
    }
}

fn to_playlist_dto(p: PlaylistSummary) -> PlaylistSummaryDto {
    PlaylistSummaryDto {
        id: p.id.0,
        name: p.name,
        track_count: p.track_count,
        artwork_url: p.artwork_url,
    }
}

fn rank_and_filter_search_results(query: &str, items: Vec<TrackMeta>) -> Vec<TrackMeta> {
    let q_lower = query.trim().to_lowercase();
    let tokens: Vec<&str> = q_lower
        .split_whitespace()
        .filter(|t| t.len() >= 2)
        .collect();
    if tokens.is_empty() {
        return items;
    }

    let mut scored: Vec<(i32, usize, TrackMeta)> = items
        .into_iter()
        .enumerate()
        .map(|(idx, t)| {
            let title_l = t.title.to_lowercase();
            let artist_l = t
                .artists
                .iter()
                .map(|a| a.name.to_lowercase())
                .collect::<Vec<_>>()
                .join(" ");
            let album_l = t.album.as_deref().unwrap_or("").to_lowercase();

            let mut score = 0i32;
            if title_l == q_lower || artist_l == q_lower {
                score += 100;
            } else if title_l.starts_with(&q_lower) || artist_l.contains(&q_lower) {
                score += 60;
            }
            for tok in &tokens {
                if title_l.contains(tok) {
                    score += 20;
                }
                if artist_l.contains(tok) {
                    score += 20;
                } else if album_l.contains(tok) {
                    score += 5;
                }
            }
            // Demote obvious spam/compilation titles when searching an artist/song
            if (title_l.contains("songs")
                || title_l.contains("jukebox")
                || title_l.contains("mashup"))
                && !q_lower.contains("songs")
                && !q_lower.contains("mashup")
            {
                score -= 15;
            }
            (score, idx, t)
        })
        .collect();

    let has_relevant = scored.iter().any(|(s, _, _)| *s > 0);
    if has_relevant {
        scored.retain(|(s, _, _)| *s > 0);
    }
    scored.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.cmp(&b.1)));

    let mut seen = std::collections::HashSet::new();
    let mut out = Vec::with_capacity(scored.len());
    for (_, _, t) in scored {
        let key = format!(
            "{}::{}",
            t.title.trim().to_lowercase(),
            t.artists
                .first()
                .map(|a| a.name.trim().to_lowercase())
                .unwrap_or_default()
        );
        if seen.insert(key) {
            out.push(t);
        }
    }
    out
}

impl SoftifyApp {
    pub fn new(
        providers: Vec<Arc<dyn MusicProvider>>,
        priority: Vec<String>,
        engine: EngineHandle,
        store: Arc<dyn Store>,
        restored_from_backup: bool,
    ) -> Arc<Self> {
        let (events_tx, _) = broadcast::channel(256);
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
        let initial_lyrics = current_track
            .as_ref()
            .and_then(|t| store.get_lyrics(&track_id_for_meta(t)).ok().flatten())
            .map(|c| LyricsDocument::from_cached(&c));

        let initial = AppStateSnapshot {
            restored_from_backup,
            logs: logs.lock().unwrap().snapshot(),
            queue: saved.queue,
            queue_index: saved.current_index,
            duration_ms: current_track.as_ref().and_then(|t| t.duration_ms),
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
            lyrics: initial_lyrics,
            ..Default::default()
        };

        let restored_session_key = initial.current_track.as_ref().map(session_key_for_meta);
        let app = Arc::new(Self {
            router: Arc::new(ProviderRouter::new(providers, priority)),
            engine: engine.clone(),
            store,
            library,
            lyrics_service: Arc::new(LyricsService::default()),
            feedback: Arc::new(Mutex::new(SessionFeedback::default())),
            state: Arc::new(Mutex::new(initial)),
            logs,
            quality_pref: Arc::new(Mutex::new(QualityPreference::Prefer320)),
            events_tx,
            play_generation: std::sync::atomic::AtomicU64::new(0),
            last_recorded_session_key: Arc::new(Mutex::new(restored_session_key)),
            prequeued_next: Arc::new(Mutex::new(None)),
            last_seek_at: Arc::new(Mutex::new(None)),
            last_engine_track_seq: Arc::new(Mutex::new(0)),
        });

        let app_weak = Arc::downgrade(&app);
        let mut snap_rx = engine.snapshots.clone();
        tokio::spawn(async move {
            while snap_rx.changed().await.is_ok() {
                let Some(app) = app_weak.upgrade() else {
                    break;
                };
                let eng_snap: PlaybackSnapshot = snap_rx.borrow().clone();
                let (finished_naturally, transitioned_to) = app.apply_engine_snapshot(eng_snap);
                if finished_naturally {
                    let next_app = app.clone();
                    tokio::spawn(async move {
                        let _ = next_app.next().await;
                    });
                } else if let Some((new_track, needs_recs)) = transitioned_to {
                    if needs_recs {
                        app.spawn_recommendations(new_track);
                    } else {
                        app.prefetch_next();
                    }
                }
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

    pub fn set_eq_enabled(&self, enabled: bool) {
        self.engine.set_eq_enabled(enabled);
    }

    pub fn set_eq_bands(&self, gains_db: Vec<f32>, preamp_db: f32) {
        self.engine.set_eq_bands(&gains_db, preamp_db);
    }

    pub fn set_mix_config(&self, gapless: bool, crossfade_ms: u32) {
        self.engine.set_mix_config(gapless, crossfade_ms);
        self.log(format!(
            "Audio mix config: gapless={gapless}, crossfade_ms={crossfade_ms}"
        ));
    }

    pub fn set_vocal_separator(
        &self,
        mode: u32,
        vocal_level_pct: u32,
        instrumental_level_pct: u32,
    ) {
        self.engine
            .set_vocal_separator(mode, vocal_level_pct, instrumental_level_pct);
    }

    #[allow(clippy::too_many_arguments)]
    pub fn set_spatial_config(
        &self,
        widening_enabled: bool,
        widening_3d_pct: u32,
        eight_d_enabled: bool,
        eight_d_speed_hz: f32,
        eight_d_depth_pct: u32,
        reverb_enabled: bool,
        reverb_mix_pct: u32,
        reverb_room_pct: u32,
        reverb_damp_pct: u32,
        mono_enabled: bool,
    ) {
        self.engine.set_spatial_config(
            widening_enabled,
            widening_3d_pct,
            eight_d_enabled,
            eight_d_speed_hz,
            eight_d_depth_pct,
            reverb_enabled,
            reverb_mix_pct,
            reverb_room_pct,
            reverb_damp_pct,
            mono_enabled,
        );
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

    pub fn rename_playlist(&self, playlist_id: &str, name: &str) -> Result<(), String> {
        let trimmed = name.trim();
        if trimmed.is_empty() {
            return Err("Playlist name cannot be empty".into());
        }
        self.library
            .rename_playlist(&PlaylistId(playlist_id.into()), trimmed)
            .map_err(|e| e.to_string())?;
        self.refresh_playlists_state();
        Ok(())
    }

    pub fn delete_playlist(&self, playlist_id: &str) -> Result<(), String> {
        self.library
            .delete_playlist(&PlaylistId(playlist_id.into()))
            .map_err(|e| e.to_string())?;
        self.refresh_playlists_state();
        Ok(())
    }

    pub fn remove_from_playlist(&self, playlist_id: &str, track: TrackMeta) -> Result<(), String> {
        self.library
            .remove_from_playlist(&PlaylistId(playlist_id.into()), &track)
            .map_err(|e| e.to_string())?;
        self.refresh_playlists_state();
        Ok(())
    }

    fn refresh_playlists_state(&self) {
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
    }

    pub async fn artist_profile(&self, name: &str) -> ArtistProfileDto {
        let clean_name = name.trim();
        let needle = clean_name.to_lowercase();
        let (items, _) = self.router.search(clean_name, 30).await;
        let mut exact: Vec<TrackMeta> = items
            .iter()
            .filter(|t| {
                t.artists
                    .iter()
                    .any(|a| a.name.to_lowercase().contains(&needle))
            })
            .cloned()
            .collect();
        if exact.is_empty() {
            exact = items;
        }
        let artwork_url = exact.iter().find_map(|t| t.artwork_url.clone());

        let mut album_map: std::collections::BTreeMap<String, (Option<String>, usize)> =
            std::collections::BTreeMap::new();
        for t in &exact {
            if let Some(alb) = t.album.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
                let entry = album_map
                    .entry(alb.to_string())
                    .or_insert_with(|| (t.artwork_url.clone(), 0));
                if entry.0.is_none() {
                    entry.0 = t.artwork_url.clone();
                }
                entry.1 += 1;
            }
        }
        let albums: Vec<ArtistAlbumDto> = album_map
            .into_iter()
            .take(12)
            .map(|(title, (art, count))| ArtistAlbumDto {
                title,
                artwork_url: art,
                track_count: count,
            })
            .collect();

        ArtistProfileDto {
            name: clean_name.to_string(),
            artwork_url,
            top_tracks: exact.into_iter().take(20).collect(),
            albums,
        }
    }

    pub async fn import_spotify_playlist(
        &self,
        input: &str,
        name_override: Option<String>,
    ) -> Result<ImportSummaryDto, String> {
        self.import_spotify_playlist_with_progress(input, name_override, |_, _| {})
            .await
    }

    pub async fn import_spotify_playlist_with_progress<F>(
        &self,
        input: &str,
        name_override: Option<String>,
        on_progress: F,
    ) -> Result<ImportSummaryDto, String>
    where
        F: Fn(usize, usize) + Send + Sync + 'static,
    {
        let trimmed = input.trim();
        if trimmed.is_empty() {
            return Err("Provide a Spotify playlist URL, ID, or CSV export".into());
        }
        on_progress(0, 0);
        let (fetched_name, tracks) = if sfy_import::parse_spotify_playlist_id(trimmed).is_some() {
            sfy_import::SpotifyPublicImporter::new()
                .fetch_playlist(trimmed)
                .await?
        } else {
            let parsed = sfy_import::parse_spotify_csv(trimmed);
            if parsed.is_empty() {
                return Err("No tracks found in Spotify URL or CSV".into());
            }
            ("Imported Spotify Playlist".to_string(), parsed)
        };

        let playlist_name = name_override
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .unwrap_or(fetched_name);

        let playlist_id = self
            .library
            .create_playlist(&playlist_name)
            .map_err(|e| e.to_string())?;

        let total = tracks.len();
        on_progress(0, total);

        let sem = Arc::new(tokio::sync::Semaphore::new(10));
        let mut join_set = tokio::task::JoinSet::new();
        for (idx, item) in tracks.into_iter().enumerate() {
            let permit_sem = sem.clone();
            let router = self.router.clone();
            join_set.spawn(async move {
                let _permit = permit_sem.acquire().await.ok();
                let artist_q = item.artists.first().map(|s| s.as_str()).unwrap_or("");
                let query = format!("{} {}", item.title, artist_q).trim().to_string();
                let (candidates, _) = router.search(&query, 6).await;
                let (best, conf, _) = sfy_import::pick_best_match(&item, &candidates);
                (idx, best, conf)
            });
        }

        let mut resolved: Vec<Option<(TrackMeta, sfy_import::MatchConfidence)>> = vec![None; total];
        let mut done = 0usize;
        while let Some(res) = join_set.join_next().await {
            if let Ok((idx, Some(track), conf)) = res {
                resolved[idx] = Some((track, conf));
            }
            done += 1;
            if done == total || done.is_multiple_of(4) {
                on_progress(done, total);
            }
        }

        let mut matched = 0usize;
        let mut needs_review = 0usize;
        let mut failed = 0usize;
        for entry in resolved {
            match entry {
                Some((track, sfy_import::MatchConfidence::AutoAccepted))
                    if self.library.add_to_playlist(&playlist_id, &track).is_ok() =>
                {
                    matched += 1;
                }
                Some((track, sfy_import::MatchConfidence::NeedsReview))
                    if self.library.add_to_playlist(&playlist_id, &track).is_ok() =>
                {
                    needs_review += 1;
                }
                _ => {
                    failed += 1;
                }
            }
        }

        let playlists = self
            .library
            .list_playlists()
            .unwrap_or_default()
            .into_iter()
            .map(to_playlist_dto)
            .collect();
        {
            let mut st = self.state.lock().unwrap();
            st.playlists = playlists;
            let _ = self.events_tx.send(st.clone());
        }
        self.log(format!(
            "Imported '{playlist_name}': {matched} matched, {needs_review} review, {failed} failed (of {total})"
        ));

        Ok(ImportSummaryDto {
            playlist_id: playlist_id.0,
            playlist_name,
            total,
            matched,
            needs_review,
            failed,
        })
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

    pub fn persist_playback_snapshot(&self) {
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

    fn apply_engine_snapshot(&self, eng: PlaybackSnapshot) -> (bool, Option<(TrackMeta, bool)>) {
        let mut st = self.state.lock().unwrap();
        let finished_naturally = st.playback_status == PlaybackStatus::Playing
            && eng.status == PlaybackStatus::Stopped
            && eng.last_error.is_none();
        if finished_naturally {
            if let Some(cur) = &st.current_track {
                self.feedback.lock().unwrap().record_completion(cur);
            }
        }
        let seq_changed = {
            let mut last_seq = self.last_engine_track_seq.lock().unwrap();
            if eng.track_seq > *last_seq {
                *last_seq = eng.track_seq;
                true
            } else {
                false
            }
        };
        let mut transitioned_to = None;
        if seq_changed {
            if let Some((next_idx, next_track)) = self.prequeued_next.lock().unwrap().take() {
                if let Some(prev) = &st.current_track {
                    self.feedback.lock().unwrap().record_completion(prev);
                }
                st.queue_index = Some(next_idx);
                st.current_track = Some(next_track.clone());
                let needs_recs = st.queue.len().saturating_sub(next_idx + 1) < 3;
                transitioned_to = Some((next_track.clone(), needs_recs));
                let tid = track_id_for_meta(&next_track);
                let cached = self
                    .store
                    .get_lyrics(&tid)
                    .ok()
                    .flatten()
                    .map(|c| LyricsDocument::from_cached(&c));
                st.lyrics = cached.clone();
                if cached.is_none() {
                    let lyrics_service = self.lyrics_service.clone();
                    let store = self.store.clone();
                    let state = self.state.clone();
                    let events_tx = self.events_tx.clone();
                    let track_meta = next_track.clone();
                    let expected_tid = tid;
                    tokio::spawn(async move {
                        if let Some(doc) = lyrics_service
                            .get_or_fetch(&*store, &expected_tid, &track_meta)
                            .await
                        {
                            let mut st = state.lock().unwrap();
                            let still_current = st
                                .current_track
                                .as_ref()
                                .is_some_and(|cur| track_id_for_meta(cur) == expected_tid);
                            if still_current {
                                st.lyrics = Some(doc);
                                let _ = events_tx.send(st.clone());
                            }
                        }
                    });
                }
                let key = session_key_for_meta(&next_track);
                let mut last_rec = self.last_recorded_session_key.lock().unwrap();
                if last_rec.as_deref() != Some(key.as_str()) {
                    let _ = self.library.record_play(&next_track);
                    *last_rec = Some(key);
                    st.history = self.library.history(200).unwrap_or_default();
                }
            }
        }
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
        let saved = if transitioned_to.is_some() {
            Some(Self::to_saved_state(&st))
        } else {
            None
        };
        drop(st);
        if let Some(saved) = saved {
            let _ = self.library.save_playback_state(&saved);
        }
        (finished_naturally, transitioned_to)
    }

    pub async fn recommend_tracks(
        &self,
        seed: &TrackMeta,
        existing_queue: &[TrackMeta],
        limit: usize,
    ) -> Vec<TrackMeta> {
        let (history, favorites) = {
            let st = self.state.lock().unwrap();
            (st.history.clone(), st.favorites.clone())
        };
        let feedback = self.feedback.lock().unwrap().clone();
        RecommendationEngine::generate_up_next(
            &self.router,
            seed,
            &history,
            &favorites,
            existing_queue,
            &feedback,
            limit.max(1).min(30),
        )
        .await
    }

    pub async fn fetch_lyrics_for_track(&self, meta: &TrackMeta) -> Option<LyricsDocument> {
        let tid = track_id_for_meta(meta);
        self.lyrics_service
            .get_or_fetch(self.store.as_ref(), &tid, meta)
            .await
    }

    pub async fn resolve_stream_for_track(
        &self,
        track: &TrackMeta,
    ) -> Result<crate::router::ResolvedPlayback, String> {
        let pref = *self.quality_pref.lock().unwrap();
        self.router
            .resolve_for_playback(track, pref)
            .await
            .map_err(|e| e.to_string())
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
        rank_and_filter_search_results(query, items)
    }

    pub async fn play_track(self: &Arc<Self>, track: TrackMeta) -> Result<(), String> {
        let needs_recs = {
            let mut st = self.state.lock().unwrap();
            if let Some(pos) = st.queue.iter().position(|t| {
                t.provider_track_id == track.provider_track_id && t.provider == track.provider
            }) {
                st.queue_index = Some(pos);
            } else {
                st.queue = vec![track.clone()];
                st.queue_index = Some(0);
            }
            st.current_track = Some(track.clone());
            st.playback_status = PlaybackStatus::Buffering;
            st.position_ms = 0;
            st.duration_ms = track.duration_ms;
            let _ = self.events_tx.send(st.clone());
            let remaining = st
                .queue_index
                .map(|i| st.queue.len().saturating_sub(i + 1))
                .unwrap_or(0);
            remaining < 3
        };
        let res = self.play_resolved(&track).await;
        if needs_recs {
            self.spawn_recommendations(track);
        } else {
            self.prefetch_next();
        }
        res
    }

    pub async fn play_tracks_batch(
        self: &Arc<Self>,
        mut tracks: Vec<TrackMeta>,
        shuffle: bool,
    ) -> Result<(), String> {
        if tracks.is_empty() {
            return Ok(());
        }
        if shuffle && tracks.len() > 1 {
            let seed = std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_nanos() as u64)
                .unwrap_or(1);
            let mut x = seed | 1;
            for i in (1..tracks.len()).rev() {
                x ^= x << 13;
                x ^= x >> 7;
                x ^= x << 17;
                let j = (x as usize) % (i + 1);
                tracks.swap(i, j);
            }
        }
        let first = tracks[0].clone();
        {
            let mut st = self.state.lock().unwrap();
            st.queue = tracks;
            st.queue_index = Some(0);
            st.shuffle = shuffle;
            st.current_track = Some(first.clone());
            st.playback_status = PlaybackStatus::Buffering;
            st.position_ms = 0;
            st.duration_ms = first.duration_ms;
            let _ = self.events_tx.send(st.clone());
        }
        let res = self.play_resolved(&first).await;
        if res.is_ok() {
            self.prefetch_next();
        }
        self.persist_playback_snapshot();
        res
    }

    pub async fn enqueue(&self, track: TrackMeta) {
        {
            let mut st = self.state.lock().unwrap();
            let start = st.queue_index.map(|i| i + 1).unwrap_or(0);
            let already_upcoming = st.queue.iter().skip(start).any(|t| {
                t.provider_track_id == track.provider_track_id && t.provider == track.provider
            });
            if !already_upcoming {
                st.queue.push(track.clone());
                let _ = self.events_tx.send(st.clone());
            }
        }
        self.persist_playback_snapshot();
        self.log(format!("Enqueued '{}'", track.title));
    }

    pub async fn play_next(self: &Arc<Self>, track: TrackMeta) {
        let should_play_now = {
            let mut st = self.state.lock().unwrap();
            if st.current_track.is_none() {
                true
            } else {
                let insert_at = st
                    .queue_index
                    .map(|i| (i + 1).min(st.queue.len()))
                    .unwrap_or(0);
                // Remove any duplicate in the upcoming portion before inserting next
                let mut idx = insert_at;
                while idx < st.queue.len() {
                    if st.queue[idx].provider_track_id == track.provider_track_id
                        && st.queue[idx].provider == track.provider
                    {
                        st.queue.remove(idx);
                    } else {
                        idx += 1;
                    }
                }
                let pos = insert_at.min(st.queue.len());
                st.queue.insert(pos, track.clone());
                let _ = self.events_tx.send(st.clone());
                false
            }
        };
        if should_play_now {
            let _ = self.play_track(track).await;
            return;
        }
        self.persist_playback_snapshot();
        self.log(format!("Queued next: '{}'", track.title));
    }

    pub async fn clear_queue(&self) {
        {
            let mut st = self.state.lock().unwrap();
            if let Some(idx) = st.queue_index {
                if idx < st.queue.len() {
                    let current = st.queue[idx].clone();
                    st.queue = vec![current];
                    st.queue_index = Some(0);
                } else {
                    st.queue.clear();
                    st.queue_index = None;
                }
            } else {
                st.queue.clear();
            }
            let _ = self.events_tx.send(st.clone());
        }
        *self.prequeued_next.lock().unwrap() = None;
        self.persist_playback_snapshot();
        self.log("Cleared upcoming queue");
    }

    fn spawn_recommendations(self: &Arc<Self>, seed: TrackMeta) {
        let app = self.clone();
        tokio::spawn(async move {
            app.populate_recommendations(&seed).await;
            app.prefetch_next();
        });
    }

    fn prefetch_next(self: &Arc<Self>) {
        let (gapless, crossfade_ms) = self.engine.mix_config();
        if !gapless && crossfade_ms == 0 {
            return;
        }
        let expected_gen = self
            .play_generation
            .load(std::sync::atomic::Ordering::SeqCst);
        let next_info = {
            let st = self.state.lock().unwrap();
            let Some(cur) = st.current_track.as_ref() else {
                return;
            };
            if st.queue.is_empty() || st.repeat_mode == "one" {
                return;
            }
            let current_tid = track_id_for_meta(cur);
            let next = st.queue_index.and_then(|idx| {
                let cand = idx + 1;
                if cand < st.queue.len() {
                    Some((cand, st.queue[cand].clone()))
                } else if st.repeat_mode == "all" {
                    Some((0, st.queue[0].clone()))
                } else {
                    None
                }
            });
            next.map(|(idx, track)| (current_tid, idx, track))
        };
        let Some((expected_tid, next_idx, next_track)) = next_info else {
            return;
        };
        let app = self.clone();
        let pref = *self.quality_pref.lock().unwrap();
        let rt_for_pre = tokio::runtime::Handle::current();
        tokio::spawn(async move {
            if let Ok(next_res) = app.router.resolve_for_playback(&next_track, pref).await {
                if app
                    .play_generation
                    .load(std::sync::atomic::Ordering::SeqCst)
                    != expected_gen
                {
                    return;
                }
                let still_same = app
                    .state
                    .lock()
                    .unwrap()
                    .current_track
                    .as_ref()
                    .is_some_and(|c| track_id_for_meta(c) == expected_tid);
                if !still_same {
                    return;
                }
                let next_ref_track = next_res.track.clone();
                let next_ref_router = app.router.clone();
                let next_refresher: sfy_audio::source::UrlRefresher =
                    std::sync::Arc::new(move || {
                        let r = rt_for_pre
                            .block_on(next_ref_router.resolve_for_playback(&next_ref_track, pref))
                            .map_err(|e| e.to_string())?;
                        Ok((r.selected.url, r.selected.headers))
                    });
                *app.prequeued_next.lock().unwrap() = Some((next_idx, next_res.track.clone()));
                app.engine
                    .send(EngineCommand::QueueNext {
                        candidate: next_res.selected,
                        duration_ms: next_res.track.duration_ms,
                        refresher: Some(next_refresher),
                    })
                    .await;
            }
        });
    }

    async fn populate_recommendations(&self, seed: &TrackMeta) {
        let (history, favorites, queue) = {
            let st = self.state.lock().unwrap();
            (st.history.clone(), st.favorites.clone(), st.queue.clone())
        };
        let feedback = self.feedback.lock().unwrap().clone();
        let recs = RecommendationEngine::generate_up_next(
            &self.router,
            seed,
            &history,
            &favorites,
            &queue,
            &feedback,
            8,
        )
        .await;
        let added = recs.len();
        if added > 0 {
            {
                let mut st = self.state.lock().unwrap();
                let still_same_seed = st.current_track.as_ref().is_some_and(|c| {
                    c.provider == seed.provider && c.provider_track_id == seed.provider_track_id
                });
                if !still_same_seed {
                    return;
                }
                st.queue.extend(recs);
                let _ = self.events_tx.send(st.clone());
            }
            self.persist_playback_snapshot();
            self.log(format!("Auto-queued {added} recommended tracks"));
        }
    }

    pub async fn next(self: &Arc<Self>) -> Result<(), String> {
        let (at_end_seed, next_track) = {
            let mut st = self.state.lock().unwrap();
            if st.playback_status == PlaybackStatus::Playing && st.position_ms < 30_000 {
                if let Some(cur) = &st.current_track {
                    self.feedback.lock().unwrap().record_skip(cur);
                }
            }
            if st.queue.is_empty() {
                return Ok(());
            }
            if st.repeat_mode == "one" {
                if let Some(idx) = st.queue_index {
                    if let Some(t) = st.queue.get(idx).cloned() {
                        (None, Some(t))
                    } else {
                        (None, None)
                    }
                } else {
                    (None, None)
                }
            } else {
                let next_idx = if st.shuffle && st.queue.len() > 1 {
                    let cur = st.queue_index.unwrap_or(0);
                    let nanos = std::time::SystemTime::now()
                        .duration_since(std::time::UNIX_EPOCH)
                        .map(|d| d.subsec_nanos() as usize)
                        .unwrap_or(1);
                    let pick = (cur + 1 + (nanos % (st.queue.len() - 1))) % st.queue.len();
                    Some(pick)
                } else {
                    let cand = st.queue_index.map(|i| i + 1).unwrap_or(0);
                    if cand < st.queue.len() {
                        Some(cand)
                    } else if st.repeat_mode == "all" {
                        Some(0)
                    } else {
                        None
                    }
                };

                if let Some(idx) = next_idx {
                    st.queue_index = Some(idx);
                    let t = st.queue[idx].clone();
                    st.current_track = Some(t.clone());
                    st.playback_status = PlaybackStatus::Buffering;
                    st.position_ms = 0;
                    st.duration_ms = t.duration_ms;
                    let _ = self.events_tx.send(st.clone());
                    (None, Some(t))
                } else {
                    (st.current_track.clone(), None)
                }
            }
        };

        if let Some(t) = next_track {
            let mut cur_t = t;
            let mut last_res = self.play_resolved(&cur_t).await;
            let mut attempts = 0;
            while last_res.is_err() && attempts < 3 {
                attempts += 1;
                let fallback_next = {
                    let mut st = self.state.lock().unwrap();
                    let cand = st.queue_index.map(|i| i + 1).unwrap_or(0);
                    if cand < st.queue.len() {
                        st.queue_index = Some(cand);
                        let nt = st.queue[cand].clone();
                        st.current_track = Some(nt.clone());
                        let _ = self.events_tx.send(st.clone());
                        Some(nt)
                    } else {
                        None
                    }
                };
                if let Some(nt) = fallback_next {
                    cur_t = nt;
                    last_res = self.play_resolved(&cur_t).await;
                } else {
                    break;
                }
            }
            let need_more = {
                let st = self.state.lock().unwrap();
                st.queue_index
                    .map(|i| st.queue.len().saturating_sub(i + 1) < 3)
                    .unwrap_or(false)
            };
            if need_more {
                self.spawn_recommendations(cur_t);
            } else {
                self.prefetch_next();
            }
            return last_res;
        }

        if let Some(seed) = at_end_seed {
            self.populate_recommendations(&seed).await;
            let retry_track = {
                let mut st = self.state.lock().unwrap();
                let cand = st.queue_index.map(|i| i + 1).unwrap_or(0);
                if cand < st.queue.len() {
                    st.queue_index = Some(cand);
                    let t = st.queue[cand].clone();
                    st.current_track = Some(t.clone());
                    let _ = self.events_tx.send(st.clone());
                    Some(t)
                } else {
                    None
                }
            };
            if let Some(mut cur_t) = retry_track {
                let mut last_res = self.play_resolved(&cur_t).await;
                let mut attempts = 0;
                while last_res.is_err() && attempts < 3 {
                    attempts += 1;
                    let fallback_next = {
                        let mut st = self.state.lock().unwrap();
                        let cand = st.queue_index.map(|i| i + 1).unwrap_or(0);
                        if cand < st.queue.len() {
                            st.queue_index = Some(cand);
                            let nt = st.queue[cand].clone();
                            st.current_track = Some(nt.clone());
                            let _ = self.events_tx.send(st.clone());
                            Some(nt)
                        } else {
                            None
                        }
                    };
                    if let Some(nt) = fallback_next {
                        cur_t = nt;
                        last_res = self.play_resolved(&cur_t).await;
                    } else {
                        break;
                    }
                }
                let need_more = {
                    let st = self.state.lock().unwrap();
                    st.queue_index
                        .map(|i| st.queue.len().saturating_sub(i + 1) < 3)
                        .unwrap_or(false)
                };
                if need_more {
                    self.spawn_recommendations(cur_t);
                } else {
                    self.prefetch_next();
                }
                return last_res;
            }
        }
        Ok(())
    }

    pub async fn prev(self: &Arc<Self>) -> Result<(), String> {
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
            let res = self.play_resolved(&t).await;
            if res.is_ok() {
                self.prefetch_next();
            }
            res
        } else {
            Ok(())
        }
    }

    async fn play_resolved(&self, track: &TrackMeta) -> Result<(), String> {
        self.play_resolved_with_options(track, true).await
    }

    async fn play_resolved_with_options(
        &self,
        track: &TrackMeta,
        record_history: bool,
    ) -> Result<(), String> {
        let gen_id = self
            .play_generation
            .fetch_add(1, std::sync::atomic::Ordering::SeqCst)
            + 1;
        *self.prequeued_next.lock().unwrap() = None;
        let pref = *self.quality_pref.lock().unwrap();
        match self.router.resolve_for_playback(track, pref).await {
            Ok(res) => {
                if self
                    .play_generation
                    .load(std::sync::atomic::Ordering::SeqCst)
                    != gen_id
                {
                    return Ok(());
                }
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
                let session_key = session_key_for_meta(&res.track);
                let should_record = {
                    let mut last_key = self.last_recorded_session_key.lock().unwrap();
                    let is_same = last_key.as_deref() == Some(session_key.as_str());
                    *last_key = Some(session_key);
                    record_history && !is_same
                };
                let history = if should_record {
                    let _ = self.library.record_play(&res.track);
                    Some(self.library.history(200).unwrap_or_default())
                } else {
                    None
                };
                let tid = track_id_for_meta(&res.track);
                let cached_lyrics = self
                    .store
                    .get_lyrics(&tid)
                    .ok()
                    .flatten()
                    .map(|c| LyricsDocument::from_cached(&c));
                {
                    let mut st = self.state.lock().unwrap();
                    st.active_provider = Some(res.provider_id.clone());
                    st.last_error = None;
                    if let Some(history) = history {
                        st.history = history;
                    }
                    st.lyrics = cached_lyrics.clone();
                    let saved = Self::to_saved_state(&st);
                    let _ = self.events_tx.send(st.clone());
                    drop(st);
                    let _ = self.library.save_playback_state(&saved);
                }
                if cached_lyrics.is_none() {
                    let lyrics_service = self.lyrics_service.clone();
                    let store = self.store.clone();
                    let state = self.state.clone();
                    let events_tx = self.events_tx.clone();
                    let track_meta = res.track.clone();
                    let expected_tid = tid.clone();
                    tokio::spawn(async move {
                        if let Some(doc) = lyrics_service
                            .get_or_fetch(&*store, &expected_tid, &track_meta)
                            .await
                        {
                            let mut st = state.lock().unwrap();
                            let still_current = st
                                .current_track
                                .as_ref()
                                .is_some_and(|cur| track_id_for_meta(cur) == expected_tid);
                            if still_current {
                                st.lyrics = Some(doc);
                                let _ = events_tx.send(st.clone());
                            }
                        }
                    });
                }
                let router_ref = self.router.clone();
                let track_ref = res.track.clone();
                let rt_handle = tokio::runtime::Handle::current();
                let refresher: sfy_audio::source::UrlRefresher = std::sync::Arc::new(move || {
                    let refreshed = rt_handle
                        .block_on(router_ref.resolve_for_playback(&track_ref, pref))
                        .map_err(|e| e.to_string())?;
                    Ok((refreshed.selected.url, refreshed.selected.headers))
                });
                *self.prequeued_next.lock().unwrap() = None;
                self.engine
                    .send(EngineCommand::LoadAndPlay {
                        candidate: res.selected,
                        duration_ms: res.track.duration_ms,
                        refresher: Some(refresher),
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
        self.persist_playback_snapshot();
    }

    pub async fn resume(self: &Arc<Self>) {
        let (needs_start, track_to_play, seek_to_ms) = {
            let st = self.state.lock().unwrap();
            let stopped = matches!(
                st.playback_status,
                PlaybackStatus::Stopped | PlaybackStatus::Error
            );
            (stopped, st.current_track.clone(), st.position_ms)
        };
        if needs_start {
            if let Some(track) = track_to_play {
                if self.play_resolved_with_options(&track, false).await.is_ok() {
                    if seek_to_ms > 1000 {
                        self.engine.send(EngineCommand::Seek(seek_to_ms)).await;
                    }
                    self.prefetch_next();
                }
                return;
            }
        }
        self.engine.send(EngineCommand::Resume).await;
    }

    pub async fn seek(&self, position_ms: u64) {
        *self.last_seek_at.lock().unwrap() = Some(std::time::Instant::now());
        {
            let mut st = self.state.lock().unwrap();
            st.position_ms = position_ms;
        }
        self.persist_playback_snapshot();
        self.engine.send(EngineCommand::Seek(position_ms)).await;
    }

    pub fn adjust_lyrics_offset(&self, delta_ms: i64) {
        let mut st = self.state.lock().unwrap();
        let Some(track) = st.current_track.clone() else {
            return;
        };
        let Some(mut doc) = st.lyrics.clone() else {
            return;
        };
        doc.offset_ms = doc.offset_ms.saturating_add(delta_ms);
        let tid = track_id_for_meta(&track);
        let _ = self.store.save_lyrics(&CachedLyrics {
            track_id: tid,
            source: doc.source.clone(),
            synced_lrc: doc.synced_lrc.clone(),
            plain_text: doc.plain_text.clone(),
            offset_ms: doc.offset_ms,
            user_corrected: doc.user_corrected,
        });
        st.lyrics = Some(doc);
        let _ = self.events_tx.send(st.clone());
    }

    pub fn save_user_lyrics(
        &self,
        synced_lrc: Option<String>,
        plain_text: Option<String>,
    ) -> Result<(), String> {
        let mut st = self.state.lock().unwrap();
        let track = st
            .current_track
            .clone()
            .ok_or_else(|| "No active track".to_string())?;
        let tid = track_id_for_meta(&track);
        let offset_ms = st.lyrics.as_ref().map(|l| l.offset_ms).unwrap_or(0);
        let entry = CachedLyrics {
            track_id: tid,
            source: "user".into(),
            synced_lrc: synced_lrc.clone(),
            plain_text: plain_text.clone(),
            offset_ms,
            user_corrected: true,
        };
        self.store.save_lyrics(&entry).map_err(|e| e.to_string())?;
        let mut doc = LyricsDocument::from_cached(&entry);
        if doc.lines.is_empty() {
            if let Some(lrc) = &synced_lrc {
                doc.lines = parse_lrc(lrc);
            }
        }
        st.lyrics = Some(doc);
        let _ = self.events_tx.send(st.clone());
        Ok(())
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
        fn get_lyrics(
            &self,
            _: &sfy_domain::TrackId,
        ) -> Result<Option<sfy_ports::CachedLyrics>, sfy_domain::StoreError> {
            Ok(None)
        }
        fn save_lyrics(&self, _: &sfy_ports::CachedLyrics) -> Result<(), sfy_domain::StoreError> {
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
