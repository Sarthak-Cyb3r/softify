//! UniFFI composition root (the ONLY crate Kotlin sees).
//! Wires concrete providers and store into `sfy-app` and protects every FFI entry point with `catch_unwind`.

use sfy_app::{AppStateSnapshot, SoftifyApp};
use sfy_audio::{EngineHandle, PlaybackStatus};
use sfy_domain::{ArtistRef, ProviderId, ProviderTrackId, QualityPreference, TrackMeta};
use sfy_ports::MusicProvider;
use sfy_prov_saavn::SaavnProvider;
use sfy_prov_ytmusic::{YtMusicConfig, YtMusicProvider};
use sfy_store::SqliteStore;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use tokio::runtime::Runtime;

uniffi::setup_scaffolding!();

#[derive(Debug, Clone, uniffi::Record)]
pub struct CoreConfig {
    pub data_dir: String,
    pub cache_dir: String,
    pub ytm_cookie: Option<String>,
    pub piped_instances: Vec<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTrack {
    pub provider: String,
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: Option<String>,
    pub duration_ms: Option<u64>,
    pub artwork_url: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiProviderDiag {
    pub provider_id: String,
    pub status: String,
    pub result_count: u32,
    pub error: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiFormatInfo {
    pub codec: String,
    pub bitrate_kbps: Option<u32>,
    pub bitrate_source: String,
    pub source_sample_rate_hz: u32,
    pub output_sample_rate_hz: u32,
    pub output_device: String,
    pub resampled: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPlaylistSummary {
    pub id: String,
    pub name: String,
    pub track_count: u32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiStateSnapshot {
    pub status: String,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    pub current_track: Option<FfiTrack>,
    pub active_provider: Option<String>,
    pub format: Option<FfiFormatInfo>,
    pub last_error: Option<String>,
    pub provider_diagnostics: Vec<FfiProviderDiag>,
    pub logs: Vec<String>,
    pub restored_from_backup: bool,
    pub repeat_mode: String,
    pub shuffle: bool,
    pub reduce_effects: bool,
    pub queue: Vec<FfiTrack>,
    pub queue_index: Option<u32>,
    pub favorites: Vec<FfiTrack>,
    pub history: Vec<FfiTrack>,
    pub playlists: Vec<FfiPlaylistSummary>,
    pub lyrics: Option<FfiLyrics>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLyricsLine {
    pub start_ms: u64,
    pub end_ms: Option<u64>,
    pub text: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLyrics {
    pub source: String,
    pub is_synced: bool,
    pub offset_ms: i64,
    pub user_corrected: bool,
    pub lines: Vec<FfiLyricsLine>,
    pub plain_text: Option<String>,
}

#[derive(Debug, Clone, uniffi::Error, thiserror::Error)]
pub enum FfiError {
    #[error("core initialization failed: {reason}")]
    Init { reason: String },
    #[error("core error: {reason}")]
    Command { reason: String },
    #[error("internal panic caught: {reason}")]
    InternalPanic { reason: String },
}

#[uniffi::export(callback_interface)]
pub trait CoreEventListener: Send + Sync {
    fn on_state_changed(&self, snapshot: FfiStateSnapshot);
    fn on_error(&self, message: String);
}

#[derive(uniffi::Object)]
pub struct SoftifyCore {
    runtime: Runtime,
    app: Arc<SoftifyApp>,
    listener: Arc<Mutex<Option<Box<dyn CoreEventListener>>>>,
}

fn to_ffi_track(t: &TrackMeta) -> FfiTrack {
    FfiTrack {
        provider: t.provider.0.clone(),
        id: t.provider_track_id.0.clone(),
        title: t.title.clone(),
        artist: t
            .artists
            .iter()
            .map(|a| a.name.as_str())
            .collect::<Vec<_>>()
            .join(", "),
        album: t.album.clone(),
        duration_ms: t.duration_ms,
        artwork_url: t.artwork_url.clone(),
    }
}

fn from_ffi_track(track: FfiTrack) -> TrackMeta {
    TrackMeta {
        provider: ProviderId(track.provider),
        provider_track_id: ProviderTrackId(track.id),
        title: track.title,
        artists: vec![ArtistRef {
            id: None,
            name: track.artist,
        }],
        album: track.album,
        album_id: None,
        duration_ms: track.duration_ms,
        artwork_url: track.artwork_url,
        explicit: false,
        isrc: None,
    }
}

fn to_ffi_snapshot(s: &AppStateSnapshot) -> FfiStateSnapshot {
    let status = match s.playback_status {
        PlaybackStatus::Stopped => "Stopped",
        PlaybackStatus::Buffering => "Buffering",
        PlaybackStatus::Playing => "Playing",
        PlaybackStatus::Paused => "Paused",
        PlaybackStatus::Error => "Error",
    }
    .to_string();

    FfiStateSnapshot {
        status,
        position_ms: s.position_ms,
        duration_ms: s.duration_ms,
        current_track: s.current_track.as_ref().map(to_ffi_track),
        active_provider: s.active_provider.clone(),
        format: s.format_report.as_ref().map(|f| FfiFormatInfo {
            codec: format!("{:?}", f.source_codec),
            bitrate_kbps: f.source_bitrate_kbps,
            bitrate_source: format!("{:?}", f.bitrate_source),
            source_sample_rate_hz: f.source_sample_rate_hz,
            output_sample_rate_hz: f.output_sample_rate_hz,
            output_device: f.output_device.clone(),
            resampled: f.resampled,
        }),
        last_error: s.last_error.clone(),
        provider_diagnostics: s
            .provider_diagnostics
            .iter()
            .map(|d| FfiProviderDiag {
                provider_id: d.provider_id.clone(),
                status: d.status.clone(),
                result_count: d.result_count as u32,
                error: d.error.clone(),
            })
            .collect(),
        logs: s.logs.clone(),
        restored_from_backup: s.restored_from_backup,
        repeat_mode: s.repeat_mode.clone(),
        shuffle: s.shuffle,
        reduce_effects: s.reduce_effects,
        queue: s.queue.iter().map(to_ffi_track).collect(),
        queue_index: s.queue_index.map(|i| i as u32),
        favorites: s.favorites.iter().map(to_ffi_track).collect(),
        history: s.history.iter().map(to_ffi_track).collect(),
        playlists: s
            .playlists
            .iter()
            .map(|p| FfiPlaylistSummary {
                id: p.id.clone(),
                name: p.name.clone(),
                track_count: p.track_count,
            })
            .collect(),
        lyrics: s.lyrics.as_ref().map(|l| FfiLyrics {
            source: l.source.clone(),
            is_synced: l.is_synced(),
            offset_ms: l.offset_ms,
            user_corrected: l.user_corrected,
            lines: l
                .lines
                .iter()
                .map(|line| FfiLyricsLine {
                    start_ms: line.start_ms,
                    end_ms: line.end_ms,
                    text: line.text.clone(),
                })
                .collect(),
            plain_text: l.plain_text.clone(),
        }),
    }
}

fn guard_ffi<T, F>(f: F) -> Result<T, FfiError>
where
    F: FnOnce() -> Result<T, FfiError>,
{
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(res) => res,
        Err(_) => Err(FfiError::InternalPanic {
            reason: "unexpected Rust panic intercepted at FFI boundary".into(),
        }),
    }
}

#[uniffi::export]
impl SoftifyCore {
    #[uniffi::constructor]
    pub fn new(config: CoreConfig) -> Result<Arc<Self>, FfiError> {
        guard_ffi(|| {
            let runtime = Runtime::new().map_err(|e| FfiError::Init {
                reason: e.to_string(),
            })?;

            let db_path = PathBuf::from(&config.data_dir).join("softify_user.sqlite");
            let backup_dir = PathBuf::from(&config.data_dir).join("backups");
            let store = SqliteStore::open(&db_path, &backup_dir).map_err(|e| FfiError::Init {
                reason: e.to_string(),
            })?;
            let restored = store.restored_from_backup;
            let store_arc = Arc::new(store);

            let providers: Vec<Arc<dyn MusicProvider>> = vec![
                Arc::new(SaavnProvider::new()),
                Arc::new(YtMusicProvider::new(YtMusicConfig {
                    cookie: config.ytm_cookie.clone(),
                    piped_instances: config.piped_instances.clone(),
                })),
            ];
            let priority = vec!["jiosaavn".into(), "ytmusic".into()];

            let app = runtime.block_on(async {
                let engine = EngineHandle::spawn_default();
                SoftifyApp::new(providers, priority, engine, store_arc, restored)
            });

            let listener: Arc<Mutex<Option<Box<dyn CoreEventListener>>>> =
                Arc::new(Mutex::new(None));
            let listener_clone = listener.clone();
            let mut rx = app.subscribe();
            runtime.spawn(async move {
                while let Ok(snap) = rx.recv().await {
                    let ffi_snap = to_ffi_snapshot(&snap);
                    if let Ok(guard) = listener_clone.lock() {
                        if let Some(ref cb) = *guard {
                            cb.on_state_changed(ffi_snap);
                        }
                    }
                }
            });

            Ok(Arc::new(Self {
                runtime,
                app,
                listener,
            }))
        })
    }

    pub fn set_listener(&self, listener: Box<dyn CoreEventListener>) {
        if let Ok(mut g) = self.listener.lock() {
            let snap = to_ffi_snapshot(&self.app.snapshot());
            listener.on_state_changed(snap);
            *g = Some(listener);
        }
    }

    pub fn current_state(&self) -> FfiStateSnapshot {
        to_ffi_snapshot(&self.app.snapshot())
    }

    pub fn search(&self, query: String, limit: u32) -> Result<Vec<FfiTrack>, FfiError> {
        guard_ffi(|| {
            let items = self.runtime.block_on(self.app.search(&query, limit));
            Ok(items.iter().map(to_ffi_track).collect())
        })
    }

    pub fn play_track(&self, track: FfiTrack) -> Result<(), FfiError> {
        guard_ffi(|| {
            let meta = TrackMeta {
                provider: ProviderId(track.provider),
                provider_track_id: ProviderTrackId(track.id),
                title: track.title,
                artists: vec![ArtistRef {
                    id: None,
                    name: track.artist,
                }],
                album: track.album,
                album_id: None,
                duration_ms: track.duration_ms,
                artwork_url: track.artwork_url,
                explicit: false,
                isrc: None,
            };
            self.runtime
                .block_on(self.app.play_track(meta))
                .map_err(|reason| FfiError::Command { reason })
        })
    }

    pub fn pause(&self) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.runtime.block_on(self.app.pause());
            Ok(())
        })
    }

    pub fn resume(&self) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.runtime.block_on(self.app.resume());
            Ok(())
        })
    }

