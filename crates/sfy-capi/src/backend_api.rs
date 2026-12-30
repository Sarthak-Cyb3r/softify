//! Separate C-ABI bridge exposing Rust-owned backend engines:
//! - Autoplay / recommendations (`sfy_core_recommend_json`)
//! - Multi-source lyrics engine (`sfy_core_lyrics_json`)
//! - Multi-provider stream resolution (`sfy_core_resolve_stream_json`)
//!
//! Kept in its own file so playback/DSP FFI stays isolated and clean.

use crate::{cstr_to_string, guard_ptr, string_to_cstr, SfyCoreHandle};
use sfy_domain::TrackMeta;
use std::os::raw::c_char;
use std::ptr;

#[no_mangle]
pub extern "C" fn sfy_core_recommend_json(
    handle: *const SfyCoreHandle,
    seed_track_json: *const c_char,
    existing_queue_json: *const c_char,
    limit: u32,
) -> *mut c_char {
    guard_ptr(|| {
        if handle.is_null() {
            return ptr::null_mut();
        }
        let Some(seed_raw) = cstr_to_string(seed_track_json) else {
            return ptr::null_mut();
        };
        let Ok(seed) = serde_json::from_str::<TrackMeta>(&seed_raw) else {
            return ptr::null_mut();
        };
        let existing: Vec<TrackMeta> = cstr_to_string(existing_queue_json)
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();
        let h = unsafe { &*handle };
        let recs = h
            .runtime
            .block_on(h.app.recommend_tracks(&seed, &existing, limit as usize));
        match serde_json::to_string(&recs) {
            Ok(json) => string_to_cstr(json),
            Err(_) => ptr::null_mut(),
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_lyrics_json(
    handle: *const SfyCoreHandle,
    track_json: *const c_char,
) -> *mut c_char {
    guard_ptr(|| {
        if handle.is_null() {
            return ptr::null_mut();
        }
        let Some(raw) = cstr_to_string(track_json) else {
            return ptr::null_mut();
        };
        let Ok(track) = serde_json::from_str::<TrackMeta>(&raw) else {
            return ptr::null_mut();
        };
        let h = unsafe { &*handle };
        let doc = h.runtime.block_on(h.app.fetch_lyrics_for_track(&track));
        match doc {
            Some(d) => match serde_json::to_string(&d) {
                Ok(json) => string_to_cstr(json),
                Err(_) => ptr::null_mut(),
            },
            None => ptr::null_mut(),
        }
    })
}

#[no_mangle]
pub extern "C" fn sfy_core_resolve_stream_json(
    handle: *const SfyCoreHandle,
    track_json: *const c_char,
) -> *mut c_char {
    guard_ptr(|| {
        if handle.is_null() {
            return ptr::null_mut();
        }
        let Some(raw) = cstr_to_string(track_json) else {
            return ptr::null_mut();
        };
        let Ok(track) = serde_json::from_str::<TrackMeta>(&raw) else {
            return ptr::null_mut();
        };
        let h = unsafe { &*handle };
        match h.runtime.block_on(h.app.resolve_stream_for_track(&track)) {
            Ok(res) => {
                let headers: std::collections::HashMap<String, String> =
                    res.selected.headers.into_iter().collect();
                let payload = serde_json::json!({
                    "provider_id": res.provider_id,
                    "url": res.selected.url,
                    "codec": format!("{:?}", res.selected.codec).to_lowercase(),
                    "container": format!("{:?}", res.selected.container).to_lowercase(),
                    "bitrate_kbps": res.selected.bitrate_kbps,
                    "headers": headers,
                    "duration_ms": res.track.duration_ms,
                });
                match serde_json::to_string(&payload) {
                    Ok(json) => string_to_cstr(json),
                    Err(_) => ptr::null_mut(),
                }
            }
            Err(_) => ptr::null_mut(),
        }
    })
}
