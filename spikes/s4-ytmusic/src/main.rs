use reqwest::Client;
use serde_json::{json, Value};
use std::time::Instant;

struct CorpusTrack {
    title: &'static str,
    artist: &'static str,
}

const CORPUS: &[CorpusTrack] = &[
    CorpusTrack { title: "Kesariya", artist: "Arijit Singh" },
    CorpusTrack { title: "Tum Hi Ho", artist: "Arijit Singh" },
    CorpusTrack { title: "Chaiyya Chaiyya", artist: "Sukhwinder Singh" },
    CorpusTrack { title: "Kun Faya Kun", artist: "A.R. Rahman" },
    CorpusTrack { title: "Apna Bana Le", artist: "Arijit Singh" },
    CorpusTrack { title: "Pasoori", artist: "Ali Sethi" },
    CorpusTrack { title: "Raataan Lambiyan", artist: "Jubin Nautiyal" },
    CorpusTrack { title: "Ghungroo", artist: "Arijit Singh" },
    CorpusTrack { title: "Kal Ho Naa Ho", artist: "Sonu Nigam" },
    CorpusTrack { title: "Tera Ban Jaunga", artist: "Akhil Sachdeva" },
    CorpusTrack { title: "Blinding Lights", artist: "The Weeknd" },
    CorpusTrack { title: "Shape of You", artist: "Ed Sheeran" },
    CorpusTrack { title: "Bohemian Rhapsody", artist: "Queen" },
    CorpusTrack { title: "Starboy", artist: "The Weeknd" },
    CorpusTrack { title: "As It Was", artist: "Harry Styles" },
    CorpusTrack { title: "Levitating", artist: "Dua Lipa" },
    CorpusTrack { title: "Believer", artist: "Imagine Dragons" },
    CorpusTrack { title: "Hotel California", artist: "Eagles" },
    CorpusTrack { title: "Cruel Summer", artist: "Taylor Swift" },
    CorpusTrack { title: "Someone Like You", artist: "Adele" },
];

fn find_first_video_id(v: &Value) -> Option<(String, String)> {
    // Walk JSON recursively for musicResponsiveListItemRenderer with watchEndpoint.videoId
    match v {
        Value::Object(map) => {
            if let Some(renderer) = map.get("musicResponsiveListItemRenderer") {
                let s = serde_json::to_string(renderer).ok()?;
                if let Some(vid) = extract_str_after(&s, "\"videoId\":\"") {
                    let title = renderer
                        .pointer("/flexColumns/0/musicResponsiveListItemFlexColumnRenderer/text/runs/0/text")
                        .and_then(|t| t.as_str())
                        .unwrap_or("")
                        .to_string();
                    return Some((vid, title));
                }
            }
            for val in map.values() {
                if let Some(found) = find_first_video_id(val) {
                    return Some(found);
                }
            }
            None
        }
        Value::Array(arr) => {
            for val in arr {
                if let Some(found) = find_first_video_id(val) {
                    return Some(found);
                }
            }
            None
        }
        _ => None,
    }
}

