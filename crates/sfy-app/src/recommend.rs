//! Multi-stage local Recommendation & Autoplay Radio engine (`sfy-app`).
//! Modeled after Spotify's multi-stage funnel (Candidate Generation -> Scoring ->
//! Diversity & Exploration Re-ranking -> Autoplay), running 100% locally with zero telemetry.

use crate::router::{normalize_text, ProviderRouter};
use sfy_domain::TrackMeta;
use std::collections::{HashMap, HashSet};

const VARIANT_PENALTY_TOKENS: &[&str] = &[
    "live",
    "remix",
    "karaoke",
    "slowed",
    "sped up",
    "lofi",
    "lo-fi",
    "instrumental",
    "cover",
];

#[derive(Debug, Clone, Default)]
pub struct SessionFeedback {
    pub skipped_tracks: HashSet<String>,
    pub skipped_artists: HashMap<String, i32>,
    pub completed_artists: HashMap<String, i32>,
}

impl SessionFeedback {
    pub fn record_skip(&mut self, track: &TrackMeta) {
        self.skipped_tracks.insert(track_dedup_key(track));
        if let Some(a) = track.artists.first() {
            let k = normalize_text(&a.name);
            if !k.is_empty() {
                *self.skipped_artists.entry(k).or_insert(0) += 1;
            }
        }
    }

    pub fn record_completion(&mut self, track: &TrackMeta) {
        if let Some(a) = track.artists.first() {
            let k = normalize_text(&a.name);
            if !k.is_empty() {
                *self.completed_artists.entry(k).or_insert(0) += 1;
            }
        }
    }
}

pub struct RecommendationEngine;

impl RecommendationEngine {
    /// Stage 1–3: Retrieve candidates from provider-native Song Radio + seed-context search
    /// in parallel, score with session feedback (skips/completions), and apply BaRT diversity.
    pub async fn generate_up_next(
        router: &std::sync::Arc<ProviderRouter>,
        seed: &TrackMeta,
        session_history: &[TrackMeta],
        favorites: &[TrackMeta],
        existing_queue: &[TrackMeta],
        feedback: &SessionFeedback,
        desired_count: usize,
    ) -> Vec<TrackMeta> {
        let queries = Self::build_retrieval_queries(seed, session_history, favorites);
        let radio_router = router.clone();
        let radio_seed = seed.clone();
        let radio_fut = async move { radio_router.recommendations(&radio_seed).await };

        let search_fut = async {
            let mut set = tokio::task::JoinSet::new();
            for (q_idx, query) in queries.into_iter().enumerate() {
                let r = router.clone();
                set.spawn(async move {
                    let (items, _) = r.search(&query, 10).await;
                    (q_idx, items)
                });
            }
            let mut out = Vec::new();
            while let Some(res) = set.join_next().await {
                if let Ok((q_idx, items)) = res {
                    out.push((q_idx, items));
                }
            }
            out
        };

        let (radio_items, search_batches) = tokio::join!(radio_fut, search_fut);

        let mut raw_candidates = Vec::new();
        // Radio items get highest collaborative-filtering priority (is_radio = true)
        for (rank, item) in radio_items.into_iter().enumerate() {
            raw_candidates.push((true, rank, item));
        }
        for (q_idx, items) in search_batches {
            for item in items {
                raw_candidates.push((false, q_idx, item));
            }
        }

        let ranked = Self::score_and_rerank_with_feedback(
            seed,
            session_history,
            favorites,
            existing_queue,
            feedback,
            raw_candidates,
        );
        ranked.into_iter().take(desired_count).collect()
    }

