use crate::models::{SearchCandidate, SearchIntent};
use std::collections::HashMap;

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
    let fallback = default_rerank_weights();
    let w = weights.unwrap_or(&fallback);
    let norm_query = normalize_search_text(query);

    let mut out: Vec<SearchCandidate> = candidates
        .into_iter()
        .filter(|c| {
            !c.track.id.starts_with("yt_")
                && !c.track.source_id.starts_with("yt_")
                && c.track.album.as_deref() != Some("YouTube")
        })
        .map(|mut c| {
            let norm_title = normalize_search_text(&c.track.title);
            let norm_artist = normalize_search_text(&c.track.artist);

            let is_exact = c.features.get("is_exact").copied().unwrap_or_else(|| {
                if !norm_query.is_empty() && (norm_query == norm_title || norm_query == norm_artist)
                {
                    1.0
                } else {
                    0.0
                }
            });

            let prefix_match = c.features.get("prefix_match").copied().unwrap_or_else(|| {
                if !norm_query.is_empty()
                    && (norm_title.starts_with(&norm_query) || norm_artist.starts_with(&norm_query))
                {
                    1.0
                } else {
                    0.0
                }
            });

            let edit_penalty = c
                .features
                .get("edit_distance_penalty")
                .copied()
                .unwrap_or_else(|| {
                    let min_dist = levenshtein_distance(&norm_query, &norm_title)
                        .min(levenshtein_distance(&norm_query, &norm_artist));
                    let max_len = norm_query
                        .chars()
                        .count()
                        .max(norm_title.chars().count())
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
                    lexical_similarity(&norm_query, &norm_title)
                        .max(lexical_similarity(&norm_query, &norm_artist))
                });
            let pop = c.features.get("popularity_proxy").copied().unwrap_or(0.0);

            c.score = is_exact * w.get("is_exact").copied().unwrap_or(3.0)
                + prefix_match * w.get("prefix_match").copied().unwrap_or(2.0)
                + played * w.get("played_count").copied().unwrap_or(1.5)
                + taste * w.get("taste_similarity").copied().unwrap_or(1.0)
                + pop * w.get("popularity_proxy").copied().unwrap_or(0.5)
                + edit_penalty * w.get("edit_distance_penalty").copied().unwrap_or(-1.2);
            c
        })
        .collect();

    out.sort_by(|a, b| b.score.total_cmp(&a.score));
    out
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
}
