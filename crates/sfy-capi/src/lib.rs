//! Clean C-ABI FFI bridge for Flutter (`dart:ffi`) exposing:
//! 1. `sfy_audio_*`: lightweight standalone live Rust playback + Mochy-spec DSP engine
//!    (Symphonia + rubato + lock-free rtrb + cpal, zero SQLite/provider overhead).
//! 2. `sfy_core_*`: full `SoftifyApp` C-ABI surface.
//!
//! Every entry point is guarded with `catch_unwind` so Rust panics never unwind across FFI.

use sfy_app::SoftifyApp;
use sfy_audio::source::{FetchError, RangeFetcher, ReqwestRangeFetcher};
use sfy_audio::{EngineCommand, EngineHandle};
use sfy_domain::{BitrateSource, Codec, Container, QualityPreference, StreamCandidate, TrackMeta};
use sfy_ports::MusicProvider;
use sfy_prov_saavn::SaavnProvider;
use sfy_prov_ytmusic::{YtMusicConfig, YtMusicProvider};
use sfy_store::SqliteStore;
use std::ffi::{CStr, CString};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::os::raw::{c_char, c_int};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::PathBuf;
use std::ptr;
use std::slice;
use std::sync::Arc;
use tokio::runtime::Runtime;

mod backend_api;
pub use backend_api::*;

/// RangeFetcher supporting both local files (`file://` or `/abs/path`) and HTTP/HTTPS streams.
struct HybridRangeFetcher {
    http: ReqwestRangeFetcher,
}

impl HybridRangeFetcher {
    fn new() -> Self {
        Self {
            http: ReqwestRangeFetcher::new(),
        }
    }

    fn local_path(url: &str) -> Option<String> {
        if let Some(rest) = url.strip_prefix("file://") {
            Some(rest.replace("%20", " "))
        } else if url.starts_with('/') {
            Some(url.to_owned())
        } else {
            None
        }
    }
}

impl RangeFetcher for HybridRangeFetcher {
    fn content_length(
        &self,
        url: &str,
        headers: &[(String, String)],
    ) -> Result<Option<u64>, FetchError> {
        if let Some(path) = Self::local_path(url) {
            let meta = std::fs::metadata(&path).map_err(|e| FetchError::Fatal(e.to_string()))?;
            return Ok(Some(meta.len()));
        }
        self.http.content_length(url, headers)
    }

    fn fetch_range(
        &self,
        url: &str,
        headers: &[(String, String)],
        start: u64,
        end_inclusive: u64,
    ) -> Result<Vec<u8>, FetchError> {
        if let Some(path) = Self::local_path(url) {
            let mut file = File::open(&path).map_err(|e| FetchError::Fatal(e.to_string()))?;
            file.seek(SeekFrom::Start(start))
                .map_err(|e| FetchError::Fatal(e.to_string()))?;
            let count = end_inclusive.saturating_sub(start).saturating_add(1) as usize;
            let mut buf = vec![0u8; count];
            let mut filled = 0usize;
            while filled < count {
                match file.read(&mut buf[filled..]) {
                    Ok(0) => break,
                    Ok(n) => filled += n,
                    Err(e) => return Err(FetchError::Fatal(e.to_string())),
                }
            }
            buf.truncate(filled);
            return Ok(buf);
        }
        self.http.fetch_range(url, headers, start, end_inclusive)
    }
}

pub struct SfyAudioHandle {
    runtime: Runtime,
    engine: EngineHandle,
}

pub struct SfyCoreHandle {
    pub(crate) runtime: Runtime,
    pub(crate) app: Arc<SoftifyApp>,
}

pub(crate) fn cstr_to_string(ptr: *const c_char) -> Option<String> {
    if ptr.is_null() {
        return None;
    }
    unsafe { CStr::from_ptr(ptr) }
        .to_str()
        .ok()
        .map(|s| s.to_owned())
}

pub(crate) fn string_to_cstr(s: String) -> *mut c_char {
    CString::new(s).map(|c| c.into_raw()).unwrap_or(ptr::null_mut())
}

pub(crate) fn guard_ptr<T, F: FnOnce() -> *mut T>(f: F) -> *mut T {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(ptr::null_mut())
}

fn guard_int<F: FnOnce() -> c_int>(f: F) -> c_int {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(-1)
}

