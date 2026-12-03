use crate::models::{SearchCandidate, SearchIntent};
use std::collections::{HashMap, HashSet};

const VARIANT_KEYWORDS: &[&str] = &[
    "remix",
    "lofi",
    "lo fi",
    "lo-fi",
    "slowed",
    "reverb",
    "acoustic",
    "unplugged",
    "live",
    "instrumental",
    "karaoke",
    "cover",
    "mashup",
    "radio edit",
    "club mix",
    "extended",
    "reprise",
    "sped up",
    "nightcore",
    "8d",
    "3d",
    "version",
];

fn contains_variant_keyword(text: &str) -> bool {
    let lower = normalize_search_text(text);
    VARIANT_KEYWORDS.iter().any(|kw| {
        lower == *kw || lower.contains(&format!(" {kw}")) || lower.contains(&format!("{kw} "))
    })
}

/// Extracts canonical normalized song title and whether it looks like an alternate version/remix/live edit.
pub fn canonical_title_and_variant(title: &str) -> (String, bool) {
    let mut is_variant = contains_variant_keyword(title);
    let mut stripped = String::with_capacity(title.len());
    let mut paren_depth: usize = 0;
    let mut bracket_depth: usize = 0;
    let mut segment_buf = String::new();

    for ch in title.chars() {
        match ch {
            '(' => {
                if paren_depth == 0 && bracket_depth == 0 {
                    segment_buf.clear();
                }
                paren_depth += 1;
            }
            ')' if paren_depth > 0 => {
                paren_depth -= 1;
                if paren_depth == 0 && bracket_depth == 0 {
                    if contains_variant_keyword(&segment_buf) {
                        is_variant = true;
                    }
                    let lower_seg = segment_buf.to_lowercase();
                    if !(lower_seg.contains("feat")
                        || lower_seg.contains("ft.")
                        || lower_seg.contains("from ")
                        || is_variant)
                    {
                        // Ignore generic soundtrack/metadata parentheticals when computing canonical song key
                    }
                    segment_buf.clear();
                }
            }
            '[' => {
                if paren_depth == 0 && bracket_depth == 0 {
                    segment_buf.clear();
                }
                bracket_depth += 1;
            }
            ']' if bracket_depth > 0 => {
                bracket_depth -= 1;
                if paren_depth == 0 && bracket_depth == 0 {
                    if contains_variant_keyword(&segment_buf) {
                        is_variant = true;
                    }
                    segment_buf.clear();
                }
            }
            _ => {
                if paren_depth > 0 || bracket_depth > 0 {
                    segment_buf.push(ch);
                } else {
                    stripped.push(ch);
                }
            }
        }
    }

    if let Some((head, tail)) = stripped.split_once(" - ") {
        let norm_tail = normalize_search_text(tail);
        if contains_variant_keyword(&norm_tail)
            || norm_tail.starts_with("from ")
            || norm_tail.starts_with("feat")
            || norm_tail.starts_with("ft ")
            || norm_tail.ends_with(" edit")
            || norm_tail.ends_with(" mix")
        {
            is_variant =
                is_variant || contains_variant_keyword(&norm_tail) || norm_tail.ends_with(" mix");
            stripped = head.to_string();
        }
    }

    let canon = normalize_search_text(&stripped);
    let final_canon = if canon.is_empty() {
        normalize_search_text(title)
    } else {
        canon
    };
    (final_canon, is_variant)
}

pub fn primary_artist_key(artist: &str) -> String {
    let lower = artist.to_lowercase();
    for sep in [
        ",",
        "&",
        "/",
        "|",
        " feat.",
        " feat ",
        " ft.",
        " ft ",
        " featuring ",
        " with ",
    ] {
        if let Some((head, _)) = lower.split_once(sep) {
            let trimmed = normalize_search_text(head);
            if !trimmed.is_empty() {
                return trimmed;
            }
        }
    }
    normalize_search_text(&lower)
}

