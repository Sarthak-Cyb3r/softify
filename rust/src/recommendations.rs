use crate::models::{RecommendationCandidate, Track};
use std::collections::HashMap;

pub fn default_ranker_weights() -> HashMap<String, f64> {
    HashMap::from([
        ("bias".into(), -0.2),
        ("taste_sim".into(), 2.5),
        ("cooccurrence".into(), 1.8),
        ("recency".into(), 0.6),
        ("novelty".into(), 0.7),
        ("artist_skip_penalty".into(), -2.0),
    ])
}

/// Computes logistic regression recommendation score with 3-skip hard penalty invariant.
pub fn compute_recommendation_score(
    weights: &HashMap<String, f64>,
    features: &HashMap<String, f64>,
) -> f64 {
    let mut z = weights.get("bias").copied().unwrap_or(0.0);
    for (k, v) in features {
        z += weights.get(k).copied().unwrap_or(0.0) * v;
    }
    let clamped_z = z.clamp(-20.0, 20.0);
    let mut prob = 1.0 / (1.0 + (-clamped_z).exp());

    let skip_penalty = features.get("artist_skip_penalty").copied().unwrap_or(0.0);
    if skip_penalty >= 1.0 {
        let penalty_factor = (0.45 / (1.0 + 0.5 * (skip_penalty - 1.0))).clamp(0.05, 0.45);
        prob *= penalty_factor;
    }
    prob
}

pub fn rank_recommendations(
    weights: &HashMap<String, f64>,
    mut candidates: Vec<RecommendationCandidate>,
) -> Vec<RecommendationCandidate> {
    for c in &mut candidates {
        c.score = compute_recommendation_score(weights, &c.features);
    }
    candidates.sort_by(|a, b| b.score.total_cmp(&a.score));
    candidates
}

pub fn train_sgd_step(
    weights: &mut HashMap<String, f64>,
    features: &HashMap<String, f64>,
    positive_label: bool,
    learning_rate: f64,
) {
    let y = if positive_label { 1.0 } else { 0.0 };
    let mut z = weights.get("bias").copied().unwrap_or(0.0);
    for (k, v) in features {
        z += weights.get(k).copied().unwrap_or(0.0) * v;
    }
    let pred = 1.0 / (1.0 + (-z.clamp(-20.0, 20.0)).exp());
    let err = pred - y;

    let bias = weights.get("bias").copied().unwrap_or(0.0) - learning_rate * err;
    weights.insert("bias".into(), bias);
    for (k, v) in features {
        let cur = weights.get(k).copied().unwrap_or(0.0);
        weights.insert(k.clone(), cur - learning_rate * err * v);
    }
}

fn track_similarity(a: &Track, b: &Track) -> f64 {
    if a.id == b.id {
        return 1.0;
    }
    if a.artist.trim().eq_ignore_ascii_case(b.artist.trim()) {
        return 1.0;
    }
    if let (Some(aa), Some(ab)) = (&a.album, &b.album) {
        if aa.trim().eq_ignore_ascii_case(ab.trim()) {
            return 0.5;
        }
    }
    0.0
}

/// Applies Maximal Marginal Relevance (MMR) diversity re-ranking with per-artist cap.
pub fn apply_mmr(ranked: Vec<Track>, max_per_artist: usize, lambda: f64) -> Vec<Track> {
    if ranked.len() <= 1 || max_per_artist == 0 {
        return if max_per_artist == 0 {
            Vec::new()
        } else {
            ranked
        };
    }

    let n = ranked.len() as f64;
    let mut remaining: Vec<(Track, f64)> = ranked
        .into_iter()
        .enumerate()
        .map(|(i, t)| (t, 1.0 - (i as f64 / n)))
        .collect();
    let mut selected: Vec<Track> = Vec::new();
    let mut artist_counts: HashMap<String, usize> = HashMap::new();

    while !remaining.is_empty() {
        let mut best_idx: Option<usize> = None;
        let mut best_score = f64::NEG_INFINITY;

        for (idx, (candidate, rel)) in remaining.iter().enumerate() {
            let key = candidate.artist.trim().to_lowercase();
            if artist_counts.get(&key).copied().unwrap_or(0) >= max_per_artist {
                continue;
            }
            let max_sim = selected
                .iter()
                .map(|s| track_similarity(candidate, s))
                .fold(0.0_f64, f64::max);
            let mmr = lambda * rel - (1.0 - lambda) * max_sim;
            if mmr > best_score {
                best_score = mmr;
                best_idx = Some(idx);
            }
        }

        if let Some(idx) = best_idx {
            let (chosen, _) = remaining.remove(idx);
            let key = chosen.artist.trim().to_lowercase();
            *artist_counts.entry(key).or_insert(0) += 1;
            selected.push(chosen);
        } else {
            break;
        }
    }

    selected
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mk_track(id: &str, artist: &str) -> Track {
        Track {
            id: id.into(),
            source_id: id.into(),
            title: format!("Track {id}"),
            artist: artist.into(),
            album: None,
            duration_ms: 180_000,
            cover_url: None,
            match_confidence: None,
            is_liked: false,
            is_unavailable: false,
            is_lyrics_match: false,
            matched_lyric_snippet: None,
        }
    }

    #[test]
    fn mmr_enforces_artist_cap() {
        let tracks = vec![
            mk_track("1", "Artist A"),
            mk_track("2", "Artist A"),
            mk_track("3", "Artist A"),
            mk_track("4", "Artist B"),
        ];
        let out = apply_mmr(tracks, 2, 0.7);
        assert_eq!(out.len(), 3);
        let a_count = out.iter().filter(|t| t.artist == "Artist A").count();
        assert_eq!(a_count, 2);
    }
}