    /// Stage 1: Seed-focused candidate retrieval queries (keeps language/mood coherent):
    /// 1. Seed title + artist (finds soundtrack/mood/era neighbors)
    /// 2. Seed album (if present, finds album/movie siblings)
    /// 3. Seed primary artist (catalog)
    /// 4. Featured/collaborating artist on seed, or most recent session artist
    fn build_retrieval_queries(
        seed: &TrackMeta,
        _session_history: &[TrackMeta],
        _favorites: &[TrackMeta],
    ) -> Vec<String> {
        let mut queries = Vec::new();
        let mut seen_q = HashSet::new();

        let seed_artist = seed
            .artists
            .first()
            .map(|a| a.name.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or("");

        let title_artist_q = if seed_artist.is_empty() {
            seed.title.clone()
        } else {
            format!("{} {}", seed.title, seed_artist)
        };
        if seen_q.insert(normalize_text(&title_artist_q)) {
            queries.push(title_artist_q);
        }

        if let Some(album) = &seed.album {
            let trimmed = album.trim();
            if !trimmed.is_empty() && seen_q.insert(normalize_text(trimmed)) {
                queries.push(trimmed.to_string());
            }
        }

        if !seed_artist.is_empty() && seen_q.insert(normalize_text(seed_artist)) {
            queries.push(seed_artist.to_string());
        }

        if let Some(collab) = seed
            .artists
            .get(1)
            .map(|a| a.name.trim())
            .filter(|s| !s.is_empty())
        {
            if seen_q.insert(normalize_text(collab)) {
                queries.push(collab.to_string());
            }
        }

        queries
    }

    /// Stage 2 & 3: Score candidates by collaborative-filtering radio rank, affinity,
    /// session skip/completion feedback, duration proximity, and BaRT artist-diversity.
    pub fn score_and_rerank(
        seed: &TrackMeta,
        session_history: &[TrackMeta],
        favorites: &[TrackMeta],
        existing_queue: &[TrackMeta],
        candidates: Vec<(usize, TrackMeta)>,
    ) -> Vec<TrackMeta> {
        let tagged = candidates.into_iter().map(|(q, t)| (false, q, t)).collect();
        Self::score_and_rerank_with_feedback(
            seed,
            session_history,
            favorites,
            existing_queue,
            &SessionFeedback::default(),
            tagged,
        )
    }

    pub fn score_and_rerank_with_feedback(
        seed: &TrackMeta,
        session_history: &[TrackMeta],
        favorites: &[TrackMeta],
        existing_queue: &[TrackMeta],
        feedback: &SessionFeedback,
        candidates: Vec<(bool, usize, TrackMeta)>,
    ) -> Vec<TrackMeta> {
        let mut blocked_keys: HashSet<String> = HashSet::new();
        for t in existing_queue.iter().chain(std::iter::once(seed)) {
            blocked_keys.insert(track_dedup_key(t));
        }
        let recent_history_keys: HashSet<String> = session_history
            .iter()
            .take(12)
            .map(track_dedup_key)
            .collect();

        let fav_artists: HashSet<String> = favorites
            .iter()
            .flat_map(|t| t.artists.iter().map(|a| normalize_text(&a.name)))
            .collect();
        let session_artists: HashSet<String> = session_history
            .iter()
            .take(5)
            .flat_map(|t| t.artists.iter().map(|a| normalize_text(&a.name)))
            .collect();
        let seed_artists: HashSet<String> = seed
            .artists
            .iter()
            .map(|a| normalize_text(&a.name))
            .collect();
        let seed_has_variant = has_variant_token(&seed.title);

        let mut deduped: HashMap<String, (i32, TrackMeta)> = HashMap::new();

        for (is_radio, rank, cand) in candidates {
            let key = track_dedup_key(&cand);
            if blocked_keys.contains(&key) {
                continue;
            }

            let mut score: i32 = if is_radio {
                // Provider collaborative-filtering radio rank (highest priority so each song has its own queue)
                (95 - (rank as i32 * 2)).max(45)
            } else {
                match rank {
                    0 => 55,
                    1 => 42,
                    2 => 34,
                    _ => 24,
                }
            };

            let cand_artists: Vec<String> = cand
                .artists
                .iter()
                .map(|a| normalize_text(&a.name))
                .collect();

            if cand_artists.iter().any(|a| seed_artists.contains(a)) {
                score += 20;
            }
            if cand_artists.iter().any(|a| session_artists.contains(a)) {
                score += 5;
            }
            if cand_artists.iter().any(|a| fav_artists.contains(a)) {
                score += 6;
            }
            if let (Some(sd), Some(cd)) = (seed.duration_ms, cand.duration_ms) {
                let diff_sec = sd.abs_diff(cd) / 1000;
                if diff_sec <= 45 {
                    score += 12;
                } else if diff_sec > 180 {
                    score -= 15;
                }
            }
            for a in &cand_artists {
                if let Some(&comp) = feedback.completed_artists.get(a) {
                    score += 6 * comp.min(2);
                }
                if let Some(&skip) = feedback.skipped_artists.get(a) {
                    score -= 35 * skip.min(3);
                }
            }
            if feedback.skipped_tracks.contains(&key) {
                score -= 120;
            }
            if recent_history_keys.contains(&key) {
                score -= 45; // Anti-repeat penalty
            }
            if !seed_has_variant && has_variant_token(&cand.title) {
                score -= 45; // Avoid unintended slowed/remix/karaoke
            }
            if cand.provider.0 == "jiosaavn" {
                score += 5; // Reliable primary stream resolution
            }

            deduped
                .entry(key)
                .and_modify(|(best_s, best_t)| {
                    if score > *best_s {
                        *best_s = score;
                        *best_t = cand.clone();
                    }
                })
                .or_insert((score, cand));
        }

        let mut pool: Vec<(i32, TrackMeta)> = deduped.into_values().collect();
        pool.sort_by_key(|a| std::cmp::Reverse(a.0));

        // BaRT-style diversity re-ranking: avoid consecutive same-artist runs and cap per-artist density
        let mut result = Vec::with_capacity(pool.len());
        let mut artist_counts: HashMap<String, usize> = HashMap::new();
        let mut last_artist = seed
            .artists
            .first()
            .map(|a| normalize_text(&a.name))
            .unwrap_or_default();

        while !pool.is_empty() {
            let best_score = pool[0].0;
            let pick_idx = pool
                .iter()
                .position(|(s, t)| {
                    let a = t
                        .artists
                        .first()
                        .map(|x| normalize_text(&x.name))
                        .unwrap_or_default();
                    let count = artist_counts.get(&a).copied().unwrap_or(0);
                    // Never promote a low-quality remix/skipped track over a high-scoring match just for diversity.
                    let quality_ok = *s >= 45 || *s >= best_score - 30;
                    quality_ok && a != last_artist && count < 2
                })
                .or_else(|| {
                    pool.iter().position(|(s, t)| {
                        let a = t
                            .artists
                            .first()
                            .map(|x| normalize_text(&x.name))
                            .unwrap_or_default();
                        let quality_ok = *s >= 45 || *s >= best_score - 30;
                        (quality_ok && a != last_artist) || pool.len() == 1
                    })
                })
                .unwrap_or(0);
            let (_, chosen) = pool.remove(pick_idx);
            last_artist = chosen
                .artists
                .first()
                .map(|a| normalize_text(&a.name))
                .unwrap_or_default();
            *artist_counts.entry(last_artist.clone()).or_insert(0) += 1;
            result.push(chosen);
        }

        result
    }
}

fn strip_title_suffixes(title: &str) -> &str {
    let base = title.split('(').next().unwrap_or(title);
    let base = base.split('[').next().unwrap_or(base);
    base.split(" - ").next().unwrap_or(base).trim()
}

fn track_dedup_key(t: &TrackMeta) -> String {
    let artist = t
        .artists
        .first()
        .map(|a| normalize_text(&a.name))
        .unwrap_or_default();
    format!(
        "{}::{}",
        normalize_text(strip_title_suffixes(&t.title)),
        artist
    )
}

fn has_variant_token(title: &str) -> bool {
    let lower = normalize_text(title);
    VARIANT_PENALTY_TOKENS
        .iter()
        .any(|tok| lower.split_whitespace().any(|w| w == *tok) || lower.contains(tok))
}

#[cfg(test)]
mod tests {
    use super::*;
    use sfy_domain::{ArtistRef, ProviderId, ProviderTrackId};