fn fold_diacritic(ch: char) -> &'static str {
    match ch {
        'à' | 'á' | 'â' | 'ã' | 'ä' | 'å' | 'ā' | 'ă' | 'ą' => "a",
        'æ' => "ae",
        'ç' | 'ć' | 'č' | 'ĉ' | 'ċ' => "c",
        'ď' | 'đ' => "d",
        'è' | 'é' | 'ê' | 'ë' | 'ē' | 'ĕ' | 'ė' | 'ę' | 'ě' => "e",
        'ì' | 'í' | 'î' | 'ï' | 'ī' | 'ĭ' | 'į' => "i",
        'ñ' | 'ń' | 'ň' | 'ņ' => "n",
        'ò' | 'ó' | 'ô' | 'õ' | 'ö' | 'ø' | 'ō' | 'ŏ' | 'ő' => "o",
        'œ' => "oe",
        'ř' | 'ŕ' | 'ŗ' => "r",
        'š' | 'ś' | 'ŝ' | 'ş' | 'ș' => "s",
        'ß' => "ss",
        'ť' | 'ţ' | 'ț' => "t",
        'ù' | 'ú' | 'û' | 'ü' | 'ū' | 'ŭ' | 'ů' | 'ű' | 'ų' => "u",
        'ý' | 'ÿ' | 'ŷ' => "y",
        'ž' | 'ź' | 'ż' => "z",
        _ => "",
    }
}

/// Normalizes text: lowercases, folds Latin diacritics, collapses punctuation to spaces.
pub fn normalize_search_text(text: &str) -> String {
    if text.is_empty() {
        return String::new();
    }
    let mut folded = String::with_capacity(text.len());
    for ch in text.to_lowercase().chars() {
        let rep = fold_diacritic(ch);
        if !rep.is_empty() {
            folded.push_str(rep);
        } else if ch.is_alphanumeric() || ch.is_whitespace() {
            folded.push(ch);
        } else {
            folded.push(' ');
        }
    }
    folded.split_whitespace().collect::<Vec<_>>().join(" ")
}

pub fn levenshtein_distance(a: &str, b: &str) -> usize {
    let ac: Vec<char> = a.chars().collect();
    let bc: Vec<char> = b.chars().collect();
    if ac.is_empty() {
        return bc.len();
    }
    if bc.is_empty() {
        return ac.len();
    }
    let mut prev: Vec<usize> = (0..=bc.len()).collect();
    let mut curr = vec![0usize; bc.len() + 1];
    for (i, ca) in ac.iter().enumerate() {
        curr[0] = i + 1;
        for (j, cb) in bc.iter().enumerate() {
            let cost = usize::from(ca != cb);
            curr[j + 1] = (curr[j] + 1).min(prev[j + 1] + 1).min(prev[j] + cost);
        }
        std::mem::swap(&mut prev, &mut curr);
    }
    prev[bc.len()]
}

pub fn lexical_similarity(a: &str, b: &str) -> f64 {
    let max_len = a.chars().count().max(b.chars().count());
    if max_len == 0 {
        return 1.0;
    }
    let dist = levenshtein_distance(a, b);
    1.0 - (dist as f64 / max_len as f64)
}

pub fn matches_artist(track_artist: &str, target_artist: &str) -> bool {
    let norm_track = normalize_search_text(track_artist);
    let norm_target = normalize_search_text(target_artist);
    if norm_target.is_empty() || norm_track.is_empty() {
        return false;
    }
    if norm_track == norm_target {
        return true;
    }
    for sep in [
        ",",
        "&",
        "/",
        "|",
        " feat. ",
        " feat ",
        " ft. ",
        " ft ",
        " featuring ",
        " with ",
    ] {
        if norm_track.contains(sep) {
            for part in norm_track
                .split(sep)
                .map(str::trim)
                .filter(|s| !s.is_empty())
            {
                if part == norm_target
                    || part.starts_with(&format!("{norm_target} "))
                    || part.ends_with(&format!(" {norm_target}"))
                    || part.contains(&format!(" {norm_target} "))
                {
                    return true;
                }
            }
        }
    }
    false
}

const KNOWN_ARTISTS: &[&str] = &[
    "arijit singh",
    "the weeknd",
    "taylor swift",
    "ed sheeran",
    "drake",
    "coldplay",
    "diljit dosanjh",
    "badshah",
    "shreya ghoshal",
    "atif aslam",
    "pritam",
    "lata mangeshkar",
    "kishore kumar",
    "kk",
    "a r rahman",
    "ar rahman",
    "justin bieber",
    "post malone",
    "dua lipa",
    "billie eilish",
    "eminem",
    "kanye west",
    "bruno mars",
];

const MOOD_KEYWORDS: &[&str] = &[
    "sad",
    "happy",
    "party",
    "chill",
    "relaxed",
    "workout",
    "gym",
    "running",
    "romantic",
    "love",
    "heartbreak",
    "focus",
    "study",
    "sleep",
    "lofi",
    "lo-fi",
    "peaceful",
    "calm",
    "dance",
    "club",
    "driving",
    "night",
    "morning",
    "retro",
    "energetic",
];