fn parse_headers(headers_json: *const c_char) -> Vec<(String, String)> {
    let Some(raw) = cstr_to_string(headers_json) else {
        return Vec::new();
    };
    if raw.trim().is_empty() {
        return Vec::new();
    }
    let Ok(map) = serde_json::from_str::<std::collections::HashMap<String, String>>(&raw) else {
        return Vec::new();
    };
    map.into_iter().collect()
}

fn parse_codec_container(hint: *const c_char) -> (Codec, Container) {
    let h = cstr_to_string(hint).unwrap_or_default().to_lowercase();
    if h.contains("flac") {
        (Codec::Flac, Container::Flac)
    } else if h.contains("opus") || h.contains("webm") {
        (Codec::Opus, Container::Webm)
    } else if h.contains("ogg") || h.contains("vorbis") {
        (Codec::Vorbis, Container::Ogg)
    } else if h.contains("mp3") {
        (Codec::Mp3, Container::Mp3)
    } else if h.contains("wav") || h.contains("pcm") {
        (Codec::Pcm, Container::Wav)
    } else if h.contains("aac") || h.contains("m4a") || h.contains("mp4") {
        (Codec::Aac, Container::Mp4)
    } else {
        (Codec::Unknown, Container::Unknown)
    }
}

fn build_candidate(
    url: String,
    headers: Vec<(String, String)>,
    codec_hint: *const c_char,
) -> StreamCandidate {
    let (codec, container) = parse_codec_container(codec_hint);
    StreamCandidate {
        url,
        expires_at_unix: None,
        codec,
        container,
        bitrate_kbps: None,
        bitrate_source: BitrateSource::Unknown,
        sample_rate_hz: None,
        bit_depth: None,
        headers,
        needs_refresh: false,
    }
}

#[cfg(target_os = "android")]
#[no_mangle]
pub extern "C" fn Java_com_softify_softify_MainActivity_initRustAudio(
    env: jni::JNIEnv,
    _class: jni::objects::JObject,
    context: jni::objects::JObject,
) {
    use std::sync::Once;
    static INIT: Once = Once::new();
    INIT.call_once(|| {
        if let (Ok(vm), Ok(ctx_ref)) = (env.get_java_vm(), env.new_global_ref(context)) {
            let ctx_ptr = ctx_ref.as_obj().as_raw() as *mut std::ffi::c_void;
            // Leak global ref intentionally: ndk_context holds it for process lifetime.
            std::mem::forget(ctx_ref);
            unsafe {
                ndk_context::initialize_android_context(
                    vm.get_java_vm_pointer() as *mut std::ffi::c_void,
                    ctx_ptr,
                );
            }
        }
    });
}

// ============================================================================
// Standalone Lightweight Audio Engine C-ABI (`sfy_audio_*`)
// ============================================================================