    fn track(id: &str, title: &str, artist: &str) -> TrackMeta {
        TrackMeta {
            provider: ProviderId("jiosaavn".into()),
            provider_track_id: ProviderTrackId(id.into()),
            title: title.into(),
            artists: vec![ArtistRef {
                id: None,
                name: artist.into(),
            }],
            album: None,
            album_id: None,
            duration_ms: Some(210_000),
            artwork_url: None,
            explicit: false,
            isrc: None,
        }
    }

    #[test]
    fn reranker_enforces_artist_diversity_and_filters_variants() {
        let seed = track("1", "Kesariya", "Arijit Singh");
        let candidates = vec![
            (0, track("1", "Kesariya", "Arijit Singh")), // duplicate of seed -> filtered
            (0, track("2", "Apna Bana Le", "Arijit Singh")),
            (0, track("3", "Tum Hi Ho", "Arijit Singh")),
            (0, track("4", "Kesariya (Slowed + Reverb)", "Arijit Singh")), // same base title as seed -> filtered
            (
                0,
                track("6", "Channa Mereya (Slowed + Reverb)", "Arijit Singh"),
            ), // variant penalty
            (1, track("5", "Pasoori", "Ali Sethi")),
        ];

        let ranked = RecommendationEngine::score_and_rerank(&seed, &[], &[], &[], candidates);
        assert!(!ranked.iter().any(|t| t.title == "Kesariya"));
        assert!(!ranked
            .iter()
            .any(|t| t.title == "Kesariya (Slowed + Reverb)"));
        // First item should NOT be Arijit Singh when Ali Sethi is available (diversity after seed)
        assert_eq!(ranked[0].artists[0].name, "Ali Sethi");
        // Variant of another song should be pushed to the bottom
        assert_eq!(
            ranked.last().unwrap().title,
            "Channa Mereya (Slowed + Reverb)"
        );
    }
}