const GENRE_KEYWORDS: &[&str] = &[
    "hindi",
    "punjabi",
    "bollywood",
    "english",
    "pop",
    "rock",
    "hip hop",
    "hip-hop",
    "rap",
    "jazz",
    "classical",
    "acoustic",
    "metal",
    "edm",
    "electronic",
    "r&b",
    "soul",
];

pub fn classify_intent(query: &str) -> SearchIntent {
    let norm = normalize_search_text(query);
    if norm.is_empty() {
        return SearchIntent::Mixed;
    }
    if KNOWN_ARTISTS.iter().any(|a| *a == norm) {
        return SearchIntent::Artist;
    }
    let has_mood = MOOD_KEYWORDS
        .iter()
        .any(|m| norm == *m || norm.contains(&format!(" {m}")) || norm.contains(&format!("{m} ")));
    let has_genre = GENRE_KEYWORDS
        .iter()
        .any(|g| norm == *g || norm.contains(&format!(" {g}")) || norm.contains(&format!("{g} ")));
    match (has_mood, has_genre) {
        (true, true) => SearchIntent::Mixed,
        (true, false) => SearchIntent::Mood,
        (false, true) => SearchIntent::Genre,
        (false, false) => SearchIntent::Song,
    }
}

pub fn default_rerank_weights() -> HashMap<String, f64> {
    HashMap::from([
        ("is_exact".into(), 3.0),
        ("prefix_match".into(), 2.0),
        ("played_count".into(), 1.5),
        ("taste_similarity".into(), 1.0),
        ("popularity_proxy".into(), 0.5),
        ("edit_distance_penalty".into(), -1.2),
    ])
}

pub fn rerank_candidates(
    query: &str,
    candidates: Vec<SearchCandidate>,
    weights: Option<&HashMap<String, f64>>,
) -> Vec<SearchCandidate> {
    rerank_candidates_with_options(query, candidates, weights, true)
}