#[no_mangle]
pub extern "C" fn sfy_audio_init() -> *mut SfyAudioHandle {
    guard_ptr(|| {
        let Ok(runtime) = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("sfy-audio")
            .enable_all()
            .build()
        else {
            return ptr::null_mut();
        };

        let engine = runtime.block_on(async {
            let fetcher: Arc<dyn RangeFetcher> = Arc::new(HybridRangeFetcher::new());
            let sink_factory: sfy_audio::SinkFactory = Arc::new(|| {
                #[cfg(feature = "cpal-out")]
                {
                    Ok(Box::new(sfy_audio::CpalSink::try_default()?))
                }
                #[cfg(not(feature = "cpal-out"))]
                {
                    Ok(Box::new(sfy_audio::FakeSink::new(48_000, 2)))
                }
            });
            EngineHandle::spawn(fetcher, sink_factory)
        });

        Box::into_raw(Box::new(SfyAudioHandle { runtime, engine }))
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_free(handle: *mut SfyAudioHandle) {
    if handle.is_null() {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| unsafe {
        let h = Box::from_raw(handle);
        h.runtime.block_on(h.engine.send(EngineCommand::Shutdown));
        drop(h);
    }));
}

#[no_mangle]
pub extern "C" fn sfy_deepmix_calibrate_beat(logit: f32) -> f32 {
    catch_unwind(AssertUnwindSafe(|| sfy_dsp::calibrate_beat_logit(logit))).unwrap_or(0.0)
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "C" fn sfy_match_track_score(
    target_title: *const c_char,
    target_artist: *const c_char,
    target_dur_ms: u64,
    target_album: *const c_char,
    target_isrc: *const c_char,
    cand_title: *const c_char,
    cand_artist: *const c_char,
    cand_dur_ms: u64,
    cand_album: *const c_char,
    cand_isrc: *const c_char,
) -> f32 {
    catch_unwind(AssertUnwindSafe(|| {
        sfy_domain::matcher::score_track_match(
            &cstr_to_string(target_title).unwrap_or_default(),
            &cstr_to_string(target_artist).unwrap_or_default(),
            target_dur_ms,
            &cstr_to_string(target_album).unwrap_or_default(),
            &cstr_to_string(target_isrc).unwrap_or_default(),
            &cstr_to_string(cand_title).unwrap_or_default(),
            &cstr_to_string(cand_artist).unwrap_or_default(),
            cand_dur_ms,
            &cstr_to_string(cand_album).unwrap_or_default(),
            &cstr_to_string(cand_isrc).unwrap_or_default(),
        )
    }))
    .unwrap_or(0.0)
}

static CLIENT_HEALTH: std::sync::OnceLock<sfy_domain::client_health::AdaptiveClientHealth> =
    std::sync::OnceLock::new();

fn client_health() -> &'static sfy_domain::client_health::AdaptiveClientHealth {
    CLIENT_HEALTH.get_or_init(sfy_domain::client_health::AdaptiveClientHealth::new)
}

#[no_mangle]
pub extern "C" fn sfy_client_health_order_json(clients_json: *const c_char) -> *mut c_char {
    guard_ptr(|| {
        let Some(raw) = cstr_to_string(clients_json) else {
            return ptr::null_mut();
        };
        let Ok(clients) = serde_json::from_str::<Vec<String>>(&raw) else {
            return ptr::null_mut();
        };
        let ordered = client_health().order_clients(&clients);
        match serde_json::to_string(&ordered) {
            Ok(json) => string_to_cstr(json),
            Err(_) => ptr::null_mut(),
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_client_health_record(
    client: *const c_char,
    success: bool,
    latency_ms: u64,
    login_required: bool,
) -> c_int {
    guard_int(|| {
        let Some(c) = cstr_to_string(client) else {
            return -1;
        };
        if success {
            client_health().record_success(&c, latency_ms);
        } else {
            client_health().record_failure(&c, login_required);
        }
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_free_string(s: *mut c_char) {
    if s.is_null() {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| unsafe {
        drop(CString::from_raw(s));
    }));
}

#[no_mangle]
pub extern "C" fn sfy_audio_load_url(
    handle: *const SfyAudioHandle,
    url: *const c_char,
    headers_json: *const c_char,
    codec_hint: *const c_char,
    duration_ms: u64,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let Some(url_str) = cstr_to_string(url) else {
            return -2;
        };
        let headers = parse_headers(headers_json);
        let candidate = build_candidate(url_str, headers, codec_hint);
        let dur = if duration_ms > 0 {
            Some(duration_ms)
        } else {
            None
        };
        let h = unsafe { &*handle };
        h.runtime.block_on(h.engine.send(EngineCommand::LoadAndPlay {
            candidate,
            duration_ms: dur,
            refresher: None,
        }));
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_queue_next_url(
    handle: *const SfyAudioHandle,
    url: *const c_char,
    headers_json: *const c_char,
    codec_hint: *const c_char,
    duration_ms: u64,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let Some(url_str) = cstr_to_string(url) else {
            return -2;
        };
        let headers = parse_headers(headers_json);
        let candidate = build_candidate(url_str, headers, codec_hint);
        let dur = if duration_ms > 0 {
            Some(duration_ms)
        } else {
            None
        };
        let h = unsafe { &*handle };
        h.runtime.block_on(h.engine.send(EngineCommand::QueueNext {
            candidate,
            duration_ms: dur,
            refresher: None,
        }));
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_clear_next(handle: *const SfyAudioHandle) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.runtime.block_on(h.engine.send(EngineCommand::ClearNext));
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_pause(handle: *const SfyAudioHandle) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.runtime.block_on(h.engine.send(EngineCommand::Pause));
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_resume(handle: *const SfyAudioHandle) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.runtime.block_on(h.engine.send(EngineCommand::Resume));
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_stop(handle: *const SfyAudioHandle) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.runtime.block_on(h.engine.send(EngineCommand::Stop));
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_seek(handle: *const SfyAudioHandle, position_ms: u64) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.runtime
            .block_on(h.engine.send(EngineCommand::Seek(position_ms)));
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_set_volume(handle: *const SfyAudioHandle, volume: f32) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.engine.set_volume(volume);
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_get_snapshot_json(handle: *const SfyAudioHandle) -> *mut c_char {
    guard_ptr(|| {
        if handle.is_null() {
            return ptr::null_mut();
        }
        let h = unsafe { &*handle };
        let snap = h.engine.snapshots.borrow().clone();
        match serde_json::to_string(&snap) {
            Ok(json) => string_to_cstr(json),
            Err(_) => ptr::null_mut(),
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_set_eq_enabled(handle: *const SfyAudioHandle, enabled: bool) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.engine.set_eq_enabled(enabled);
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_set_eq_bands(
    handle: *const SfyAudioHandle,
    gains_ptr: *const f32,
    len: usize,
    preamp_db: f32,
) -> c_int {
    guard_int(|| {
        if handle.is_null() || (len > 0 && gains_ptr.is_null()) {
            return -1;
        }
        let gains = if len == 0 {
            Vec::new()
        } else {
            unsafe { slice::from_raw_parts(gains_ptr, len) }.to_vec()
        };
        let h = unsafe { &*handle };
        h.engine.set_eq_bands(&gains, preamp_db);
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_set_lab_config(
    handle: *const SfyAudioHandle,
    bit_perfect: bool,
    preamp_db: f32,
    loudness_contour: bool,
    loudness_norm: bool,
    crossfeed_enabled: bool,
    crossfeed_pct: u32,
    pitch_semitones: f32,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.engine.set_lab_config(
            bit_perfect,
            preamp_db,
            loudness_contour,
            loudness_norm,
            crossfeed_enabled,
            crossfeed_pct,
            pitch_semitones,
        );
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_get_telemetry_json(handle: *const SfyAudioHandle) -> *mut c_char {
    guard_ptr(|| {
        if handle.is_null() {
            return ptr::null_mut();
        }
        let h = unsafe { &*handle };
        let (bpm, vocal, beat, bit_perfect) = h.engine.lab_telemetry();
        let json = serde_json::json!({
            "bpm": bpm,
            "vocal": vocal,
            "beat": beat,
            "bit_perfect": bit_perfect,
        })
        .to_string();
        string_to_cstr(json)
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_set_spatial_config(
    handle: *const SfyAudioHandle,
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
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.engine.set_spatial_config(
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
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_set_vocal_separator(
    handle: *const SfyAudioHandle,
    mode: u32,
    vocal_level_pct: u32,
    instrumental_level_pct: u32,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.engine
            .set_vocal_separator(mode, vocal_level_pct, instrumental_level_pct);
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_audio_set_mix_config(
    handle: *const SfyAudioHandle,
    gapless: bool,
    crossfade_ms: u32,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.engine.set_mix_config(gapless, crossfade_ms);
        0
    })
}

// ============================================================================
// Full SoftifyApp C-ABI (`sfy_core_*`)
// ============================================================================

#[no_mangle]
pub extern "C" fn sfy_core_init(data_dir: *const c_char) -> *mut SfyCoreHandle {
    guard_ptr(|| {
        let Some(dir_str) = cstr_to_string(data_dir) else {
            return ptr::null_mut();
        };
        let Ok(runtime) = Runtime::new() else {
            return ptr::null_mut();
        };
        let data_path = PathBuf::from(&dir_str);
        let db_path = data_path.join("softify_user.sqlite");
        let backup_dir = data_path.join("backups");
        let Ok(store) = SqliteStore::open(&db_path, &backup_dir) else {
            return ptr::null_mut();
        };
        let restored = store.restored_from_backup;
        let store_arc = Arc::new(store);

        let providers: Vec<Arc<dyn MusicProvider>> = vec![
            Arc::new(SaavnProvider::new()),
            Arc::new(YtMusicProvider::new(YtMusicConfig {
                cookie: None,
                piped_instances: Vec::new(),
            })),
        ];
        let priority = vec!["jiosaavn".into(), "ytmusic".into()];
        let app = runtime.block_on(async {
            let engine = EngineHandle::spawn_default();
            SoftifyApp::new(providers, priority, engine, store_arc, restored)
        });

        Box::into_raw(Box::new(SfyCoreHandle { runtime, app }))
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_free(handle: *mut SfyCoreHandle) {
    if handle.is_null() {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| unsafe {
        drop(Box::from_raw(handle));
    }));
}

#[no_mangle]
pub extern "C" fn sfy_core_free_string(s: *mut c_char) {
    sfy_audio_free_string(s);
}

#[no_mangle]
pub extern "C" fn sfy_core_get_state_json(handle: *const SfyCoreHandle) -> *mut c_char {
    guard_ptr(|| {
        if handle.is_null() {
            return ptr::null_mut();
        }
        let h = unsafe { &*handle };
        let snap = h.app.snapshot();
        match serde_json::to_string(&snap) {
            Ok(json) => string_to_cstr(json),
            Err(_) => ptr::null_mut(),
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_search_json(
    handle: *const SfyCoreHandle,
    query: *const c_char,
    limit: u32,
) -> *mut c_char {
    guard_ptr(|| {
        if handle.is_null() {
            return ptr::null_mut();
        }
        let Some(q) = cstr_to_string(query) else {
            return ptr::null_mut();
        };
        let h = unsafe { &*handle };
        let items = h.runtime.block_on(h.app.search(&q, limit));
        match serde_json::to_string(&items) {
            Ok(json) => string_to_cstr(json),
            Err(_) => ptr::null_mut(),
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_play_track_json(
    handle: *const SfyCoreHandle,
    track_json: *const c_char,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let Some(raw) = cstr_to_string(track_json) else {
            return -2;
        };
        let Ok(track) = serde_json::from_str::<TrackMeta>(&raw) else {
            return -3;
        };
        let h = unsafe { &*handle };
        match h.runtime.block_on(h.app.play_track(track)) {
            Ok(()) => 0,
            Err(_) => -4,
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_pause(handle: *const SfyCoreHandle) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.runtime.block_on(h.app.pause());
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_resume(handle: *const SfyCoreHandle) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.runtime.block_on(h.app.resume());
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_seek(handle: *const SfyCoreHandle, position_ms: u64) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.runtime.block_on(h.app.seek(position_ms));
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_next(handle: *const SfyCoreHandle) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        match h.runtime.block_on(h.app.next()) {
            Ok(()) => 0,
            Err(_) => -2,
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_prev(handle: *const SfyCoreHandle) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        match h.runtime.block_on(h.app.prev()) {
            Ok(()) => 0,
            Err(_) => -2,
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_set_eq_enabled(handle: *const SfyCoreHandle, enabled: bool) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.app.set_eq_enabled(enabled);
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_set_eq_bands(
    handle: *const SfyCoreHandle,
    gains_ptr: *const f32,
    len: usize,
    preamp_db: f32,
) -> c_int {
    guard_int(|| {
        if handle.is_null() || (len > 0 && gains_ptr.is_null()) {
            return -1;
        }
        let gains = if len == 0 {
            Vec::new()
        } else {
            unsafe { slice::from_raw_parts(gains_ptr, len) }.to_vec()
        };
        let h = unsafe { &*handle };
        h.app.set_eq_bands(gains, preamp_db);
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_set_spatial_config(
    handle: *const SfyCoreHandle,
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
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.app.set_spatial_config(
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
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_set_vocal_separator(
    handle: *const SfyCoreHandle,
    mode: u32,
    vocal_level_pct: u32,
    instrumental_level_pct: u32,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.app
            .set_vocal_separator(mode, vocal_level_pct, instrumental_level_pct);
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_set_mix_config(
    handle: *const SfyCoreHandle,
    gapless: bool,
    crossfade_ms: u32,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let h = unsafe { &*handle };
        h.app.set_mix_config(gapless, crossfade_ms);
        0
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_set_quality_mode(
    handle: *const SfyCoreHandle,
    mode: *const c_char,
) -> c_int {
    guard_int(|| {
        if handle.is_null() {
            return -1;
        }
        let mode_str = cstr_to_string(mode).unwrap_or_default();
        let pref = match mode_str.as_str() {
            "max" => QualityPreference::MaxQuality,
            "saver" => QualityPreference::DataSaver,
            _ => QualityPreference::Prefer320,
        };
        let h = unsafe { &*handle };
        h.app.set_quality_preference(pref);
        0
    })
}
