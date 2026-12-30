//! Multi-signal cross-service track matcher combining Redomi and Mochy's `TrackMatcher`.
//! Pure Rust, zero IO, zero extra dependencies.

const VERSION_WORDS: &[&str] = &[
    "remix", "live", "acoustic", "instrumental", "karaoke", "sped up", "speed up", "slowed",
    "nightcore", "demo", "cover", "edit", "mix", "version", "unplugged", "orchestral", "piano",
    "acapella", "a cappella", "mashup", "reverb", "8d", "lofi", "lo-fi", "stripped", "commentary",
    "interview", "intro", "outro", "skit", "extended", "radio edit",
];

const EDITION_WORDS: &[&str] = &["clean", "explicit", "censored", "single", "deluxe"];
const STOP_WORDS: &[&str] = &["the", "and", "a", "an"];

/// Folds common Latin diacritics, smart quotes, dashes, whitespace, and case.
pub fn fold_text(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for ch in text.chars().flat_map(|c| c.to_lowercase()) {
        match ch {
            '\u{2018}' | '\u{2019}' => out.push('\''),
            '\u{201C}' | '\u{201D}' => out.push('"'),
            '\u{2013}' | '\u{2014}' => out.push('-'),
            '\u{00A0}' | '\u{2000}'..='\u{200B}' | '\u{202F}' | '\u{3000}' => out.push(' '),
            'à' | 'á' | 'â' | 'ã' | 'ä' | 'å' | 'ā' | 'ă' | 'ą' => out.push('a'),
            'ç' | 'ć' | 'č' => out.push('c'),
            'ď' | 'đ' => out.push('d'),
            'è' | 'é' | 'ê' | 'ë' | 'ē' | 'ė' | 'ę' | 'ě' => out.push('e'),
            'ì' | 'í' | 'î' | 'ï' | 'ī' | 'į' => out.push('i'),
            'ñ' | 'ń' | 'ň' => out.push('n'),
            'ò' | 'ó' | 'ô' | 'õ' | 'ö' | 'ø' | 'ō' | 'ő' => out.push('o'),
            'ù' | 'ú' | 'û' | 'ü' | 'ū' | 'ů' | 'ű' => out.push('u'),
            'ý' | 'ÿ' => out.push('y'),
            'ź' | 'ż' | 'ž' => out.push('z'),
            'ś' | 'š' | 'ş' => out.push('s'),
            'ł' => out.push('l'),
            'ß' => out.push_str("ss"),
            'æ' => out.push_str("ae"),
            'œ' => out.push_str("oe"),
            _ => out.push(ch),
        }
    }
    out.trim().to_owned()
}

fn words(raw: &str) -> Vec<String> {
    let mut out = Vec::new();
    let mut cur = String::new();
    for ch in fold_text(raw).chars() {
        if ch.is_alphanumeric() {
            cur.push(ch);
        } else if !cur.is_empty() {
            out.push(std::mem::take(&mut cur));
        }
    }
    if !cur.is_empty() {
        out.push(cur);
    }
    out
}

fn strip_parens_matching(input: &str, pred: fn(&str) -> bool) -> String {
    let mut out = String::with_capacity(input.len());
    let chars: Vec<char> = input.chars().collect();
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '(' || chars[i] == '[' {
            let close = if chars[i] == '(' { ')' } else { ']' };
            if let Some(rel_end) = chars[i + 1..].iter().position(|&c| c == close) {
                let inner: String = chars[i + 1..i + 1 + rel_end].iter().collect();
                if pred(&inner) {
                    out.push(' ');
                    i += rel_end + 2;
                    continue;
                }
            }
        }
        out.push(chars[i]);
        i += 1;
    }
    out
}

fn is_feat_group(inner: &str) -> bool {
    let l = inner.trim().to_lowercase();
    l.starts_with("feat.")
        || l.starts_with("feat ")
        || l.starts_with("ft.")
        || l.starts_with("ft ")
        || l.starts_with("featuring ")
        || l.starts_with("with ")
        || l.starts_with("prod.")
        || l.starts_with("prod ")
}

fn is_decor_group(inner: &str) -> bool {
    let l = inner.to_lowercase();
    const DECOR: &[&str] = &[
        "remaster", "official", "video", "audio", "lyric", "visualizer", "visualiser", "mv",
        "m/v", "explicit", "clean", "hd", "4k", "hq", "bonus track", "deluxe",
    ];
    DECOR.iter().any(|k| l.contains(k))
}

fn strip_dash_decor(s: &str) -> &str {
    for sep in [" - ", " – ", " — "] {
        if let Some(idx) = s.find(sep) {
            let tail = s[idx + sep.len()..].to_lowercase();
            if is_decor_group(&tail) || tail.contains("topic") {
                return &s[..idx];
            }
        }
    }
    s
}

