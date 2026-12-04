use jni::objects::{JClass, JDoubleArray, JFloatArray, JString};
use jni::sys::{jboolean, jdouble, jdoubleArray, jfloat, jfloatArray, jint, jlong, jstring};
use jni::JNIEnv;

use crate::build_spatial_state;
use crate::cipher::{decrypt_saavn_media_url, normalize_text, phonetic_simplify};
use crate::dsp::{
    compute_loudness_gain, compute_spectrum_magnitudes, default_eq_presets,
    mono_downmix_interleaved_stereo, DolbyAtmosProcessor, EightDProcessor, ParametricEq,
    ParametricEqProcessor, PeakLimiter, ResponseCurve, ReverbParams, SpaceReverb,
    SpatialStageProcessor, SpatialStageState,
};
use crate::lyrics::{parse_lrc, parse_ttml, parsed_to_synced_lyrics};
use crate::models::{LoudnessProfile, RecommendationCandidate, SearchCandidate, Track};
use crate::playlist::{deduplicate_tracks, generate_m3u8, parse_m3u8};
use crate::recommendations::{
    apply_mmr, default_ranker_weights, rank_recommendations, train_sgd_step,
};
use crate::scanner::scan_local_directory;
use crate::search::{
    classify_intent, normalize_search_text, rerank_candidates, rerank_candidates_with_options,
};

fn get_str(env: &mut JNIEnv, input: &JString) -> Option<String> {
    env.get_string(input).ok().map(Into::into)
}

