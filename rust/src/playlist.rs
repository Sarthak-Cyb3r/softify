use crate::models::Track;
use std::collections::HashSet;

pub fn generate_m3u8(playlist_name: &str, tracks: &[Track]) -> String {
    let mut out = String::from("#EXTM3U\n");
    let trimmed = playlist_name.trim();
    if !trimmed.is_empty() {
        out.push_str(&format!("#PLAYLIST:{trimmed}\n"));
    }
    for t in tracks {
        let secs = t.duration_ms / 1000;
        let artist = if t.artist.trim().is_empty() {
            "Unknown Artist"
        } else {
            t.artist.trim()
        };
        let title = if t.title.trim().is_empty() {
            "Unknown Title"
        } else {
            t.title.trim()
        };
        out.push_str(&format!("#EXTINF:{secs},{artist} - {title}\n"));
        out.push_str(&format!("{}\n", t.source_id));
    }
    out
}

pub fn parse_m3u8(content: &str) -> Vec<Track> {
    let mut tracks = Vec::new();
    let mut pending_title: Option<String> = None;
    let mut pending_artist: Option<String> = None;
    let mut pending_dur_ms: u64 = 0;

    for raw in content.lines() {
        let line = raw.trim();
        if line.is_empty() || line == "#EXTM3U" || line.starts_with("#PLAYLIST:") {
            continue;
        }
        if let Some(info) = line.strip_prefix("#EXTINF:") {
            let (dur_str, label) = info.split_once(',').unwrap_or((info, ""));
            let secs = dur_str.trim().parse::<i64>().unwrap_or(0).max(0) as u64;
            pending_dur_ms = secs * 1000;
            if let Some((artist, title)) = label.split_once(" - ") {
                pending_artist = Some(artist.trim().to_string());
                pending_title = Some(title.trim().to_string());
            } else {
                pending_artist = Some("Unknown Artist".to_string());
                pending_title = Some(label.trim().to_string());
            }
            continue;
        }
        if line.starts_with('#') {
            continue;
        }
        let idx = tracks.len() + 1;
        tracks.push(Track {
            id: format!("m3u_{idx}"),
            source_id: line.to_string(),
            title: pending_title
                .take()
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| line.to_string()),
            artist: pending_artist
                .take()
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Unknown Artist".to_string()),
            album: None,
            duration_ms: pending_dur_ms,
            cover_url: None,
            match_confidence: None,
            is_liked: false,
            is_unavailable: false,
            is_lyrics_match: false,
            matched_lyric_snippet: None,
        });
        pending_dur_ms = 0;
    }

    tracks
}

pub fn deduplicate_tracks(tracks: Vec<Track>) -> Vec<Track> {
    let mut seen = HashSet::new();
    let mut out = Vec::with_capacity(tracks.len());
    for t in tracks {
        let key = format!(
            "{}::{}",
            t.title.trim().to_lowercase(),
            t.artist.trim().to_lowercase()
        );
        if seen.insert(key) {
            out.push(t);
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn roundtrips_m3u8() {
        let tracks = vec![Track {
            id: "1".into(),
            source_id: "saavn_abc".into(),
            title: "Nightcall".into(),
            artist: "Kavinsky".into(),
            album: None,
            duration_ms: 258_000,
            cover_url: None,
            match_confidence: None,
            is_liked: false,
            is_unavailable: false,
            is_lyrics_match: false,
            matched_lyric_snippet: None,
        }];
        let m3u = generate_m3u8("Synthwave", &tracks);
        let parsed = parse_m3u8(&m3u);
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].title, "Nightcall");
        assert_eq!(parsed[0].artist, "Kavinsky");
        assert_eq!(parsed[0].duration_ms, 258_000);
        assert_eq!(parsed[0].source_id, "saavn_abc");
    }
}
