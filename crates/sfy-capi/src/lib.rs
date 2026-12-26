//! Clean C-ABI FFI bridge for Flutter (`dart:ffi`) exposing the entire Softify Rust core.
//! Every entry point is guarded with `catch_unwind` so Rust panics never unwind across FFI.

use sfy_app::SoftifyApp;
use sfy_audio::EngineHandle;
use sfy_domain::{QualityPreference, TrackMeta};
use sfy_ports::MusicProvider;
use sfy_prov_saavn::SaavnProvider;
use sfy_prov_ytmusic::{YtMusicConfig, YtMusicProvider};
use sfy_store::SqliteStore;
use std::ffi::{CStr, CString};
use std::os::raw::{c_char, c_int};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::PathBuf;
use std::ptr;
use std::slice;
use std::sync::Arc;
use tokio::runtime::Runtime;

pub struct SfyCoreHandle {
    runtime: Runtime,
    app: Arc<SoftifyApp>,
}

fn cstr_to_string(ptr: *const c_char) -> Option<String> {
    if ptr.is_null() {
        return None;
    }
    unsafe { CStr::from_ptr(ptr) }.to_str().ok().map(|s| s.to_owned())
}

fn string_to_cstr(s: String) -> *mut c_char {
    CString::new(s).map(|c| c.into_raw()).unwrap_or(ptr::null_mut())
}

fn guard_ptr<T, F: FnOnce() -> *mut T>(f: F) -> *mut T {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(ptr::null_mut())
}

fn guard_int<F: FnOnce() -> c_int>(f: F) -> c_int {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(-1)
}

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
    if s.is_null() {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| unsafe {
        drop(CString::from_raw(s));
    }));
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
