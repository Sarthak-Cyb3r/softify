use base64::{engine::general_purpose::STANDARD as B64, Engine as _};
use cipher::{block_padding::Pkcs7, BlockDecryptMut, KeyInit};
use des::Des;
use ecb::Decryptor;
use reqwest::Client;
use serde::Deserialize;
use std::time::Instant;

type DesEcbDec = Decryptor<Des>;

const SAAVN_DES_KEY: &[u8; 8] = b"38346591";

#[derive(Debug, Deserialize)]
struct SearchResponse {
    #[serde(default)]
    results: Vec<SongItem>,
}

#[derive(Debug, Deserialize)]
struct SongItem {
    id: Option<String>,
    title: Option<String>,
    subtitle: Option<String>,
    more_info: Option<MoreInfo>,
}

#[derive(Debug, Deserialize)]
struct MoreInfo {
    duration: Option<String>,
    encrypted_media_url: Option<String>,
    #[serde(rename = "320kbps")]
    is_320kbps: Option<String>,
    vlink: Option<String>,
    artistMap: Option<ArtistMap>,
}

#[derive(Debug, Deserialize)]
struct ArtistMap {
    #[serde(default)]
    primary_artists: Vec<ArtistInfo>,
}

#[derive(Debug, Deserialize)]
struct ArtistInfo {
    name: Option<String>,
}

struct CorpusTrack {
    title: &'static str,
    artist: &'static str,
    expected_secs: u64,
}

const CORPUS: &[CorpusTrack] = &[
    // 10 Hindi / Indian tracks
    CorpusTrack { title: "Kesariya", artist: "Arijit Singh", expected_secs: 268 },
    CorpusTrack { title: "Tum Hi Ho", artist: "Arijit Singh", expected_secs: 262 },
    CorpusTrack { title: "Chaiyya Chaiyya", artist: "Sukhwinder Singh", expected_secs: 416 },
    CorpusTrack { title: "Kun Faya Kun", artist: "A.R. Rahman", expected_secs: 470 },
    CorpusTrack { title: "Apna Bana Le", artist: "Arijit Singh", expected_secs: 261 },
    CorpusTrack { title: "Pasoori", artist: "Ali Sethi", expected_secs: 224 },
    CorpusTrack { title: "Raataan Lambiyan", artist: "Jubin Nautiyal", expected_secs: 230 },
    CorpusTrack { title: "Ghungroo", artist: "Arijit Singh", expected_secs: 302 },
    CorpusTrack { title: "Kal Ho Naa Ho", artist: "Sonu Nigam", expected_secs: 321 },
    CorpusTrack { title: "Tera Ban Jaunga", artist: "Akhil Sachdeva", expected_secs: 236 },
    // 10 Global tracks
    CorpusTrack { title: "Blinding Lights", artist: "The Weeknd", expected_secs: 200 },
    CorpusTrack { title: "Shape of You", artist: "Ed Sheeran", expected_secs: 233 },
    CorpusTrack { title: "Bohemian Rhapsody", artist: "Queen", expected_secs: 354 },
    CorpusTrack { title: "Starboy", artist: "The Weeknd", expected_secs: 230 },
    CorpusTrack { title: "As It Was", artist: "Harry Styles", expected_secs: 167 },
    CorpusTrack { title: "Levitating", artist: "Dua Lipa", expected_secs: 203 },
    CorpusTrack { title: "Believer", artist: "Imagine Dragons", expected_secs: 204 },
    CorpusTrack { title: "Hotel California", artist: "Eagles", expected_secs: 391 },
    CorpusTrack { title: "Cruel Summer", artist: "Taylor Swift", expected_secs: 178 },
    CorpusTrack { title: "Someone Like You", artist: "Adele", expected_secs: 285 },
];

fn decrypt_media_url(enc: &str) -> Result<String, String> {
    let mut buf = B64.decode(enc.trim()).map_err(|e| format!("b64: {e}"))?;
    let dec = DesEcbDec::new_from_slice(SAAVN_DES_KEY)
        .map_err(|e| format!("key: {e}"))?
        .decrypt_padded_mut::<Pkcs7>(&mut buf)
        .map_err(|e| format!("des: {e}"))?;
    String::from_utf8(dec.to_vec()).map_err(|e| format!("utf8: {e}"))
}

