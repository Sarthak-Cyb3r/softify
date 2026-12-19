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
async fn play_tracks_batch(
    state: State<'_, AppState>,
    tracks: Vec<TrackMeta>,
    shuffle: bool,
) -> Result<(), String> {
    state.app.play_tracks_batch(tracks, shuffle).await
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

#[derive(serde::Serialize, Clone)]
struct SpotifyWebPlaylistDto {
    id: String,
    name: String,
    owner: String,
    track_count: u64,
    image_url: Option<String>,
    url: String,
}

#[derive(serde::Serialize, Clone)]
struct SpotifyWebSessionDto {
    display_name: String,
    access_token: String,
    playlists: Vec<SpotifyWebPlaylistDto>,
}

#[tauri::command]
fn open_spotify_login(app: AppHandle) -> Result<(), String> {
    if let Some(win) = app.get_webview_window("spotify-login") {
        let _ = win.set_focus();
        return Ok(());
    }
    let parsed: tauri::Url = "https://open.spotify.com/"
        .parse()
        .map_err(|e| format!("Invalid Spotify URL: {e}"))?;
    let login_win = tauri::WebviewWindowBuilder::new(
        &app,
        "spotify-login",
        tauri::WebviewUrl::External(parsed.clone()),
    )
    .title("Sign in to Spotify — Softify Web Client")
    .inner_size(980.0, 720.0)
    .center()
    .build()
    .map_err(|e| e.to_string())?;

    // Auto-extract the sp_dc session cookie once the user signs in on open.spotify.com.
    let app_handle = app.clone();
    tauri::async_runtime::spawn(async move {
        let mut last_sp_dc: Option<String> = None;
        for _ in 0..240 {
            tokio::time::sleep(std::time::Duration::from_millis(1500)).await;
            let Some(win) = app_handle.get_webview_window("spotify-login") else {
                break;
            };
            let sp_dc_opt = win
                .cookies_for_url(parsed.clone())
                .ok()
                .and_then(|cookies| {
                    cookies
                        .into_iter()
                        .find(|c| c.name() == "sp_dc")
                        .map(|c| c.value().to_string())
                })
                .filter(|v| !v.is_empty());

            if let Some(sp_dc) = sp_dc_opt {
                if last_sp_dc.as_deref() == Some(sp_dc.as_str()) {
                    continue;
                }
                last_sp_dc = Some(sp_dc.clone());
                if let Ok(session) = fetch_spotify_web_playlists(sp_dc).await {
                    let _ = app_handle.emit("softify://spotify-session", session);
                    let _ = win.close();
                    break;
                }
            }
        }
        let _ = login_win;
    });
    Ok(())
}

#[tauri::command]
fn close_spotify_login(app: AppHandle) {
    if let Some(win) = app.get_webview_window("spotify-login") {
        let _ = win.close();
    }
}

#[tauri::command]
async fn fetch_spotify_web_playlists(input: String) -> Result<SpotifyWebSessionDto, String> {
    let trimmed = input.trim();
    if trimmed.is_empty() {
        return Err("Please enter a Spotify access token or sp_dc cookie.".to_string());
    }

    let client = reqwest::Client::builder()
        .user_agent("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36")
        .timeout(std::time::Duration::from_secs(20))
        .build()
        .map_err(|e| e.to_string())?;

    // If the user pasted an sp_dc cookie value (or "sp_dc=..."), exchange it for a web-player token.
    let access_token = if trimmed.starts_with("BQ") || trimmed.starts_with("ey") {
        trimmed.to_string()
    } else {
        let cookie_val = trimmed
            .strip_prefix("sp_dc=")
            .unwrap_or(trimmed)
            .split(';')
            .next()
            .unwrap_or(trimmed)
            .trim();
        let resp = client
            .get("https://open.spotify.com/get_access_token?reason=transport&productType=web_player")
            .header("Cookie", format!("sp_dc={cookie_val}"))
            .header("App-Platform", "WebPlayer")
            .send()
            .await
            .map_err(|e| format!("Failed to reach Spotify Web Client: {e}"))?;
        if !resp.status().is_success() {
            return Err(format!("Spotify Web Client returned HTTP {}", resp.status()));
        }
        let body: serde_json::Value = resp.json().await.map_err(|e| e.to_string())?;
        if body
            .get("isAnonymous")
            .and_then(|v| v.as_bool())
            .unwrap_or(true)
        {
            return Err("Session is not signed in. Please sign in on open.spotify.com and try again.".to_string());
        }
        body.get("accessToken")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string())
            .ok_or_else(|| "Spotify response did not contain an accessToken.".to_string())?
    };

    let me_resp = client
        .get("https://api.spotify.com/v1/me")
        .bearer_auth(&access_token)
        .send()
        .await
        .map_err(|e| format!("Failed to load Spotify profile: {e}"))?;
    if !me_resp.status().is_success() {
        return Err(format!(
            "Spotify token rejected (HTTP {}).",
            me_resp.status()
        ));
    }
    let me_json: serde_json::Value = me_resp.json().await.map_err(|e| e.to_string())?;
    let display_name = me_json
        .get("display_name")
        .and_then(|v| v.as_str())
        .or_else(|| me_json.get("id").and_then(|v| v.as_str()))
        .unwrap_or("Spotify User")
        .to_string();

    let mut playlists = Vec::new();
    let mut next_url = Some("https://api.spotify.com/v1/me/playlists?limit=50".to_string());
    let mut pages = 0usize;
    while let Some(url) = next_url.take() {
        if pages >= 10 {
            break;
        }
        pages += 1;
        let resp = client
            .get(&url)
            .bearer_auth(&access_token)
            .send()
            .await
            .map_err(|e| format!("Failed to load Spotify playlists: {e}"))?;
        if !resp.status().is_success() {
            break;
        }
        let page: serde_json::Value = resp.json().await.map_err(|e| e.to_string())?;
        if let Some(items) = page.get("items").and_then(|v| v.as_array()) {
            for item in items {
                let Some(id) = item.get("id").and_then(|v| v.as_str()) else {
                    continue;
                };
                let name = item
                    .get("name")
                    .and_then(|v| v.as_str())
                    .unwrap_or("Untitled")
                    .to_string();
                let owner = item
                    .pointer("/owner/display_name")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string();
                let track_count = item
                    .pointer("/tracks/total")
                    .and_then(|v| v.as_u64())
                    .unwrap_or(0);
                let image_url = item
                    .pointer("/images/0/url")
                    .and_then(|v| v.as_str())
                    .map(|s| s.to_string());
                playlists.push(SpotifyWebPlaylistDto {
                    id: id.to_string(),
                    name,
                    owner,
                    track_count,
                    image_url,
                    url: format!("https://open.spotify.com/playlist/{id}"),
                });
            }
        }
        next_url = page
            .get("next")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string());
    }

    Ok(SpotifyWebSessionDto {
        display_name,
        access_token,
        playlists,
    })
}