fn strip_feat_tail(s: &str) -> &str {
    let l = s.to_lowercase();
    for pat in [" feat.", " feat ", " ft.", " ft ", " featuring "] {
        if let Some(idx) = l.find(pat) {
            return &s[..idx];
        }
    }
    s
}

/// Returns a clean canonical title stripped of featuring tags and catalog decorations.
pub fn core_title(raw: &str) -> String {
    let t = fold_text(raw);
    let t = strip_parens_matching(&t, is_feat_group);
    let t = strip_parens_matching(&t, is_decor_group);
    let t = strip_dash_decor(&t);
    let t = strip_feat_tail(t);
    words(t).join(" ")
}

fn contains_word_phrase(haystack: &str, phrase: &str) -> bool {
    let mut start = 0;
    while let Some(pos) = haystack[start..].find(phrase) {
        let abs = start + pos;
        let end = abs + phrase.len();
        let left_ok = abs == 0
            || !haystack[..abs]
                .chars()
                .next_back()
                .map(|c| c.is_alphanumeric())
                .unwrap_or(false);
        let right_ok = end == haystack.len()
            || !haystack[end..]
                .chars()
                .next()
                .map(|c| c.is_alphanumeric())
                .unwrap_or(false);
        if left_ok && right_ok {
            return true;
        }
        start = abs + phrase.len().max(1);
    }
    false
}

fn levenshtein_ratio(a: &str, b: &str) -> f32 {
    if a == b {
        return 1.0;
    }
    let ac: Vec<char> = a.chars().collect();
    let bc: Vec<char> = b.chars().collect();
    if ac.is_empty() || bc.is_empty() {
        return 0.0;
    }
    let m = ac.len();
    let n = bc.len();
    let mut prev: Vec<usize> = (0..=n).collect();
    let mut curr = vec![0usize; n + 1];
    for i in 1..=m {
        curr[0] = i;
        for j in 1..=n {
            let cost = if ac[i - 1] == bc[j - 1] { 0 } else { 1 };
            curr[j] = (curr[j - 1] + 1).min(prev[j] + 1).min(prev[j - 1] + cost);
        }
        std::mem::swap(&mut prev, &mut curr);
    }
    1.0 - (prev[n] as f32 / m.max(n) as f32)
}

fn bigram_dice(a: &str, b: &str) -> f32 {
    let ca: Vec<char> = a.chars().filter(|c| !c.is_whitespace()).collect();
    let cb: Vec<char> = b.chars().filter(|c| !c.is_whitespace()).collect();
    if ca.len() < 2 || cb.len() < 2 {
        return if ca == cb && !ca.is_empty() { 1.0 } else { 0.0 };
    }
    use std::collections::HashSet;
    let ba: HashSet<(char, char)> = ca.windows(2).map(|w| (w[0], w[1])).collect();
    let bb: HashSet<(char, char)> = cb.windows(2).map(|w| (w[0], w[1])).collect();
    let inter = ba.intersection(&bb).count() as f32;
    (2.0 * inter) / (ba.len() + bb.len()) as f32
}

fn title_similarity(a: &str, b: &str) -> f32 {
    if a.is_empty() || b.is_empty() {
        return 0.0;
    }
    if a == b {
        return 1.0;
    }
    use std::collections::HashSet;
    let ta: HashSet<String> = words(a)
        .into_iter()
        .filter(|w| w.len() > 1 && !STOP_WORDS.contains(&w.as_str()))
        .collect();
    let tb: HashSet<String> = words(b)
        .into_iter()
        .filter(|w| w.len() > 1 && !STOP_WORDS.contains(&w.as_str()))
        .collect();
    let token_f1 = if !ta.is_empty() && !tb.is_empty() {
        let inter = ta.intersection(&tb).count() as f32;
        (2.0 * inter) / (ta.len() + tb.len()) as f32
    } else {
        0.0
    };
    let dice = bigram_dice(a, b);
    let lev = levenshtein_ratio(a, b);
    (0.45 * token_f1 + 0.35 * dice + 0.20 * lev).clamp(0.0, 1.0)
}

fn split_artists(raw_artist: &str) -> Vec<String> {
    let folded = fold_text(raw_artist);
    let normalized = folded
        .replace("feat.", ",")
        .replace("featuring", ",")
        .replace(" feat ", ",")
        .replace(" ft.", ",")
        .replace(" ft ", ",")
        .replace(" with ", ",")
        .replace(" and ", ",")
        .replace(['&', '+', '/', '×'], ",");
    let mut out = Vec::new();
    for part in normalized.split(',') {
        let clean = words(part).join(" ");
        if !clean.is_empty() && !out.contains(&clean) {
            out.push(clean);
        }
    }
    out
}

