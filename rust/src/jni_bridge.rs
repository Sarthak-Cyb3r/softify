use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jdouble, jint, jstring};
use jni::JNIEnv;

use crate::cipher::{decrypt_saavn_media_url, normalize_text, phonetic_simplify};
use crate::dsp::{compute_loudness_gain, default_eq_presets};
use crate::lyrics::{parse_lrc, parse_ttml, parsed_to_synced_lyrics};
use crate::models::{LoudnessProfile, RecommendationCandidate, SearchCandidate, Track};
use crate::playlist::{deduplicate_tracks, generate_m3u8, parse_m3u8};
use crate::recommendations::{apply_mmr, default_ranker_weights, rank_recommendations};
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
