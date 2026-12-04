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

pub(crate) fn build_spatial_state(
    enabled: bool,
    room_size: f32,
    walls: i32,
    nodes_flat: &[f32],
) -> dsp::SpatialStageState {
    let mut state = dsp::SpatialStageState::studio_preset();
    state.enabled = enabled;
    state.room_size = room_size.clamp(0.0, 1.0);
    state.walls = match walls {
        0 => dsp::StageWalls::Soft,
        2 => dsp::StageWalls::Concrete,
        _ => dsp::StageWalls::Wood,
    };
    for (i, node) in state.nodes.iter_mut().enumerate() {
        let base = i * 6;
        if nodes_flat.len() >= base + 6 {
            node.x = nodes_flat[base].clamp(-1.0, 1.0);
            node.y = nodes_flat[base + 1].clamp(0.0, 1.0);
            node.z = nodes_flat[base + 2].clamp(-1.0, 1.0);
            node.gain = nodes_flat[base + 3].max(0.0);
            node.mute = nodes_flat[base + 4] >= 0.5;
            node.solo = nodes_flat[base + 5] >= 0.5;
        }
    }
    state
}

// ---------------------------------------------------------------------------
// C FFI: 10-band Parametric EQ + Frequency Response Curve
// ---------------------------------------------------------------------------