fn ret_str(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_scanDirectory(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let Some(path_str) = get_str(&mut env, &path) else {
        return ret_str(&mut env, "[]");
    };
    let tracks = scan_local_directory(&path_str);
    let json = serde_json::to_string(&tracks).unwrap_or_else(|_| "[]".into());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_decryptSaavnUrl(
    mut env: JNIEnv,
    _class: JClass,
    encrypted_b64: JString,
    target_bitrate: jint,
) -> jstring {
    let Some(b64) = get_str(&mut env, &encrypted_b64) else {
        return ret_str(&mut env, "");
    };
    let out = decrypt_saavn_media_url(&b64, target_bitrate.max(0) as u32).unwrap_or_default();
    ret_str(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_normalizeText(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let Some(s) = get_str(&mut env, &input) else {
        return ret_str(&mut env, "");
    };
    ret_str(&mut env, &normalize_text(&s))
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_phoneticSimplify(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let Some(s) = get_str(&mut env, &input) else {
        return ret_str(&mut env, "");
    };
    ret_str(&mut env, &phonetic_simplify(&s))
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_parseTtml(
    mut env: JNIEnv,
    _class: JClass,
    track_id: JString,
    ttml: JString,
) -> jstring {
    let tid = get_str(&mut env, &track_id).unwrap_or_default();
    let raw = get_str(&mut env, &ttml).unwrap_or_default();
    let parsed = parse_ttml(&raw);
    let synced = parsed_to_synced_lyrics(&tid, &parsed, "BetterLyrics (TTML)");
    let json = serde_json::to_string(&synced).unwrap_or_else(|_| "{}".into());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_parseLrc(
    mut env: JNIEnv,
    _class: JClass,
    track_id: JString,
    lrc: JString,
) -> jstring {
    let tid = get_str(&mut env, &track_id).unwrap_or_default();
    let raw = get_str(&mut env, &lrc).unwrap_or_default();
    let synced = parse_lrc(&tid, &raw, "LRCLIB");
    let json = serde_json::to_string(&synced).unwrap_or_else(|_| "{}".into());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_computeLoudnessGain(
    mut env: JNIEnv,
    _class: JClass,
    profile_name: JString,
    track_lufs: jdouble,
    track_peak_linear: jdouble,
    extra_eq_boost_db: jdouble,
) -> jdouble {
    let prof_str = get_str(&mut env, &profile_name).unwrap_or_else(|| "normal".into());
    let profile = match prof_str.as_str() {
        "loud" => LoudnessProfile::Loud,
        "quiet" => LoudnessProfile::Quiet,
        "off" => LoudnessProfile::Off,
        _ => LoudnessProfile::Normal,
    };
    compute_loudness_gain(profile, track_lufs, track_peak_linear, extra_eq_boost_db)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_getEqPresetsJson(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let json = serde_json::to_string(&default_eq_presets()).unwrap_or_else(|_| "[]".into());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_classifySearchIntent(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
) -> jstring {
    let q = get_str(&mut env, &query).unwrap_or_default();
    let intent = classify_intent(&q);
    let s = serde_json::to_string(&intent).unwrap_or_else(|_| "\"song\"".into());
    ret_str(&mut env, s.trim_matches('"'))
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_normalizeSearchText(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
) -> jstring {
    let q = get_str(&mut env, &query).unwrap_or_default();
    ret_str(&mut env, &normalize_search_text(&q))
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_rerankSearchJson(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
    candidates_json: JString,
) -> jstring {
    let q = get_str(&mut env, &query).unwrap_or_default();
    let c_json = get_str(&mut env, &candidates_json).unwrap_or_else(|| "[]".into());
    let candidates: Vec<SearchCandidate> = serde_json::from_str(&c_json).unwrap_or_default();
    let ranked = rerank_candidates(&q, candidates, None);
    let out = serde_json::to_string(&ranked).unwrap_or_else(|_| "[]".into());
    ret_str(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_rerankSearchOptionsJson(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
    candidates_json: JString,
    collapse_variants: jboolean,
) -> jstring {
    let q = get_str(&mut env, &query).unwrap_or_default();
    let c_json = get_str(&mut env, &candidates_json).unwrap_or_else(|| "[]".into());
    let candidates: Vec<SearchCandidate> = serde_json::from_str(&c_json).unwrap_or_default();
    let ranked = rerank_candidates_with_options(&q, candidates, None, collapse_variants != 0);
    let out = serde_json::to_string(&ranked).unwrap_or_else(|_| "[]".into());
    ret_str(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_rankRecommendationsJson(
    mut env: JNIEnv,
    _class: JClass,
    candidates_json: JString,
    weights_json: JString,
) -> jstring {
    let c_json = get_str(&mut env, &candidates_json).unwrap_or_else(|| "[]".into());
    let w_json = get_str(&mut env, &weights_json).unwrap_or_else(|| "{}".into());
    let candidates: Vec<RecommendationCandidate> =
        serde_json::from_str(&c_json).unwrap_or_default();
    let parsed_weights: std::collections::HashMap<String, f64> =
        serde_json::from_str(&w_json).unwrap_or_default();
    let weights = if parsed_weights.is_empty() {
        default_ranker_weights()
    } else {
        parsed_weights
    };
    let ranked = rank_recommendations(&weights, candidates);
    let out = serde_json::to_string(&ranked).unwrap_or_else(|_| "[]".into());
    ret_str(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_applyMmrJson(
    mut env: JNIEnv,
    _class: JClass,
    tracks_json: JString,
    max_per_artist: jint,
    lambda: jdouble,
) -> jstring {
    let t_json = get_str(&mut env, &tracks_json).unwrap_or_else(|| "[]".into());
    let tracks: Vec<Track> = serde_json::from_str(&t_json).unwrap_or_default();
    let selected = apply_mmr(tracks, max_per_artist.max(1) as usize, lambda);
    let out = serde_json::to_string(&selected).unwrap_or_else(|_| "[]".into());
    ret_str(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_exportM3u8(
    mut env: JNIEnv,
    _class: JClass,
    playlist_name: JString,
    tracks_json: JString,
) -> jstring {
    let name = get_str(&mut env, &playlist_name).unwrap_or_default();
    let t_json = get_str(&mut env, &tracks_json).unwrap_or_else(|| "[]".into());
    let tracks: Vec<Track> = serde_json::from_str(&t_json).unwrap_or_default();
    ret_str(&mut env, &generate_m3u8(&name, &tracks))
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_parseM3u8Json(
    mut env: JNIEnv,
    _class: JClass,
    content: JString,
) -> jstring {
    let raw = get_str(&mut env, &content).unwrap_or_default();
    let tracks = deduplicate_tracks(parse_m3u8(&raw));
    let out = serde_json::to_string(&tracks).unwrap_or_else(|_| "[]".into());
    ret_str(&mut env, &out)
}

pub(crate) struct DspPipeline {
    eq: ParametricEqProcessor,
    reverb: SpaceReverb,
    spatial: SpatialStageProcessor,
    eight_d: EightDProcessor,
    atmos: DolbyAtmosProcessor,
    limiter: PeakLimiter,
    channels: usize,
    eq_enabled: bool,
    reverb_enabled: bool,
    spatial_enabled: bool,
    mono_enabled: bool,
    limiter_enabled: bool,
}

impl DspPipeline {
    pub(crate) fn set_audio_modes(
        &mut self,
        eight_d_enabled: bool,
        eight_d_rate_hz: f32,
        mono_enabled: bool,
        atmos_enabled: bool,
    ) {
        self.eight_d
            .set_params(eight_d_enabled, eight_d_rate_hz, 1.0);
        self.mono_enabled = mono_enabled;
        self.atmos.set_enabled(atmos_enabled);
    }
}

fn read_f64_array(env: &JNIEnv, arr: &JDoubleArray) -> Vec<f64> {
    let Ok(len) = env.get_array_length(arr) else {
        return Vec::new();
    };
    let len = len.max(0) as usize;
    if len == 0 {
        return Vec::new();
    }
    let mut out = vec![0.0; len];
    if env.get_double_array_region(arr, 0, &mut out).is_err() {
        return Vec::new();
    }
    out
}

fn read_f32_array(env: &JNIEnv, arr: &JFloatArray, max_len: Option<usize>) -> Vec<f32> {
    let Ok(len) = env.get_array_length(arr) else {
        return Vec::new();
    };
    let mut len = len.max(0) as usize;
    if let Some(m) = max_len {
        len = len.min(m);
    }
    if len == 0 {
        return Vec::new();
    }
    let mut out = vec![0.0; len];
    if env.get_float_array_region(arr, 0, &mut out).is_err() {
        return Vec::new();
    }
    out
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspCreate(
    _env: JNIEnv,
    _class: JClass,
    sample_rate: jdouble,
    channels: jint,
) -> jlong {
    let sr = sample_rate.clamp(8000.0, 192_000.0);
    let ch = (channels.max(1) as usize).clamp(1, 8);
    let pipeline = DspPipeline {
        eq: ParametricEqProcessor::new(&ParametricEq::default(), sr, ch),
        reverb: SpaceReverb::new(sr as f32, ch.min(2), ReverbParams::default()),
        spatial: SpatialStageProcessor::new(sr as f32, SpatialStageState::studio_preset()),
        eight_d: EightDProcessor::new(sr as f32),
        atmos: DolbyAtmosProcessor::new(sr as f32),
        limiter: PeakLimiter::new(sr, ch),
        channels: ch,
        eq_enabled: false,
        reverb_enabled: false,
        spatial_enabled: false,
        mono_enabled: false,
        limiter_enabled: true,
    };
    Box::into_raw(Box::new(pipeline)) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe {
            drop(Box::from_raw(handle as *mut DspPipeline));
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspReset(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    let pipeline = unsafe { &mut *(handle as *mut DspPipeline) };
    pipeline.eq.reset();
    pipeline.reverb.clear();
    pipeline.spatial.clear();
    pipeline.eight_d.reset();
    pipeline.atmos.reset();
    pipeline.limiter.reset();
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspSetEq10Band(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    enabled: jboolean,
    gains_db: JDoubleArray,
    preamp_db: jdouble,
) {
    if handle == 0 {
        return;
    }
    let pipeline = unsafe { &mut *(handle as *mut DspPipeline) };
    pipeline.eq_enabled = enabled != 0;
    let gains = read_f64_array(&env, &gains_db);
    let eq = ParametricEq::from_10_band_gains(&gains, preamp_db);
    pipeline.eq.apply_profile(&eq);
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspSetReverb(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    enabled: jboolean,
    mix: jfloat,
    room_size: jfloat,
    damping: jfloat,
    wet: jfloat,
    dry: jfloat,
    width: jfloat,
    pre_delay_ms: jfloat,
) {
    if handle == 0 {
        return;
    }
    let pipeline = unsafe { &mut *(handle as *mut DspPipeline) };
    pipeline.reverb_enabled = enabled != 0;
    pipeline.reverb.params.enabled = enabled != 0;
    pipeline.reverb.params.mix = mix;
    pipeline.reverb.params.room_size = room_size;
    pipeline.reverb.params.damping = damping;
    pipeline.reverb.params.wet = wet;
    pipeline.reverb.params.dry = dry;
    pipeline.reverb.params.width = width;
    pipeline.reverb.params.pre_delay_ms = pre_delay_ms;
    pipeline.reverb.snap_gains();
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspSetSpatialStage(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    enabled: jboolean,
    room_size: jfloat,
    walls: jint,
    nodes_flat: JFloatArray,
) {
    if handle == 0 {
        return;
    }
    let pipeline = unsafe { &mut *(handle as *mut DspPipeline) };
    pipeline.spatial_enabled = enabled != 0;
    let flat = read_f32_array(&env, &nodes_flat, None);
    pipeline
        .spatial
        .set_state(build_spatial_state(enabled != 0, room_size, walls, &flat));
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspSetLimiterEnabled(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    enabled: jboolean,
) {
    if handle == 0 {
        return;
    }
    let pipeline = unsafe { &mut *(handle as *mut DspPipeline) };
    pipeline.limiter_enabled = enabled != 0;
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspSetAudioModes(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    eight_d_enabled: jboolean,
    eight_d_rate_hz: jfloat,
    mono_enabled: jboolean,
    atmos_enabled: jboolean,
) {
    if handle == 0 {
        return;
    }
    let pipeline = unsafe { &mut *(handle as *mut DspPipeline) };
    pipeline.set_audio_modes(
        eight_d_enabled != 0,
        eight_d_rate_hz,
        mono_enabled != 0,
        atmos_enabled != 0,
    );
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_dspProcessInterleaved(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    samples: JFloatArray,
    sample_count: jint,
) {
    if handle == 0 || sample_count <= 0 {
        return;
    }
    let pipeline = unsafe { &mut *(handle as *mut DspPipeline) };
    let mut buf = read_f32_array(&env, &samples, Some(sample_count as usize));
    if buf.is_empty() {
        return;
    }
    if pipeline.eq_enabled {
        pipeline.eq.process_interleaved(&mut buf);
    }
    if pipeline.reverb_enabled {
        pipeline.reverb.process_interleaved(&mut buf);
    }
    if pipeline.spatial_enabled && pipeline.channels == 2 {
        pipeline.spatial.process_interleaved_stereo(&mut buf);
    }
    if pipeline.channels == 2 {
        pipeline.atmos.process_interleaved_stereo(&mut buf);
        pipeline.eight_d.process_interleaved_stereo(&mut buf);
        if pipeline.mono_enabled {
            mono_downmix_interleaved_stereo(&mut buf);
        }
    }
    if pipeline.limiter_enabled {
        pipeline.limiter.process_interleaved(&mut buf);
    }
    let _ = env.set_float_array_region(&samples, 0, &buf);
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_computeEqResponseCurve(
    env: JNIEnv,
    _class: JClass,
    gains_db: JDoubleArray,
    preamp_db: jdouble,
    sample_rate: jdouble,
    freq_count: jint,
) -> jdoubleArray {
    let count = (freq_count.max(1) as usize).min(4096);
    let gains = read_f64_array(&env, &gains_db);
    let eq = ParametricEq::from_10_band_gains(&gains, preamp_db);
    let freqs = ResponseCurve::log_spaced(count, 20.0, 20_000.0);
    let curve = ResponseCurve::new(freqs, sample_rate);
    let mut db = curve.response(&eq.bands);
    for v in &mut db {
        *v += preamp_db;
    }
    let Ok(out) = env.new_double_array(db.len() as i32) else {
        return std::ptr::null_mut();
    };
    if env.set_double_array_region(&out, 0, &db).is_err() {
        return std::ptr::null_mut();
    }
    out.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_computeSpectrum(
    env: JNIEnv,
    _class: JClass,
    samples: JFloatArray,
    bin_count: jint,
) -> jfloatArray {
    let bins = (bin_count.max(1) as usize).min(2048);
    let buf = read_f32_array(&env, &samples, None);
    let mags = compute_spectrum_magnitudes(&buf, bins);
    let Ok(out) = env.new_float_array(mags.len() as i32) else {
        return std::ptr::null_mut();
    };
    if env.set_float_array_region(&out, 0, &mags).is_err() {
        return std::ptr::null_mut();
    }
    out.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_softify_shared_engine_SoftifyRustBridge_trainSgdStepJson(
    mut env: JNIEnv,
    _class: JClass,
    weights_json: JString,
    features_json: JString,
    positive_label: jboolean,
    learning_rate: jdouble,
) -> jstring {
    let w_json = get_str(&mut env, &weights_json).unwrap_or_else(|| "{}".into());
    let f_json = get_str(&mut env, &features_json).unwrap_or_else(|| "{}".into());
    let mut weights: std::collections::HashMap<String, f64> =
        serde_json::from_str(&w_json).unwrap_or_default();
    if weights.is_empty() {
        weights = default_ranker_weights();
    }
    let features: std::collections::HashMap<String, f64> =
        serde_json::from_str(&f_json).unwrap_or_default();
    train_sgd_step(&mut weights, &features, positive_label != 0, learning_rate);
    let out = serde_json::to_string(&weights).unwrap_or_else(|_| "{}".into());
    ret_str(&mut env, &out)
}
