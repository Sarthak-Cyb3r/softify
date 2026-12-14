mod ota;

use ota::{OtaManager, OtaStatus};
use sfy_app::{AppStateSnapshot, ArtistProfileDto, ImportSummaryDto, SoftifyApp};
use sfy_audio::EngineHandle;
use sfy_domain::{QualityPreference, TrackMeta};
use sfy_ports::{MusicProvider, PlatformServices};
use sfy_prov_saavn::SaavnProvider;
use sfy_prov_ytmusic::{YtMusicConfig, YtMusicProvider};
use sfy_store::SqliteStore;
use std::path::PathBuf;
use std::sync::Arc;
use tauri::{AppHandle, Emitter, Manager, State};

struct AppState {
    app: Arc<SoftifyApp>,
    ota: Arc<OtaManager>,
}

fn default_data_dir(app_handle: &AppHandle) -> PathBuf {
    #[cfg(target_os = "linux")]
    {
        let _ = app_handle;
        return sfy_plat_linux::LinuxPlatformServices::new("softify").data_dir().into();
    }
    #[cfg(not(target_os = "linux"))]
    {
        app_handle
            .path()
            .app_data_dir()
            .unwrap_or_else(|_| std::env::temp_dir().join("softify"))
    }
}

#[tauri::command]
fn get_state(state: State<'_, AppState>) -> AppStateSnapshot {
    state.app.snapshot()
}

#[tauri::command]
async fn search(state: State<'_, AppState>, query: String, limit: u32) -> Result<Vec<TrackMeta>, String> {
    Ok(state.app.search(&query, limit).await)
}

#[tauri::command]
async fn play_track(state: State<'_, AppState>, track: TrackMeta) -> Result<(), String> {
    state.app.play_track(track).await
}

#[tauri::command]
async fn enqueue(state: State<'_, AppState>, track: TrackMeta) -> Result<(), String> {
    state.app.enqueue(track).await;
    Ok(())
}

#[tauri::command]
async fn play_next(state: State<'_, AppState>, track: TrackMeta) -> Result<(), String> {
    state.app.play_next(track).await;
    Ok(())
}

#[tauri::command]
async fn clear_queue(state: State<'_, AppState>) -> Result<(), String> {
    state.app.clear_queue().await;
    Ok(())
}

#[tauri::command]
async fn pause(state: State<'_, AppState>) -> Result<(), String> {
    state.app.pause().await;
    Ok(())
}

#[tauri::command]
async fn resume(state: State<'_, AppState>) -> Result<(), String> {
    state.app.resume().await;
    Ok(())
}

#[tauri::command]
async fn seek(state: State<'_, AppState>, position_ms: u64) -> Result<(), String> {
    state.app.seek(position_ms).await;
    Ok(())
}

#[tauri::command]
async fn next(state: State<'_, AppState>) -> Result<(), String> {
    state.app.next().await
}

#[tauri::command]
async fn prev(state: State<'_, AppState>) -> Result<(), String> {
    state.app.prev().await
}

#[tauri::command]
fn set_quality_mode(state: State<'_, AppState>, mode: String) {
    let pref = match mode.as_str() {
        "max" => QualityPreference::MaxQuality,
        "saver" => QualityPreference::DataSaver,
        _ => QualityPreference::Prefer320,
    };
    state.app.set_quality_preference(pref);
}

#[tauri::command]
fn set_eq_enabled(state: State<'_, AppState>, enabled: bool) {
    state.app.set_eq_enabled(enabled);
}

#[tauri::command]
fn set_eq_bands(state: State<'_, AppState>, gains_db: Vec<f32>, preamp_db: f32) {
    state.app.set_eq_bands(gains_db, preamp_db);
}

#[tauri::command]
fn set_mix_config(state: State<'_, AppState>, gapless: bool, crossfade_ms: u32) {
    state.app.set_mix_config(gapless, crossfade_ms);
}

