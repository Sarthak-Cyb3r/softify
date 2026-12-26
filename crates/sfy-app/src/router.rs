//! `ProviderRouter`: parallel search, confident-match validation, and automatic fallback.

use serde::{Deserialize, Serialize};
use sfy_domain::{
    Cursor, ProviderError, QualityPreference, SearchQuery, StreamCandidate, TrackMeta,
};
use sfy_ports::MusicProvider;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};

const VARIANT_MARKERS: &[&str] = &[
    "live",
    "remix",
    "karaoke",
    "slowed",
    "sped up",
    "speed up",
    "reverb",
    "lofi",
    "lo-fi",
    "acoustic",
    "instrumental",
    "cover",
];

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProviderDiagnostic {
    pub provider_id: String,
    pub status: String,
    pub result_count: usize,
    pub error: Option<String>,
}

#[derive(Debug, Clone)]
pub struct ResolvedPlayback {
    pub provider_id: String,
    pub track: TrackMeta,
    pub candidates: Vec<StreamCandidate>,
    pub selected: StreamCandidate,
    pub fallback_notes: Vec<String>,
}

pub fn normalize_text(s: &str) -> String {
    s.to_lowercase()
        .replace('&', " and ")
        .chars()
        .map(|c| {
            if c.is_alphanumeric() || c.is_whitespace() {
                c
            } else {
                ' '
            }
        })
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

fn variant_tags(title: &str) -> HashSet<&'static str> {
    let lower = normalize_text(title);
    VARIANT_MARKERS
        .iter()
        .copied()
        .filter(|m| lower.split_whitespace().any(|w| w == *m) || lower.contains(m))
        .collect()
}