#[no_mangle]
pub extern "C" fn softify_eq_create(
    sample_rate: f64,
    channels: usize,
) -> *mut dsp::ParametricEqProcessor {
    let eq = dsp::ParametricEq::default();
    Box::into_raw(Box::new(dsp::ParametricEqProcessor::new(
        &eq,
        sample_rate,
        channels,
    )))
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_eq_create` and `gains_ptr` must point to `gains_len` `f64`s.
#[no_mangle]
pub unsafe extern "C" fn softify_eq_set_10_band(
    ptr: *mut dsp::ParametricEqProcessor,
    gains_ptr: *const f64,
    gains_len: usize,
    preamp_db: f64,
) {
    let Some(proc) = ptr.as_mut() else { return };
    let gains = if gains_ptr.is_null() || gains_len == 0 {
        &[][..]
    } else {
        slice::from_raw_parts(gains_ptr, gains_len)
    };
    let eq = dsp::ParametricEq::from_10_band_gains(gains, preamp_db);
    proc.apply_profile(&eq);
}

/// # Safety
/// `ptr` must be valid and `buffer_ptr` must point to `len` writable `f32` samples.
#[no_mangle]
pub unsafe extern "C" fn softify_eq_process_interleaved(
    ptr: *mut dsp::ParametricEqProcessor,
    buffer_ptr: *mut f32,
    len: usize,
) {
    let Some(proc) = ptr.as_mut() else { return };
    if buffer_ptr.is_null() || len == 0 {
        return;
    }
    proc.process_interleaved(slice::from_raw_parts_mut(buffer_ptr, len));
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_eq_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_eq_reset(ptr: *mut dsp::ParametricEqProcessor) {
    if let Some(proc) = ptr.as_mut() {
        proc.reset();
    }
}

/// # Safety
/// `ptr` must be null or a valid pointer from `softify_eq_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_eq_destroy(ptr: *mut dsp::ParametricEqProcessor) {
    if !ptr.is_null() {
        drop(Box::from_raw(ptr));
    }
}

/// Computes log-spaced (20..20000 Hz) frequency response curve in dB for a 10-band EQ.
///
/// # Safety
/// `gains_ptr` (if non-null) must point to `gains_len` `f64`s; `out_freqs_ptr` (if non-null)
/// and `out_db_ptr` must each point to `freq_count` writable `f64`s.
#[no_mangle]
pub unsafe extern "C" fn softify_eq_response_curve(
    gains_ptr: *const f64,
    gains_len: usize,
    preamp_db: f64,
    sample_rate: f64,
    freq_count: usize,
    out_freqs_ptr: *mut f64,
    out_db_ptr: *mut f64,
) {
    if out_db_ptr.is_null() || freq_count == 0 {
        return;
    }
    let gains = if gains_ptr.is_null() || gains_len == 0 {
        &[][..]
    } else {
        slice::from_raw_parts(gains_ptr, gains_len)
    };
    let eq = dsp::ParametricEq::from_10_band_gains(gains, preamp_db);
    let freqs = dsp::ResponseCurve::log_spaced(freq_count, 20.0, 20_000.0);
    let curve = dsp::ResponseCurve::new(freqs.clone(), sample_rate);
    let db = curve.response(&eq.bands);
    if !out_freqs_ptr.is_null() {
        slice::from_raw_parts_mut(out_freqs_ptr, freq_count).copy_from_slice(&freqs);
    }
    let out_db = slice::from_raw_parts_mut(out_db_ptr, freq_count);
    for (dst, val) in out_db.iter_mut().zip(db.iter()) {
        *dst = *val + preamp_db;
    }
}

// ---------------------------------------------------------------------------
// C FFI: PeakLimiter
// ---------------------------------------------------------------------------

#[no_mangle]
pub extern "C" fn softify_limiter_create(
    sample_rate: f64,
    channels: usize,
) -> *mut dsp::PeakLimiter {
    Box::into_raw(Box::new(dsp::PeakLimiter::new(sample_rate, channels)))
}

/// # Safety
/// `ptr` must be valid and `buffer_ptr` must point to `len` writable `f32` samples.
#[no_mangle]
pub unsafe extern "C" fn softify_limiter_process_interleaved(
    ptr: *mut dsp::PeakLimiter,
    buffer_ptr: *mut f32,
    len: usize,
) {
    let Some(limiter) = ptr.as_mut() else { return };
    if buffer_ptr.is_null() || len == 0 {
        return;
    }
    limiter.process_interleaved(slice::from_raw_parts_mut(buffer_ptr, len));
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_limiter_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_limiter_reset(ptr: *mut dsp::PeakLimiter) {
    if let Some(limiter) = ptr.as_mut() {
        limiter.reset();
    }
}

/// # Safety
/// `ptr` must be null or a valid pointer from `softify_limiter_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_limiter_destroy(ptr: *mut dsp::PeakLimiter) {
    if !ptr.is_null() {
        drop(Box::from_raw(ptr));
    }
}

// ---------------------------------------------------------------------------
// C FFI: SpaceReverb
// ---------------------------------------------------------------------------

#[no_mangle]
pub extern "C" fn softify_reverb_create(
    sample_rate: f32,
    channels: usize,
) -> *mut dsp::SpaceReverb {
    Box::into_raw(Box::new(dsp::SpaceReverb::new(
        sample_rate,
        channels,
        dsp::ReverbParams::default(),
    )))
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_reverb_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_reverb_set_params(
    ptr: *mut dsp::SpaceReverb,
    enabled: bool,
    mix: f32,
    room_size: f32,
    damping: f32,
    wet: f32,
    dry: f32,
    width: f32,
    pre_delay_ms: f32,
) {
    let Some(rev) = ptr.as_mut() else { return };
    rev.params.enabled = enabled;
    rev.params.mix = mix;
    rev.params.room_size = room_size;
    rev.params.damping = damping;
    rev.params.wet = wet;
    rev.params.dry = dry;
    rev.params.width = width;
    rev.params.pre_delay_ms = pre_delay_ms;
    rev.snap_gains();
}

/// # Safety
/// `ptr` must be valid and `buffer_ptr` must point to `len` writable `f32` samples.
#[no_mangle]
pub unsafe extern "C" fn softify_reverb_process_interleaved(
    ptr: *mut dsp::SpaceReverb,
    buffer_ptr: *mut f32,
    len: usize,
) {
    let Some(rev) = ptr.as_mut() else { return };
    if buffer_ptr.is_null() || len == 0 {
        return;
    }
    rev.process_interleaved(slice::from_raw_parts_mut(buffer_ptr, len));
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_reverb_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_reverb_clear(ptr: *mut dsp::SpaceReverb) {
    if let Some(rev) = ptr.as_mut() {
        rev.clear();
    }
}

/// # Safety
/// `ptr` must be null or a valid pointer from `softify_reverb_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_reverb_destroy(ptr: *mut dsp::SpaceReverb) {
    if !ptr.is_null() {
        drop(Box::from_raw(ptr));
    }
}

// ---------------------------------------------------------------------------
// C FFI: SpatialStage 3D Sims
// ---------------------------------------------------------------------------

#[no_mangle]
pub extern "C" fn softify_spatial_create(sample_rate: f32) -> *mut dsp::SpatialStageProcessor {
    Box::into_raw(Box::new(dsp::SpatialStageProcessor::new(
        sample_rate,
        dsp::SpatialStageState::studio_preset(),
    )))
}

/// # Safety
/// `ptr` must be valid from `softify_spatial_create`; `nodes_ptr` (if non-null) must point to `node_count * 6` `f32`s.
#[no_mangle]
pub unsafe extern "C" fn softify_spatial_set_params(
    ptr: *mut dsp::SpatialStageProcessor,
    enabled: bool,
    room_size: f32,
    walls: i32,
    nodes_ptr: *const f32,
    node_count: usize,
) {
    let Some(proc) = ptr.as_mut() else { return };
    let flat = if nodes_ptr.is_null() || node_count == 0 {
        &[][..]
    } else {
        slice::from_raw_parts(nodes_ptr, node_count.saturating_mul(6))
    };
    proc.set_state(build_spatial_state(enabled, room_size, walls, flat));
}

/// # Safety
/// `ptr` must be valid and `buffer_ptr` must point to `len` writable `f32` stereo interleaved samples.
#[no_mangle]
pub unsafe extern "C" fn softify_spatial_process_interleaved(
    ptr: *mut dsp::SpatialStageProcessor,
    buffer_ptr: *mut f32,
    len: usize,
) {
    let Some(proc) = ptr.as_mut() else { return };
    if buffer_ptr.is_null() || len == 0 {
        return;
    }
    proc.process_interleaved_stereo(slice::from_raw_parts_mut(buffer_ptr, len));
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_spatial_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_spatial_clear(ptr: *mut dsp::SpatialStageProcessor) {
    if let Some(proc) = ptr.as_mut() {
        proc.clear();
    }
}

/// # Safety
/// `ptr` must be null or a valid pointer from `softify_spatial_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_spatial_destroy(ptr: *mut dsp::SpatialStageProcessor) {
    if !ptr.is_null() {
        drop(Box::from_raw(ptr));
    }
}

// ---------------------------------------------------------------------------
// C FFI: 8D Audio, Mono Downmix, Dolby Atmos Virtualizer & Pipeline Modes
// ---------------------------------------------------------------------------

#[no_mangle]
pub extern "C" fn softify_eight_d_create(sample_rate: f32) -> *mut dsp::EightDProcessor {
    Box::into_raw(Box::new(dsp::EightDProcessor::new(sample_rate)))
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_eight_d_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_eight_d_set_params(
    ptr: *mut dsp::EightDProcessor,
    enabled: bool,
    rate_hz: f32,
    depth: f32,
) {
    if let Some(proc) = ptr.as_mut() {
        proc.set_params(enabled, rate_hz, depth);
    }
}

/// # Safety
/// `ptr` must be valid and `buffer_ptr` must point to `len` writable `f32` stereo interleaved samples.
#[no_mangle]
pub unsafe extern "C" fn softify_eight_d_process_interleaved(
    ptr: *mut dsp::EightDProcessor,
    buffer_ptr: *mut f32,
    len: usize,
) {
    let Some(proc) = ptr.as_mut() else { return };
    if buffer_ptr.is_null() || len == 0 {
        return;
    }
    proc.process_interleaved_stereo(slice::from_raw_parts_mut(buffer_ptr, len));
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_eight_d_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_eight_d_reset(ptr: *mut dsp::EightDProcessor) {
    if let Some(proc) = ptr.as_mut() {
        proc.reset();
    }
}

/// # Safety
/// `ptr` must be null or a valid pointer from `softify_eight_d_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_eight_d_destroy(ptr: *mut dsp::EightDProcessor) {
    if !ptr.is_null() {
        drop(Box::from_raw(ptr));
    }
}

/// # Safety
/// `buffer_ptr` must point to `len` writable `f32` stereo interleaved samples.
#[no_mangle]
pub unsafe extern "C" fn softify_mono_downmix_interleaved(buffer_ptr: *mut f32, len: usize) {
    if buffer_ptr.is_null() || len == 0 {
        return;
    }
    dsp::mono_downmix_interleaved_stereo(slice::from_raw_parts_mut(buffer_ptr, len));
}

#[no_mangle]
pub extern "C" fn softify_atmos_create(sample_rate: f32) -> *mut dsp::DolbyAtmosProcessor {
    Box::into_raw(Box::new(dsp::DolbyAtmosProcessor::new(sample_rate)))
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_atmos_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_atmos_set_enabled(
    ptr: *mut dsp::DolbyAtmosProcessor,
    enabled: bool,
) {
    if let Some(proc) = ptr.as_mut() {
        proc.set_enabled(enabled);
    }
}

/// # Safety
/// `ptr` must be valid and `buffer_ptr` must point to `len` writable `f32` stereo interleaved samples.
#[no_mangle]
pub unsafe extern "C" fn softify_atmos_process_interleaved(
    ptr: *mut dsp::DolbyAtmosProcessor,
    buffer_ptr: *mut f32,
    len: usize,
) {
    let Some(proc) = ptr.as_mut() else { return };
    if buffer_ptr.is_null() || len == 0 {
        return;
    }
    proc.process_interleaved_stereo(slice::from_raw_parts_mut(buffer_ptr, len));
}

/// # Safety
/// `ptr` must be a valid pointer from `softify_atmos_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_atmos_reset(ptr: *mut dsp::DolbyAtmosProcessor) {
    if let Some(proc) = ptr.as_mut() {
        proc.reset();
    }
}

/// # Safety
/// `ptr` must be null or a valid pointer from `softify_atmos_create`.
#[no_mangle]
pub unsafe extern "C" fn softify_atmos_destroy(ptr: *mut dsp::DolbyAtmosProcessor) {
    if !ptr.is_null() {
        drop(Box::from_raw(ptr));
    }
}

/// # Safety
/// `handle` must be 0 or a valid `DspPipeline` pointer returned by `dspCreate`.
#[no_mangle]
pub unsafe extern "C" fn softify_dsp_set_audio_modes(
    handle: i64,
    eight_d_enabled: bool,
    eight_d_rate_hz: f32,
    mono_enabled: bool,
    atmos_enabled: bool,
) {
    if handle == 0 {
        return;
    }
    let pipeline = &mut *(handle as *mut jni_bridge::DspPipeline);
    pipeline.set_audio_modes(
        eight_d_enabled,
        eight_d_rate_hz,
        mono_enabled,
        atmos_enabled,
    );
}

// ---------------------------------------------------------------------------
// C FFI: Recommendation SGD Training Step
// ---------------------------------------------------------------------------

#[no_mangle]
pub extern "C" fn softify_train_sgd_step(
    weights_json: *const c_char,
    features_json: *const c_char,
    positive_label: bool,
    learning_rate: f64,
) -> *mut c_char {
    let w_str = cstr_to_str(weights_json).unwrap_or("{}");
    let f_str = cstr_to_str(features_json).unwrap_or("{}");
    let mut weights: std::collections::HashMap<String, f64> =
        serde_json::from_str(w_str).unwrap_or_default();
    if weights.is_empty() {
        weights = recommendations::default_ranker_weights();
    }
    let features: std::collections::HashMap<String, f64> =
        serde_json::from_str(f_str).unwrap_or_default();
    recommendations::train_sgd_step(&mut weights, &features, positive_label, learning_rate);
    serde_json::to_string(&weights)
        .map(to_raw_cstr)
        .unwrap_or(std::ptr::null_mut())
}