#[tauri::command]
#[allow(clippy::too_many_arguments)]
fn set_spatial_config(
    state: State<'_, AppState>,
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
    state.app.set_spatial_config(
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

#[tauri::command]
async fn import_spotify_playlist(
    state: State<'_, AppState>,
    input: String,
    name: Option<String>,
) -> Result<ImportSummaryDto, String> {
    state.app.import_spotify_playlist(&input, name).await
}

#[tauri::command]
fn toggle_favorite(state: State<'_, AppState>, track: TrackMeta) -> bool {
    state.app.toggle_favorite(track)
}

#[tauri::command]
fn create_playlist(state: State<'_, AppState>, name: String) -> Result<String, String> {
    state.app.create_playlist(&name)
}

#[tauri::command]
fn add_to_playlist(state: State<'_, AppState>, playlist_id: String, track: TrackMeta) -> Result<(), String> {
    state.app.add_to_playlist(&playlist_id, track)
}

#[tauri::command]
fn playlist_tracks(state: State<'_, AppState>, playlist_id: String) -> Vec<TrackMeta> {
    state.app.playlist_tracks(&playlist_id)
}

#[tauri::command]
fn rename_playlist(
    state: State<'_, AppState>,
    playlist_id: String,
    name: String,
) -> Result<(), String> {
    state.app.rename_playlist(&playlist_id, &name)
}

#[tauri::command]
fn delete_playlist(state: State<'_, AppState>, playlist_id: String) -> Result<(), String> {
    state.app.delete_playlist(&playlist_id)
}

#[tauri::command]
fn remove_from_playlist(
    state: State<'_, AppState>,
    playlist_id: String,
    track: TrackMeta,
) -> Result<(), String> {
    state.app.remove_from_playlist(&playlist_id, track)
}

#[tauri::command]
async fn get_artist_profile(
    state: State<'_, AppState>,
    name: String,
) -> Result<ArtistProfileDto, String> {
    Ok(state.app.artist_profile(&name).await)
}

#[tauri::command]
fn toggle_shuffle(state: State<'_, AppState>) {
    state.app.toggle_shuffle();
}

#[tauri::command]
fn cycle_repeat(state: State<'_, AppState>) {
    state.app.cycle_repeat();
}

#[tauri::command]
fn set_reduce_effects(state: State<'_, AppState>, enabled: bool) {
    state.app.set_reduce_effects(enabled);
}

#[tauri::command]
fn adjust_lyrics_offset(state: State<'_, AppState>, delta_ms: i64) {
    state.app.adjust_lyrics_offset(delta_ms);
}

#[tauri::command]
fn save_user_lyrics(
    state: State<'_, AppState>,
    synced_lrc: Option<String>,
    plain_text: Option<String>,
) -> Result<(), String> {
    state.app.save_user_lyrics(synced_lrc, plain_text)
}

#[tauri::command]
fn get_ota_status(state: State<'_, AppState>) -> OtaStatus {
    state.ota.status(false, None)
}

#[tauri::command]
async fn check_ota_update(
    state: State<'_, AppState>,
    manifest_url: Option<String>,
) -> Result<OtaStatus, String> {
    state.ota.check_and_install(manifest_url.as_deref()).await
}

#[tauri::command]
fn rollback_ota(state: State<'_, AppState>) -> Result<OtaStatus, String> {
    state.ota.rollback()
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .setup(|app| {
            let data_dir = default_data_dir(app.handle());
            let db_path = data_dir.join("softify_user.sqlite");
            let backup_dir = data_dir.join("backups");
            let store = SqliteStore::open(&db_path, &backup_dir)
                .map_err(|e| std::io::Error::other(e.to_string()))?;
            let restored = store.restored_from_backup;
            let store_arc = Arc::new(store);

            let providers: Vec<Arc<dyn MusicProvider>> = vec![
                Arc::new(SaavnProvider::new()),
                Arc::new(YtMusicProvider::new(YtMusicConfig::default())),
            ];
            let priority = vec!["jiosaavn".into(), "ytmusic".into()];

            let core = tauri::async_runtime::block_on(async {
                let engine = EngineHandle::spawn_default();
                SoftifyApp::new(providers, priority, engine, store_arc, restored)
            });

            let mut rx = core.subscribe();
            let handle = app.handle().clone();
            tauri::async_runtime::spawn(async move {
                loop {
                    match rx.recv().await {
                        Ok(snap) => {
                            let _ = handle.emit("softify://state", &snap);
                        }
                        Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => continue,
                        Err(tokio::sync::broadcast::error::RecvError::Closed) => break,
                    }
                }
            });

            let ota = Arc::new(OtaManager::new(&data_dir, env!("CARGO_PKG_VERSION")));
            app.manage(AppState { app: core, ota });
            Ok(())
        })
        .register_uri_scheme_protocol("softify-ota", |ctx, request| {
            let app_handle = ctx.app_handle();
            let path = request.uri().path();
            if let Some(state) = app_handle.try_state::<AppState>() {
                if let Some((bytes, mime)) = state.ota.serve_asset(path) {
                    return tauri::http::Response::builder()
                        .status(200)
                        .header("Content-Type", mime)
                        .header("Access-Control-Allow-Origin", "*")
                        .body(bytes)
                        .unwrap_or_default();
                }
            }
            tauri::http::Response::builder()
                .status(404)
                .header("Access-Control-Allow-Origin", "*")
                .body(Vec::new())
                .unwrap_or_default()
        })
        .on_window_event(|window, event| {
            if matches!(
                event,
                tauri::WindowEvent::CloseRequested { .. } | tauri::WindowEvent::Destroyed
            ) {
                if let Some(state) = window.try_state::<AppState>() {
                    state.app.persist_playback_snapshot();
                }
            }
        })
        .invoke_handler(tauri::generate_handler![
            get_state,
            search,
            play_track,
            enqueue,
            play_next,
            clear_queue,
            pause,
            resume,
            seek,
            next,
            prev,
            set_quality_mode,
            set_eq_enabled,
            set_eq_bands,
            set_mix_config,
            set_spatial_config,
            import_spotify_playlist,
            toggle_favorite,
            create_playlist,
            add_to_playlist,
            playlist_tracks,
            rename_playlist,
            delete_playlist,
            remove_from_playlist,
            get_artist_profile,
            toggle_shuffle,
            cycle_repeat,
            set_reduce_effects,
            adjust_lyrics_offset,
            save_user_lyrics,
            get_ota_status,
            check_ota_update,
            rollback_ota,
        ])
        .run(tauri::generate_context!())
        .expect("error while running Softify Tauri application");
}