/// Strips soundtrack/noise suffixes like `(From "Badlapur")`, `[Official Audio]`,
/// `(feat. X)`, or `- Remastered` so cross-provider matching finds the original track.
pub fn clean_match_title(title: &str) -> String {
    let mut s = title.to_string();
    for (open, close) in [('(', ')'), ('[', ']')] {
        let mut out = String::with_capacity(s.len());
        let mut depth = 0usize;
        for ch in s.chars() {
            if ch == open {
                depth += 1;
                continue;
            }
            if ch == close && depth > 0 {
                depth -= 1;
                continue;
            }
            if depth == 0 {
                out.push(ch);
            }
        }
        if !out.trim().is_empty() {
            s = out;
        }
    }
    if let Some((head, _)) = s.split_once(" - ") {
        if !head.trim().is_empty() {
            s = head.to_string();
        }
    }
    if let Some((head, _)) = s.split_once(" | ") {
        if !head.trim().is_empty() {
            s = head.to_string();
        }
    }
    s.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Confident match (`PLAN.md` Section 4.2):
/// normalized title + artist agree AND duration within ~3s,
/// AND never silently play a different version (live, remix, karaoke, slowed/sped up)
/// unless the requested track also has that version tag.
pub fn is_confident_match(target: &TrackMeta, candidate: &TrackMeta) -> bool {
    let t_clean = clean_match_title(&target.title);
    let c_clean = clean_match_title(&candidate.title);
    let t_title = normalize_text(&t_clean);
    let c_title = normalize_text(&c_clean);
    if t_title.is_empty() || c_title.is_empty() {
        return false;
    }
    if !(c_title.contains(&t_title) || t_title.contains(&c_title)) {
        return false;
    }

    let t_tags = variant_tags(&target.title);
    let c_tags = variant_tags(&candidate.title);
    if t_tags != c_tags {
        return false;
    }

    let t_artists: Vec<String> = target
        .artists
        .iter()
        .map(|a| normalize_text(&a.name))
        .collect();
    let c_artists: Vec<String> = candidate
        .artists
        .iter()
        .map(|a| normalize_text(&a.name))
        .collect();
    if !t_artists.is_empty() && !c_artists.is_empty() {
        let artist_overlap = t_artists.iter().any(|ta| {
            c_artists
                .iter()
                .any(|ca| !ta.is_empty() && !ca.is_empty() && (ca.contains(ta) || ta.contains(ca)))
        });
        if !artist_overlap {
            return false;
        }
    }

    if let (Some(td), Some(cd)) = (target.duration_ms, candidate.duration_ms) {
        if td.abs_diff(cd) > 3500 {
            return false;
        }
    }

    true
}

/// Lightweight YT Music -> JioSaavn bridge cache & matcher.
/// Search requests run primarily on YT Music (original studio releases ranked first),
/// while playback requests bridge seamlessly to JioSaavn (320 kbps AAC) with cached ID mapping.
pub struct YtmSaavnBridge {
    cache: Mutex<HashMap<String, TrackMeta>>,
}

impl Default for YtmSaavnBridge {
    fn default() -> Self {
        Self::new()
    }
}

impl YtmSaavnBridge {
    pub fn new() -> Self {
        Self {
            cache: Mutex::new(HashMap::new()),
        }
    }

    pub fn get(&self, ytm_track_id: &str) -> Option<TrackMeta> {
        self.cache.lock().ok()?.get(ytm_track_id).cloned()
    }

    pub fn insert(&self, ytm_track_id: &str, saavn_track: TrackMeta) {
        if let Ok(mut map) = self.cache.lock() {
            if map.len() >= 512 {
                map.clear();
            }
            map.insert(ytm_track_id.to_string(), saavn_track);
        }
    }
}

pub struct ProviderRouter {
    providers: Vec<Arc<dyn MusicProvider>>,
    priority: Vec<String>,
    pub prefer_highest_quality_across_providers: bool,
    pub bridge: YtmSaavnBridge,
}

impl ProviderRouter {
    pub fn new(providers: Vec<Arc<dyn MusicProvider>>, priority: Vec<String>) -> Self {
        Self {
            providers,
            priority,
            prefer_highest_quality_across_providers: false,
            bridge: YtmSaavnBridge::new(),
        }
    }

    fn ordered_providers(&self) -> Vec<Arc<dyn MusicProvider>> {
        let mut by_id: HashMap<String, Arc<dyn MusicProvider>> = self
            .providers
            .iter()
            .map(|p| (p.id().0, p.clone()))
            .collect();
        let mut ordered = Vec::new();
        for id in &self.priority {
            if let Some(p) = by_id.remove(id) {
                ordered.push(p);
            }
        }
        for (_, p) in by_id {
            ordered.push(p);
        }
        ordered
    }

    const EXTRA_SPAM_MARKERS: &[&str] = &[
        "mashup",
        "unplugged",
        "ringtone",
        "status",
        "whatsapp",
        "8d",
        "nightcore",
        "tiktok",
        "dj",
    ];

    fn canonical_title_key(title: &str) -> String {
        let mut s = title.trim().to_string();
        // Strip parenthetical / bracketed suffixes like "(From ...)" or "[Coke Studio]"
        for (open, close) in [('(', ')'), ('[', ']')] {
            while let Some(start) = s.find(open) {
                if let Some(rel_end) = s[start..].find(close) {
                    s.replace_range(start..=start + rel_end, " ");
                } else {
                    s.truncate(start);
                    break;
                }
            }
        }
        // Strip trailing " - ..." qualifiers such as "- Coke Studio", "- Live", "- From ..."
        if let Some(idx) = s.find(" - ") {
            s.truncate(idx);
        }
        normalize_text(&s)
    }

    fn score_search_candidate(
        query: &str,
        track: &TrackMeta,
        rank_in_provider: usize,
        provider_idx: usize,
        providers_count: usize,
    ) -> f64 {
        let q_norm = normalize_text(query);
        let q_tokens: Vec<&str> = q_norm.split_whitespace().collect();
        let q_variants = variant_tags(query);

        let t_norm = normalize_text(&track.title);
        let a_norm = track
            .album
            .as_deref()
            .map(normalize_text)
            .unwrap_or_default();
        let combined = format!("{t_norm} {a_norm}");

        let mut score = (30.0 - rank_in_provider as f64).max(0.0) * 1.4;

        if !q_norm.is_empty() {
            let c_norm = Self::canonical_title_key(&track.title);
            if t_norm == q_norm || c_norm == q_norm {
                score += 42.0;
            } else if t_norm.starts_with(&q_norm) || q_norm.starts_with(&t_norm) {
                score += 22.0;
            } else if !q_tokens.is_empty() && q_tokens.iter().all(|tok| t_norm.contains(tok)) {
                score += 14.0;
            } else if !q_tokens.is_empty() {
                let hits = q_tokens.iter().filter(|tok| t_norm.contains(**tok)).count();
                score += (hits as f64 / q_tokens.len() as f64) * 10.0;
            }
        }

        // Penalize covers, instrumentals, lofi, slowed, remixes, etc. unless requested.
        let t_variants = variant_tags(&combined);
        let has_unrequested_variant = t_variants.iter().any(|v| !q_variants.contains(v))
            || Self::EXTRA_SPAM_MARKERS.iter().any(|m| {
                combined.split_whitespace().any(|w| w == *m)
                    && !q_norm.split_whitespace().any(|w| w == *m)
            });
        if has_unrequested_variant {
            score -= 50.0;
        }

        // Boost official soundtracks / real albums vs self-titled single uploads.
        if a_norm.contains("original motion picture soundtrack") || a_norm.contains("ost") {
            score += 12.0;
        } else if !a_norm.is_empty() && a_norm != t_norm {
            score += 8.0;
        }

        if track.artwork_url.is_some() {
            score += 6.0;
        }
        if track.artists.len() >= 2 {
            score += 5.0;
        }

        if let Some(d) = track.duration_ms {
            if (90_000..=480_000).contains(&d) {
                score += 4.0;
            } else if d < 60_000 {
                score -= 20.0;
            }
        }

        // Strongly prefer original releases from YT Music for search metadata;
        // playback is bridged to JioSaavn (320 kbps AAC) via YtmSaavnBridge.
        if track.provider.0 == "ytmusic" && !has_unrequested_variant {
            score += 24.0;
        } else if !has_unrequested_variant && t_norm == q_norm {
            score += providers_count.saturating_sub(provider_idx) as f64 * 6.0;
        } else {
            score += providers_count.saturating_sub(provider_idx) as f64 * 2.0;
        }
        // Extra penalty for unofficial re-uploads / fan lyric videos / slowed versions
        if combined.contains("lyrics") && !q_norm.contains("lyrics") {
            score -= 18.0;
        }
        if combined.contains("cover") && !q_norm.contains("cover") {
            score -= 30.0;
        }
        score
    }

    pub async fn search(
        &self,
        query: &str,
        limit: u32,
    ) -> (Vec<TrackMeta>, Vec<ProviderDiagnostic>) {
        let all_providers = self.ordered_providers();
        // Route search requests to YT Music first; only fall back to JioSaavn if YT Music fails or returns empty.
        let ytm_first: Vec<_> = all_providers
            .iter()
            .filter(|p| p.id().0 == "ytmusic")
            .cloned()
            .collect();
        let providers = if !ytm_first.is_empty() {
            ytm_first
        } else {
            all_providers.clone()
        };
        let providers_count = providers.len();
        let q = SearchQuery {
            text: query.to_string(),
            limit,
            cursor: Cursor(None),
        };

        let mut handles = Vec::new();
        for (idx, p) in providers.into_iter().enumerate() {
            let q_clone = q.clone();
            handles.push(tokio::spawn(async move {
                let id = p.id().0;
                let res = p.search(&q_clone).await;
                (idx, id, res)
            }));
        }

        let mut per_provider = Vec::new();
        for h in handles {
            if let Ok(item) = h.await {
                per_provider.push(item);
            }
        }
        // If YT Music failed or returned zero items, automatically fall back to other providers (e.g., JioSaavn).
        let got_any = per_provider
            .iter()
            .any(|(_, _, r)| r.as_ref().is_ok_and(|p| !p.items.is_empty()));
        if !got_any {
            for (idx, p) in all_providers.into_iter().enumerate() {
                if p.id().0 == "ytmusic" {
                    continue;
                }
                let id = p.id().0;
                let res = p.search(&q).await;
                per_provider.push((idx + 1, id, res));
            }
        }
        per_provider.sort_by_key(|(idx, _, _)| *idx);

        let mut deduped: Vec<(f64, TrackMeta)> = Vec::new();
        let mut diags = Vec::new();

        for (provider_idx, id, res) in per_provider {
            match res {
                Ok(page) => {
                    diags.push(ProviderDiagnostic {
                        provider_id: id,
                        status: "ok".into(),
                        result_count: page.items.len(),
                        error: None,
                    });
                    for (rank_in_provider, t) in page.items.into_iter().enumerate() {
                        let cand_title = Self::canonical_title_key(&t.title);
                        let score = Self::score_search_candidate(
                            query,
                            &t,
                            rank_in_provider,
                            provider_idx,
                            providers_count,
                        );
                        if let Some(existing) = deduped.iter_mut().find(|(_, prev)| {
                            if Self::canonical_title_key(&prev.title) != cand_title {
                                return false;
                            }
                            let shares_artist = t.artists.iter().any(|a| {
                                let na = normalize_text(&a.name);
                                !na.is_empty()
                                    && prev.artists.iter().any(|b| normalize_text(&b.name) == na)
                            });
                            let close_duration = match (t.duration_ms, prev.duration_ms) {
                                (Some(a), Some(b)) => a.abs_diff(b) <= 6_000,
                                _ => false,
                            };
                            shares_artist || close_duration
                        }) {
                            if score > existing.0 {
                                *existing = (score, t);
                            }
                        } else {
                            deduped.push((score, t));
                        }
                    }
                }
                Err(err) => {
                    diags.push(ProviderDiagnostic {
                        provider_id: id,
                        status: "error".into(),
                        result_count: 0,
                        error: Some(err.to_string()),
                    });
                }
            }
        }

        let mut scored = deduped;
        scored.sort_by(|a, b| b.0.partial_cmp(&a.0).unwrap_or(std::cmp::Ordering::Equal));
        let merged = scored
            .into_iter()
            .take(limit.clamp(1, 50) as usize)
            .map(|(_, t)| t)
            .collect();

        (merged, diags)
    }

    pub async fn resolve_for_playback(
        &self,
        track: &TrackMeta,
        quality_pref: QualityPreference,
    ) -> Result<ResolvedPlayback, ProviderError> {
        let mut ordered = self.ordered_providers();
        // Always send playback requests through JioSaavn first when bridging from YT Music
        // so listeners get 320 kbps AAC with YT Music as fallback.
        if let Some(pos) = ordered.iter().position(|p| p.id().0 == "jiosaavn") {
            if pos > 0 {
                let p = ordered.remove(pos);
                ordered.insert(0, p);
            }
        }
        let mut fallback_notes = Vec::new();
        let mut best_across: Option<ResolvedPlayback> = None;
        let mut last_err: Option<ProviderError> = None;

        for p in ordered {
            let pid = p.id().0;
            let (matched_track, candidates) = if pid == track.provider.0 {
                match p.resolve_streams(&track.provider_track_id).await {
                    Ok(c) => (track.clone(), c),
                    Err(e) => {
                        fallback_notes.push(format!("{pid} failed resolve_streams: {e}"));
                        last_err = Some(e);
                        continue;
                    }
                }
            } else {
                // Fast cached bridge lookup for YT Music -> JioSaavn
                let mut matched = if track.provider.0 == "ytmusic" && pid == "jiosaavn" {
                    self.bridge.get(&track.provider_track_id.0)
                } else {
                    None
                };
                if matched.is_none() {
                    let clean_title = clean_match_title(&track.title);
                    let artist_q = track.artists.first().map(|a| a.name.as_str()).unwrap_or("");
                    let q_text = format!("{clean_title} {artist_q}").trim().to_string();
                    for q in [q_text, clean_title] {
                        if q.trim().is_empty() {
                            continue;
                        }
                        let page = match p
                            .search(&SearchQuery {
                                text: q,
                                limit: 8,
                                cursor: Cursor(None),
                            })
                            .await
                        {
                            Ok(page) => page,
                            Err(e) => {
                                fallback_notes.push(format!("{pid} search failed: {e}"));
                                last_err.get_or_insert(e);
                                continue;
                            }
                        };
                        if let Some(m) = page
                            .items
                            .into_iter()
                            .find(|c| is_confident_match(track, c))
                        {
                            if track.provider.0 == "ytmusic" && pid == "jiosaavn" {
                                self.bridge.insert(&track.provider_track_id.0, m.clone());
                            }
                            matched = Some(m);
                            break;
                        }
                    }
                }
                let Some(m) = matched else {
                    fallback_notes.push(format!("{pid} no confident match for '{}'", track.title));
                    continue;
                };
                match p.resolve_streams(&m.provider_track_id).await {
                    Ok(c) => (m, c),
                    Err(e) => {
                        fallback_notes.push(format!("{pid} stream resolve failed: {e}"));
                        last_err = Some(e);
                        continue;
                    }
                }
            };

            let Some(selected) = sfy_quality::select_best(&candidates, quality_pref) else {
                fallback_notes.push(format!("{pid} returned zero stream candidates"));
                continue;
            };

            let resolved = ResolvedPlayback {
                provider_id: pid,
                track: matched_track,
                candidates,
                selected,
                fallback_notes: fallback_notes.clone(),
            };

            if !self.prefer_highest_quality_across_providers {
                return Ok(resolved);
            }

            let replace = match &best_across {
                None => true,
                Some(curr) => {
                    let pair = [curr.selected.clone(), resolved.selected.clone()];
                    let top = sfy_quality::select_best(&pair, quality_pref);
                    top.as_ref() == Some(&resolved.selected) && curr.selected != resolved.selected
                }
            };
            if replace {
                best_across = Some(resolved);
            }
        }

        best_across.ok_or_else(|| last_err.unwrap_or(ProviderError::NotFound))
    }

    pub async fn recommendations(&self, seed: &TrackMeta) -> Vec<TrackMeta> {
        let providers = self.ordered_providers();
        if let Some(p) = providers.iter().find(|p| p.id() == seed.provider) {
            if let Ok(items) = p.recommendations(&seed.provider_track_id).await {
                if !items.is_empty() {
                    return items;
                }
            }
        }
        // Fallback: find confident match on another provider that supports radio and fetch its radio
        let q = SearchQuery {
            text: format!(
                "{} {}",
                seed.title,
                seed.artists.first().map(|a| a.name.as_str()).unwrap_or("")
            ),
            limit: 5,
            cursor: Cursor(None),
        };
        for p in providers {
            if p.id() == seed.provider {
                continue;
            }
            if let Ok(page) = p.search(&q).await {
                if let Some(m) = page.items.into_iter().find(|c| is_confident_match(seed, c)) {
                    if let Ok(items) = p.recommendations(&m.provider_track_id).await {
                        if !items.is_empty() {
                            return items;
                        }
                    }
                }
            }
        }
        Vec::new()
    }
}