pub fn rerank_candidates_with_options(
    query: &str,
    candidates: Vec<SearchCandidate>,
    weights: Option<&HashMap<String, f64>>,
    collapse_variants: bool,
) -> Vec<SearchCandidate> {
    let fallback = default_rerank_weights();
    let w = weights.unwrap_or(&fallback);
    let norm_query = normalize_search_text(query);
    let query_wants_variant = contains_variant_keyword(&norm_query);
    let query_tokens: Vec<&str> = norm_query.split_whitespace().collect();

    let mut out: Vec<SearchCandidate> = candidates
        .into_iter()
        .filter(|c| {
            !c.track.id.starts_with("yt_")
                && !c.track.source_id.starts_with("yt_")
                && c.track.album.as_deref() != Some("YouTube")
        })
        .map(|mut c| {
            let norm_title = normalize_search_text(&c.track.title);
            let (canon_title, is_variant) = canonical_title_and_variant(&c.track.title);
            let norm_artist = normalize_search_text(&c.track.artist);
            let combined_text = format!("{canon_title} {norm_artist}");

            let is_exact = c.features.get("is_exact").copied().unwrap_or_else(|| {
                if !norm_query.is_empty()
                    && (norm_query == norm_title
                        || norm_query == canon_title
                        || norm_query == norm_artist)
                {
                    1.0
                } else {
                    0.0
                }
            });

            let prefix_match = c.features.get("prefix_match").copied().unwrap_or_else(|| {
                if !norm_query.is_empty()
                    && (canon_title.starts_with(&norm_query)
                        || norm_title.starts_with(&norm_query)
                        || norm_artist.starts_with(&norm_query))
                {
                    1.0
                } else {
                    0.0
                }
            });

            let token_overlap = if query_tokens.is_empty() {
                0.0
            } else {
                let matched = query_tokens
                    .iter()
                    .filter(|tok| {
                        combined_text
                            .split_whitespace()
                            .any(|word| word == **tok || word.starts_with(*tok))
                    })
                    .count();
                matched as f64 / query_tokens.len() as f64
            };

            let edit_penalty = c
                .features
                .get("edit_distance_penalty")
                .copied()
                .unwrap_or_else(|| {
                    let min_dist = levenshtein_distance(&norm_query, &canon_title)
                        .min(levenshtein_distance(&norm_query, &norm_artist));
                    let max_len = norm_query
                        .chars()
                        .count()
                        .max(canon_title.chars().count())
                        .max(norm_artist.chars().count());
                    if max_len > 0 {
                        min_dist as f64 / max_len as f64
                    } else {
                        0.0
                    }
                });

            let played = c.features.get("played_count").copied().unwrap_or(0.0);
            let taste = c
                .features
                .get("taste_similarity")
                .copied()
                .unwrap_or_else(|| {
                    lexical_similarity(&norm_query, &canon_title)
                        .max(lexical_similarity(&norm_query, &norm_artist))
                });
            let pop = c.features.get("popularity_proxy").copied().unwrap_or(0.0);
            let variant_adjustment = if query_wants_variant {
                0.0
            } else if is_variant {
                -1.8
            } else {
                0.85
            };
            let liked_bonus = if c.track.is_liked { 0.35 } else { 0.0 };

            c.score = is_exact * w.get("is_exact").copied().unwrap_or(3.0)
                + prefix_match * w.get("prefix_match").copied().unwrap_or(2.0)
                + token_overlap * 2.4
                + played * w.get("played_count").copied().unwrap_or(1.5)
                + taste * w.get("taste_similarity").copied().unwrap_or(1.0)
                + pop * w.get("popularity_proxy").copied().unwrap_or(0.5)
                + edit_penalty * w.get("edit_distance_penalty").copied().unwrap_or(-1.2)
                + variant_adjustment
                + liked_bonus;
            c
        })
        .collect();

    out.sort_by(|a, b| b.score.total_cmp(&a.score));

    if !collapse_variants || query_wants_variant {
        return out;
    }

    let mut seen_keys: HashSet<(String, String)> = HashSet::new();
    let mut deduplicated = Vec::with_capacity(out.len());
    for candidate in out {
        let (canon_title, _) = canonical_title_and_variant(&candidate.track.title);
        let artist_key = primary_artist_key(&candidate.track.artist);
        if seen_keys.insert((canon_title, artist_key)) {
            deduplicated.push(candidate);
        }
    }
    deduplicated
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::models::Track;

    #[test]
    fn normalizes_and_reranks_candidates() {
        assert_eq!(normalize_search_text("Café del Mar!"), "cafe del mar");
        assert_eq!(classify_intent("Arijit Singh"), SearchIntent::Artist);
        assert_eq!(classify_intent("sad workout"), SearchIntent::Mood);

        let c1 = SearchCandidate {
            track: Track {
                id: "1".into(),
                source_id: "saavn_1".into(),
                title: "Blinding Lights".into(),
                artist: "The Weeknd".into(),
                album: None,
                duration_ms: 200_000,
                cover_url: None,
                match_confidence: None,
                is_liked: false,
                is_unavailable: false,
                is_lyrics_match: false,
                matched_lyric_snippet: None,
            },
            features: HashMap::new(),
            score: 0.0,
        };
        let c2 = SearchCandidate {
            track: Track {
                id: "2".into(),
                source_id: "saavn_2".into(),
                title: "Other Song".into(),
                artist: "Someone".into(),
                album: None,
                duration_ms: 180_000,
                cover_url: None,
                match_confidence: None,
                is_liked: false,
                is_unavailable: false,
                is_lyrics_match: false,
                matched_lyric_snippet: None,
            },
            features: HashMap::new(),
            score: 0.0,
        };
        let ranked = rerank_candidates("blinding lights", vec![c2, c1], None);
        assert_eq!(ranked[0].track.id, "1");
    }

    #[test]
    fn collapses_duplicate_song_variants_preferring_original() {
        let mk = |id: &str, title: &str, artist: &str| SearchCandidate {
            track: Track {
                id: id.into(),
                source_id: id.into(),
                title: title.into(),
                artist: artist.into(),
                album: None,
                duration_ms: 210_000,
                cover_url: None,
                match_confidence: None,
                is_liked: false,
                is_unavailable: false,
                is_lyrics_match: false,
                matched_lyric_snippet: None,
            },
            features: HashMap::new(),
            score: 0.0,
        };
        let lofi = mk("v_lofi", "Tum Hi Ho (Lofi Mix)", "Arijit Singh");
        let remix = mk("v_remix", "Tum Hi Ho - DJ Remix", "Arijit Singh");
        let orig = mk("v_orig", "Tum Hi Ho", "Arijit Singh");
        let ranked = rerank_candidates("tum hi ho", vec![lofi, remix, orig], None);
        assert_eq!(ranked.len(), 1);
        assert_eq!(ranked[0].track.id, "v_orig");

        // When explicitly searching for "lofi", keep variants visible
        let lofi_ranked = rerank_candidates(
            "tum hi ho lofi",
            vec![
                mk("v_lofi", "Tum Hi Ho (Lofi Mix)", "Arijit Singh"),
                mk("v_orig", "Tum Hi Ho", "Arijit Singh"),
            ],
            None,
        );
        assert_eq!(lofi_ranked.len(), 2);
    }
}