    pub fn seek(&self, position_ms: u64) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.runtime.block_on(self.app.seek(position_ms));
            Ok(())
        })
    }

    pub fn next(&self) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.runtime
                .block_on(self.app.next())
                .map_err(|reason| FfiError::Command { reason })
        })
    }

    pub fn prev(&self) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.runtime
                .block_on(self.app.prev())
                .map_err(|reason| FfiError::Command { reason })
        })
    }

    pub fn set_quality_mode(&self, mode: String) -> Result<(), FfiError> {
        guard_ffi(|| {
            let pref = match mode.as_str() {
                "max" => QualityPreference::MaxQuality,
                "saver" => QualityPreference::DataSaver,
                _ => QualityPreference::Prefer320,
            };
            self.app.set_quality_preference(pref);
            Ok(())
        })
    }

    pub fn enqueue(&self, track: FfiTrack) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.runtime
                .block_on(self.app.enqueue(from_ffi_track(track)));
            Ok(())
        })
    }

    pub fn play_next(&self, track: FfiTrack) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.runtime
                .block_on(self.app.play_next(from_ffi_track(track)));
            Ok(())
        })
    }

    pub fn clear_queue(&self) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.runtime.block_on(self.app.clear_queue());
            Ok(())
        })
    }

    pub fn adjust_lyrics_offset(&self, delta_ms: i64) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.app.adjust_lyrics_offset(delta_ms);
            Ok(())
        })
    }

    pub fn save_user_lyrics(
        &self,
        synced_lrc: Option<String>,
        plain_text: Option<String>,
    ) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.app
                .save_user_lyrics(synced_lrc, plain_text)
                .map_err(|reason| FfiError::Command { reason })
        })
    }

    pub fn toggle_favorite(&self, track: FfiTrack) -> Result<bool, FfiError> {
        guard_ffi(|| Ok(self.app.toggle_favorite(from_ffi_track(track))))
    }

    pub fn create_playlist(&self, name: String) -> Result<String, FfiError> {
        guard_ffi(|| {
            self.app
                .create_playlist(&name)
                .map_err(|reason| FfiError::Command { reason })
        })
    }

    pub fn add_to_playlist(&self, playlist_id: String, track: FfiTrack) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.app
                .add_to_playlist(&playlist_id, from_ffi_track(track))
                .map_err(|reason| FfiError::Command { reason })
        })
    }

    pub fn playlist_tracks(&self, playlist_id: String) -> Result<Vec<FfiTrack>, FfiError> {
        guard_ffi(|| {
            Ok(self
                .app
                .playlist_tracks(&playlist_id)
                .iter()
                .map(to_ffi_track)
                .collect())
        })
    }

    pub fn toggle_shuffle(&self) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.app.toggle_shuffle();
            Ok(())
        })
    }

    pub fn cycle_repeat(&self) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.app.cycle_repeat();
            Ok(())
        })
    }

    pub fn set_reduce_effects(&self, enabled: bool) -> Result<(), FfiError> {
        guard_ffi(|| {
            self.app.set_reduce_effects(enabled);
            Ok(())
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn ffi_core_initializes_and_emits_snapshot() {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("softify-ffi-{nanos}"));
        let core = SoftifyCore::new(CoreConfig {
            data_dir: dir.to_string_lossy().into(),
            cache_dir: dir.to_string_lossy().into(),
            ytm_cookie: None,
            piped_instances: vec![],
        })
        .unwrap();
        let state = core.current_state();
        assert_eq!(state.status, "Stopped");
        assert!(!state.logs.is_empty());
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn relaunch_restores_queue_playlists_favorites_and_settings() {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("softify-relaunch-{nanos}"));
        let cfg = CoreConfig {
            data_dir: dir.to_string_lossy().into(),
            cache_dir: dir.to_string_lossy().into(),
            ytm_cookie: None,
            piped_instances: vec![],
        };

        let sample = FfiTrack {
            provider: "jiosaavn".into(),
            id: "k-1".into(),
            title: "Kesariya".into(),
            artist: "Arijit Singh".into(),
            album: Some("Brahmastra".into()),
            duration_ms: Some(268_000),
            artwork_url: None,
        };

        {
            let core = SoftifyCore::new(cfg.clone()).unwrap();
            core.enqueue(sample.clone()).unwrap();
            assert!(core.toggle_favorite(sample.clone()).unwrap());
            let pl_id = core.create_playlist("Road Trip".into()).unwrap();
            core.add_to_playlist(pl_id, sample.clone()).unwrap();
            core.toggle_shuffle().unwrap();
            core.cycle_repeat().unwrap();
            core.set_reduce_effects(true).unwrap();
        }

        let relaunched = SoftifyCore::new(cfg).unwrap();
        let st = relaunched.current_state();
        assert_eq!(st.queue.len(), 1);
        assert_eq!(st.queue[0].title, "Kesariya");
        assert_eq!(st.favorites.len(), 1);
        assert_eq!(st.playlists.len(), 1);
        assert_eq!(st.playlists[0].name, "Road Trip");
        assert_eq!(st.playlists[0].track_count, 1);
        assert!(st.shuffle);
        assert_eq!(st.repeat_mode, "all");
        assert!(st.reduce_effects);

        let _ = std::fs::remove_dir_all(dir);
    }
}