fn norm(s: &str) -> String {
    s.to_lowercase()
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .chars()
        .map(|c| if c.is_alphanumeric() || c.is_whitespace() { c } else { ' ' })
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let client = Client::builder()
        .user_agent("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/125.0.0.0 Safari/537.36")
        .build()?;

    let mut found_count = 0usize;
    let mut match_count = 0usize;
    let mut ok_320_count = 0usize;
    let mut ttfas = Vec::new();

    println!("| # | Query | Found | Match | 320kbps? | Stream HTTP | Content-Type | Expiry/Cache | TTFA (ms) |");
    println!("|---|---|---|---|---|---|---|---|---|");

    for (idx, t) in CORPUS.iter().enumerate() {
        let query = format!("{} {}", t.title, t.artist);
        let t0 = Instant::now();
        let resp = client
            .get("https://www.jiosaavn.com/api.php")
            .query(&[
                ("__call", "search.getResults"),
                ("_format", "json"),
                ("_marker", "0"),
                ("api_version", "4"),
                ("ctx", "web6dot0"),
                ("n", "5"),
                ("p", "1"),
                ("q", &query),
            ])
            .send()
            .await;

        let Ok(r) = resp else {
            println!("| {} | {} | ERR | - | - | - | - | - | - |", idx + 1, query);
            continue;
        };

        let parsed: SearchResponse = match r.json().await {
            Ok(p) => p,
            Err(e) => {
                println!("| {} | {} | JSON_ERR({}) | - | - | - | - | - | - |", idx + 1, query, e);
                continue;
            }
        };

        let Some(first) = parsed.results.first() else {
            println!("| {} | {} | NO | - | - | - | - | - | - |", idx + 1, query);
            continue;
        };
        found_count += 1;

        let r_title = first.title.as_deref().unwrap_or("");
        let r_artists: Vec<&str> = first
            .more_info
            .as_ref()
            .and_then(|m| m.artistMap.as_ref())
            .map(|am| am.primary_artists.iter().filter_map(|a| a.name.as_deref()).collect())
            .unwrap_or_default();
        let r_dur: u64 = first
            .more_info
            .as_ref()
            .and_then(|m| m.duration.as_deref())
            .and_then(|d| d.parse().ok())
            .unwrap_or(0);

        let title_ok = norm(r_title).contains(&norm(t.title)) || norm(t.title).contains(&norm(r_title));
        let artist_ok = r_artists.iter().any(|a| norm(a).contains(&norm(t.artist)) || norm(t.artist).contains(&norm(a)))
            || norm(first.subtitle.as_deref().unwrap_or("")).contains(&norm(t.artist));
        let dur_ok = r_dur.abs_diff(t.expected_secs) <= 5;
        let is_match = title_ok && artist_ok && dur_ok;
        if is_match {
            match_count += 1;
        }

        let is_320 = first
            .more_info
            .as_ref()
            .and_then(|m| m.is_320kbps.as_deref())
            .unwrap_or("false");

        let enc = first
            .more_info
            .as_ref()
            .and_then(|m| m.encrypted_media_url.as_deref())
            .unwrap_or("");

        let mut stream_status = String::from("NO_ENC");
        let mut content_type = String::from("-");
        let mut cache_hdr = String::from("-");
        let mut ttfa_ms = 0u128;

        if !enc.is_empty() {
            if let Ok(base_url) = decrypt_media_url(enc) {
                let url_320 = base_url.replace("_96.mp4", "_320.mp4").replace("_160.mp4", "_320.mp4");
                if idx == 0 && std::env::var("PRINT_FIRST_URL").is_ok() {
                    println!("{url_320}");
                    return Ok(());
                }
                match client
                    .get(&url_320)
                    .header("Range", "bytes=0-65535")
                    .send()
                    .await
                {
                    Ok(sr) => {
                        let code = sr.status().as_u16();
                        content_type = sr
                            .headers()
                            .get("content-type")
                            .and_then(|v| v.to_str().ok())
                            .unwrap_or("-")
                            .to_string();
                        cache_hdr = sr
                            .headers()
                            .get("cache-control")
                            .and_then(|v| v.to_str().ok())
                            .unwrap_or("-")
                            .to_string();
                        let _ = sr.bytes().await;
                        ttfa_ms = t0.elapsed().as_millis();
                        ttfas.push(ttfa_ms);
                        stream_status = format!("{code}");
                        if code == 200 || code == 206 {
                            ok_320_count += 1;
                        }
                    }
                    Err(e) => {
                        stream_status = format!("ERR:{e}");
                    }
                }
            }
        }

        println!(
            "| {} | {} | YES | {} (dur {}s/{}s) | {} | {} | {} | {} | {} |",
            idx + 1,
            query,
            if is_match { "YES" } else { "NO" },
            r_dur,
            t.expected_secs,
            is_320,
            stream_status,
            content_type,
            cache_hdr,
            ttfa_ms
        );
    }

    ttfas.sort_unstable();
    let median_ttfa = ttfas.get(ttfas.len() / 2).copied().unwrap_or(0);
    println!("\nSummary: found={found_count}/20, confident_match={match_count}/20, 320_http_ok={ok_320_count}/20, median_ttfa_ms={median_ttfa}");
    Ok(())
}