fn extract_str_after(haystack: &str, needle: &str) -> Option<String> {
    let idx = haystack.find(needle)?;
    let rest = &haystack[idx + needle.len()..];
    let end = rest.find('"')?;
    Some(rest[..end].to_string())
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let client = Client::builder()
        .user_agent("com.google.android.apps.youtube.music/6.42.52 (Linux; U; Android 13) gzip")
        .build()?;

    let mut found = 0usize;
    let mut direct_url_ok = 0usize;
    let mut cipher_only = 0usize;
    let mut ttfas = Vec::new();

    println!("| # | Query | VideoID | Title | Best Audio Format | Direct URL? | Stream HTTP | TTFA (ms) |");
    println!("|---|---|---|---|---|---|---|---|");

    for (idx, t) in CORPUS.iter().enumerate() {
        let query = format!("{} {}", t.title, t.artist);
        let t0 = Instant::now();

        let search_body = json!({
            "context": {
                "client": {
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20240610.01.00",
                    "hl": "en",
                    "gl": "IN"
                }
            },
            "query": query,
            "params": "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D"
        });

        let sr = client
            .post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .json(&search_body)
            .send()
            .await;

        let Ok(resp) = sr else {
            println!("| {} | {} | ERR | - | - | - | - | - |", idx + 1, query);
            continue;
        };
        let sv: Value = resp.json().await.unwrap_or(Value::Null);
        let Some((vid, r_title)) = find_first_video_id(&sv) else {
            println!("| {} | {} | NO | - | - | - | - | - |", idx + 1, query);
            continue;
        };
        found += 1;

        // Call player endpoint with IOS client to observe what public InnerTube returns
        let player_body = json!({
            "context": {
                "client": {
                    "clientName": "IOS",
                    "clientVersion": "19.29.1",
                    "deviceMake": "Apple",
                    "deviceModel": "iPhone16,2",
                    "hl": "en",
                    "gl": "IN"
                }
            },
            "videoId": vid,
            "contentCheckOk": true,
            "racyCheckOk": true
        });

        let pr = client
            .post("https://music.youtube.com/youtubei/v1/player?prettyPrint=false")
            .json(&player_body)
            .send()
            .await;

        let Ok(p_resp) = pr else {
            println!("| {} | {} | {} | {} | PLAYER_ERR | - | - | - |", idx + 1, query, vid, r_title);
            continue;
        };
        let pv: Value = p_resp.json().await.unwrap_or(Value::Null);
        let status = pv
            .pointer("/playabilityStatus/status")
            .and_then(|v| v.as_str())
            .unwrap_or("UNKNOWN");

        let adaptive = pv
            .pointer("/streamingData/adaptiveFormats")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();

        let mut best_audio: Option<&Value> = None;
        let mut best_bitrate = 0u64;
        for f in &adaptive {
            let mime = f.get("mimeType").and_then(|m| m.as_str()).unwrap_or("");
            if mime.starts_with("audio/") {
                let br = f.get("bitrate").and_then(|b| b.as_u64()).unwrap_or(0);
                if br >= best_bitrate {
                    best_bitrate = br;
                    best_audio = Some(f);
                }
            }
        }

        if let Some(af) = best_audio {
            let mime = af.get("mimeType").and_then(|v| v.as_str()).unwrap_or("?");
            let short_mime = mime.split(';').next().unwrap_or(mime);
            let kbps = best_bitrate / 1000;
            if let Some(url) = af.get("url").and_then(|v| v.as_str()) {
                let range_res = client
                    .get(url)
                    .header("Range", "bytes=0-65535")
                    .send()
                    .await;
                let http_code = match range_res {
                    Ok(rr) => {
                        let c = rr.status().as_u16();
                        let _ = rr.bytes().await;
                        if c == 200 || c == 206 {
                            direct_url_ok += 1;
                        }
                        format!("{c}")
                    }
                    Err(e) => format!("ERR:{e}"),
                };
                let ttfa = t0.elapsed().as_millis();
                ttfas.push(ttfa);
                println!(
                    "| {} | {} | {} | {} | {} ~{}kbps | YES | {} | {} |",
                    idx + 1, query, vid, r_title, short_mime, kbps, http_code, ttfa
                );
            } else {
                cipher_only += 1;
                println!(
                    "| {} | {} | {} | {} | {} ~{}kbps | CIPHER({}) | - | - |",
                    idx + 1, query, vid, r_title, short_mime, kbps, status
                );
            }
        } else {
            println!(
                "| {} | {} | {} | {} | NONE({}) | - | - | - |",
                idx + 1, query, vid, r_title, status
            );
        }
    }

    ttfas.sort_unstable();
    let median_ttfa = ttfas.get(ttfas.len() / 2).copied().unwrap_or(0);
    println!("\nSummary: found={found}/20, direct_url_http_ok={direct_url_ok}/20, cipher_only={cipher_only}, median_ttfa_ms={median_ttfa}");
    Ok(())
}
