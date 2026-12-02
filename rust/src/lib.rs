pub mod cipher;
pub mod dsp;
pub mod jni_bridge;
pub mod lyrics;
pub mod models;
pub mod playlist;
pub mod recommendations;
pub mod scanner;
pub mod search;

use std::ffi::{CStr, CString};
use std::os::raw::c_char;
use std::slice;

fn cstr_to_str<'a>(ptr: *const c_char) -> Option<&'a str> {
    if ptr.is_null() {
        return None;
    }
    unsafe { CStr::from_ptr(ptr) }.to_str().ok()
}

fn to_raw_cstr(s: String) -> *mut c_char {
    CString::new(s)
        .map(CString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

/// Recursively scans a directory for audio tracks multi-threaded across CPU cores.
/// Returns a JSON string of tracks. Caller must free using `softify_free_string`.
#[no_mangle]
pub extern "C" fn softify_scan_directory(path: *const c_char) -> *mut c_char {
    let Some(path_str) = cstr_to_str(path) else {
        return std::ptr::null_mut();
    };
    let tracks = scanner::scan_local_directory(path_str);
    let Ok(json_str) = serde_json::to_string(&tracks) else {
        return std::ptr::null_mut();
    };
    to_raw_cstr(json_str)
}

/// Decrypts JioSaavn encrypted_media_url to target bitrate stream URL.
#[no_mangle]
pub extern "C" fn softify_decrypt_saavn_media_url(
    encrypted_b64: *const c_char,
    target_bitrate: u32,
) -> *mut c_char {
    let Some(b64_str) = cstr_to_str(encrypted_b64) else {
        return std::ptr::null_mut();
    };
    match cipher::decrypt_saavn_media_url(b64_str, target_bitrate) {
        Ok(url) => to_raw_cstr(url),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Normalizes Unicode text: strips non-breaking spaces, brackets, non-alphanumeric chars.
#[no_mangle]
pub extern "C" fn softify_normalize_text(input: *const c_char) -> *mut c_char {
    let Some(text) = cstr_to_str(input) else {
        return std::ptr::null_mut();
    };
    to_raw_cstr(cipher::normalize_text(text))
}

/// Phonetically simplifies normalized text by collapsing vowel clusters.
#[no_mangle]
pub extern "C" fn softify_phonetic_simplify(input: *const c_char) -> *mut c_char {
    let Some(text) = cstr_to_str(input) else {
        return std::ptr::null_mut();
    };
    to_raw_cstr(cipher::phonetic_simplify(text))
}

/// Computes spectrum magnitudes for visualizer from raw PCM float samples.
///
/// # Safety
/// `samples_ptr` must point to at least `samples_len` initialized `f32` elements,
/// and `output_ptr` must point to writable memory for at least `bin_count` `f32` elements.
#[no_mangle]
pub unsafe extern "C" fn softify_compute_spectrum(
    samples_ptr: *const f32,
    samples_len: usize,
    bin_count: usize,
    output_ptr: *mut f32,
) {
    if samples_ptr.is_null() || output_ptr.is_null() || samples_len == 0 || bin_count == 0 {
        return;
    }
    let samples = slice::from_raw_parts(samples_ptr, samples_len);
    let magnitudes = dsp::compute_spectrum_magnitudes(samples, bin_count);
    let output = slice::from_raw_parts_mut(output_ptr, bin_count);
    output.copy_from_slice(&magnitudes);
}

/// Parses TTML XML lyrics into SyncedLyrics JSON.
#[no_mangle]
pub extern "C" fn softify_parse_ttml_json(
    track_id: *const c_char,
    ttml: *const c_char,
) -> *mut c_char {
    let (Some(tid), Some(xml)) = (cstr_to_str(track_id), cstr_to_str(ttml)) else {
        return std::ptr::null_mut();
    };
    let parsed = lyrics::parse_ttml(xml);
    let synced = lyrics::parsed_to_synced_lyrics(tid, &parsed, "BetterLyrics (TTML)");
    serde_json::to_string(&synced)
        .map(to_raw_cstr)
        .unwrap_or(std::ptr::null_mut())
}

/// Frees a string allocated by the Rust native engine.
///
/// # Safety
/// `ptr` must either be null or have been returned by a `softify_*` function in this crate.
#[no_mangle]
pub unsafe extern "C" fn softify_free_string(ptr: *mut c_char) {
    if !ptr.is_null() {
        let _ = CString::from_raw(ptr);
    }
}