fn artist_similarity(q: &[String], s: &[String]) -> f32 {
    if q.is_empty() || s.is_empty() {
        return 0.5;
    }
    let lead_q = &q[0];
    let lead_s = &s[0];
    let mut best_lead = 0.0f32;
    for sa in s {
        if sa == lead_q || sa.contains(lead_q) || lead_q.contains(sa) {
            best_lead = 1.0;
            break;
        }
        best_lead = best_lead.max(levenshtein_ratio(lead_q, sa));
    }
    if q.len() == 1 {
        return best_lead;
    }
    let matched = q
        .iter()
        .filter(|qa| s.iter().any(|sa| sa == *qa || levenshtein_ratio(qa, sa) >= 0.84))
        .count();
    let overlap = matched as f32 / q.len() as f32;
    let lead_bonus = if lead_q == lead_s { 0.08 } else { 0.0 };
    (0.55 * best_lead + 0.45 * overlap + lead_bonus).clamp(0.0, 1.0)
}

fn duration_score(target_ms: u64, cand_ms: u64) -> f32 {
    if target_ms == 0 || cand_ms == 0 {
        return 0.65;
    }
    let diff_sec = (target_ms as f32 - cand_ms as f32).abs() / 1000.0;
    (-(diff_sec * diff_sec) / (2.0 * 8.0 * 8.0)).exp().clamp(0.0, 1.0)
}

fn album_bonus(q_album: &str, s_album: &str) -> f32 {
    let qa = core_title(q_album);
    let sa = core_title(s_album);
    if qa.is_empty() || sa.is_empty() {
        return 0.0;
    }
    if qa == sa {
        1.0
    } else if qa.contains(&sa) || sa.contains(&qa) {
        0.7
    } else {
        0.0
    }
}

/// Scores how well a candidate recording matches the target query on `[0.0, 1.0]`.
#[allow(clippy::too_many_arguments)]
pub fn score_track_match(
    target_title: &str,
    target_artist: &str,
    target_dur_ms: u64,
    target_album: &str,
    target_isrc: &str,
    cand_title: &str,
    cand_artist: &str,
    cand_dur_ms: u64,
    cand_album: &str,
    cand_isrc: &str,
) -> f32 {
    let ti = target_isrc.trim();
    if !ti.is_empty() && ti.eq_ignore_ascii_case(cand_isrc.trim()) {
        return 1.0;
    }

    let q_core = core_title(target_title);
    let s_core = core_title(cand_title);
    let t_sim = title_similarity(&q_core, &s_core);
    if t_sim < 0.52 {
        return 0.0;
    }

    let q_art = split_artists(target_artist);
    let s_art = split_artists(cand_artist);
    let a_sim = artist_similarity(&q_art, &s_art);
    if a_sim < 0.45 {
        return 0.0;
    }

    let dur = duration_score(target_dur_ms, cand_dur_ms);
    let alb = album_bonus(target_album, cand_album);

    let q_raw = fold_text(target_title);
    let s_raw = fold_text(cand_title);
    let version_mismatch = VERSION_WORDS
        .iter()
        .filter(|w| contains_word_phrase(&q_raw, w) != contains_word_phrase(&s_raw, w))
        .count() as f32;
    let edition_mismatch = EDITION_WORDS
        .iter()
        .filter(|w| contains_word_phrase(&q_raw, w) != contains_word_phrase(&s_raw, w))
        .count() as f32;

    let penalty = 0.24 * version_mismatch + 0.04 * edition_mismatch;
    let base = 0.48 * t_sim + 0.30 * a_sim + 0.18 * dur + 0.04 * alb;
    (base - penalty).clamp(0.0, 1.0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn exact_track_scores_high_and_remix_is_penalized() {
        let exact = score_track_match(
            "Kesariya (Official Video)",
            "Arijit Singh & Pritam",
            268_000,
            "Brahmastra",
            "",
            "Kesariya",
            "Arijit Singh",
            269_000,
            "Brahmastra",
            "",
        );
        let remix = score_track_match(
            "Kesariya",
            "Arijit Singh",
            268_000,
            "",
            "",
            "Kesariya (Slowed + Reverb Remix)",
            "Arijit Singh",
            290_000,
            "",
            "",
        );
        assert!(exact > 0.85, "expected exact > 0.85, got {exact}");
        assert!(remix < 0.45, "expected remix < 0.45, got {remix}");
    }

    #[test]
    fn isrc_short_circuits_to_perfect_score() {
        let s = score_track_match(
            "Track A", "Artist X", 100_000, "", "INB123456789",
            "Different Name", "Other", 200_000, "", "inb123456789",
        );
        assert_eq!(s, 1.0);
    }
}