#[tauri::command]
async fn import_spotify_playlist(
    app: AppHandle,
    state: State<'_, AppState>,
    input: String,
    name: Option<String>,
) -> Result<ImportSummaryDto, String> {
    #[derive(serde::Serialize, Clone)]
    struct ImportProgress {
        done: usize,
        total: usize,
    }
    let handle = app.clone();
    state
        .app
        .import_spotify_playlist_with_progress(&input, name, move |done, total| {
            let _ = handle.emit("softify://import-progress", ImportProgress { done, total });
        })
        .await
}

#[tauri::command]
async fn toggle_favorite(state: State<'_, AppState>, track: TrackMeta) -> Result<bool, String> {
    let app = state.app.clone();
    tokio::task::spawn_blocking(move || app.toggle_favorite(track))
        .await
        .map_err(|e| e.to_string())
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
async fn toggle_shuffle(state: State<'_, AppState>) -> Result<(), String> {
    let app = state.app.clone();
    tokio::task::spawn_blocking(move || app.toggle_shuffle())
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn cycle_repeat(state: State<'_, AppState>) -> Result<(), String> {
    let app = state.app.clone();
    tokio::task::spawn_blocking(move || app.cycle_repeat())
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn set_reduce_effects(state: State<'_, AppState>, enabled: bool) -> Result<(), String> {
    let app = state.app.clone();
    tokio::task::spawn_blocking(move || app.set_reduce_effects(enabled))
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn adjust_lyrics_offset(state: State<'_, AppState>, delta_ms: i64) -> Result<(), String> {
    let app = state.app.clone();
    tokio::task::spawn_blocking(move || app.adjust_lyrics_offset(delta_ms))
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn save_user_lyrics(
    state: State<'_, AppState>,
    synced_lrc: Option<String>,
    plain_text: Option<String>,
) -> Result<(), String> {
    let app = state.app.clone();
    tokio::task::spawn_blocking(move || app.save_user_lyrics(synced_lrc, plain_text))
        .await
        .map_err(|e| e.to_string())?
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

#[cfg(target_os = "linux")]
fn snapshot_to_mpris_state(snap: &AppStateSnapshot) -> sfy_plat_linux::MprisState {
    use sfy_audio::PlaybackStatus;

    let playback_status = match snap.playback_status {
        PlaybackStatus::Playing | PlaybackStatus::Buffering => "Playing",
        PlaybackStatus::Paused => "Paused",
        PlaybackStatus::Stopped | PlaybackStatus::Error => "Stopped",
    }
    .to_string();

    let (title, artist, album, art_url, track_id, track_dur) = match &snap.current_track {
        Some(t) => (
            t.title.clone(),
            t.artists
                .iter()
                .map(|a| a.name.as_str())
                .collect::<Vec<_>>()
                .join(", "),
            t.album.clone().unwrap_or_default(),
            t.artwork_url.clone().unwrap_or_default(),
            format!("{}_{}", t.provider.0, t.provider_track_id.0),
            t.duration_ms,
        ),
        None => (
            String::new(),
            String::new(),
            String::new(),
            String::new(),
            String::new(),
            None,
        ),
    };

    let length_micros = snap
        .duration_ms
        .or(track_dur)
        .unwrap_or(0)
        .saturating_mul(1000) as i64;
    let position_micros = snap.position_ms.saturating_mul(1000) as i64;

    sfy_plat_linux::MprisState {
        playback_status,
        title,
        artist,
        album,
        art_url,
        track_id,
        length_micros,
        position_micros,
    }
}

#[cfg(target_os = "linux")]
async fn handle_mpris_command(
    cmd: sfy_plat_linux::MprisCommand,
    app: &Arc<SoftifyApp>,
    app_handle: &AppHandle,
) {
    use sfy_audio::PlaybackStatus;
    use sfy_plat_linux::MprisCommand;

    match cmd {
        MprisCommand::Play => app.resume().await,
        MprisCommand::Pause => app.pause().await,
        MprisCommand::PlayPause => {
            let status = app.snapshot().playback_status;
            if matches!(status, PlaybackStatus::Playing | PlaybackStatus::Buffering) {
                app.pause().await;
            } else {
                app.resume().await;
            }
        }
        MprisCommand::Next => {
            let _ = app.next().await;
        }
        MprisCommand::Previous => {
            let _ = app.prev().await;
        }
        MprisCommand::Stop => {
            app.pause().await;
            app.seek(0).await;
        }
        MprisCommand::SeekOffsetMicros(offset_us) => {
            let snap = app.snapshot();
            let cur_ms = snap.position_ms as i64;
            let delta_ms = offset_us / 1000;
            let mut target_ms = (cur_ms + delta_ms).max(0) as u64;
            if let Some(dur) = snap.duration_ms {
                target_ms = target_ms.min(dur);
            }
            app.seek(target_ms).await;
        }
        MprisCommand::SetPositionMicros(pos_us) => {
            let snap = app.snapshot();
            let mut target_ms = (pos_us / 1000).max(0) as u64;
            if let Some(dur) = snap.duration_ms {
                target_ms = target_ms.min(dur);
            }
            app.seek(target_ms).await;
        }
        MprisCommand::Raise => {
            if let Some(win) = app_handle.get_webview_window("main") {
                let _ = win.unminimize();
                let _ = win.show();
                let _ = win.set_focus();
            }
        }
        MprisCommand::Quit => {
            app.persist_playback_snapshot();
            app_handle.exit(0);
        }
    }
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

            #[cfg(target_os = "linux")]
            let mpris_handle: Option<Arc<sfy_plat_linux::MprisHandle>> = {
                let initial = snapshot_to_mpris_state(&core.snapshot());
                let mpris_state = Arc::new(std::sync::Mutex::new(initial.clone()));
                let (mpris_tx, mut mpris_rx) =
                    tokio::sync::mpsc::channel::<sfy_plat_linux::MprisCommand>(32);
                match tauri::async_runtime::block_on(sfy_plat_linux::start_mpris(
                    mpris_state,
                    mpris_tx,
                )) {
                    Ok(mpris) => {
                        let mpris = Arc::new(mpris);
                        let mpris_init = mpris.clone();
                        tauri::async_runtime::spawn(async move {
                            mpris_init.update(initial).await;
                        });

                        let cmd_app = core.clone();
                        let cmd_handle = app.handle().clone();
                        let mpris_keepalive = mpris.clone();
                        tauri::async_runtime::spawn(async move {
                            let _keepalive = mpris_keepalive;
                            while let Some(cmd) = mpris_rx.recv().await {
                                handle_mpris_command(cmd, &cmd_app, &cmd_handle).await;
                            }
                        });
                        Some(mpris)
                    }
                    Err(err) => {
                        tracing::warn!("failed to start MPRIS service: {err}");
                        None
                    }
                }
            };

            let mut rx = core.subscribe();
            let handle = app.handle().clone();
            tauri::async_runtime::spawn(async move {
                loop {
                    match rx.recv().await {
                        Ok(snap) => {
                            let _ = handle.emit("softify://state", &snap);
                            #[cfg(target_os = "linux")]
                            if let Some(ref mpris) = mpris_handle {
                                mpris.update(snapshot_to_mpris_state(&snap)).await;
                            }
                        }
                        Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => continue,
                        Err(tokio::sync::broadcast::error::RecvError::Closed) => break,
                    }
                }
            });

            if let Some(win) = app.get_webview_window("main") {
                let _ = win.show();
                let _ = win.set_focus();
            }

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
            play_tracks_batch,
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
            open_spotify_login,
            close_spotify_login,
            fetch_spotify_web_playlists,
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
