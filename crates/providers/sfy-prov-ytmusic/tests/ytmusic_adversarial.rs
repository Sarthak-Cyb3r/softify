use serde_json::json;
use sfy_domain::ProviderError;
use sfy_prov_ytmusic::{parse_next_radio, parse_player_response};

#[test]
fn parse_player_response_returns_blocked_on_login_required() {
    let payload = json!({
        "playabilityStatus": {
            "status": "LOGIN_REQUIRED",
            "reason": "Sign in to confirm you're not a bot"
        }
    });
    assert!(matches!(
        parse_player_response(&payload),
        Err(ProviderError::Blocked)
    ));
}

#[test]
fn parse_player_response_extracts_audio_streams_only() {
    let payload = json!({
        "playabilityStatus": { "status": "OK" },
        "streamingData": {
            "adaptiveFormats": [
                {
                    "itag": 137,
                    "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                    "url": "https://example.com/video.mp4",
                    "bitrate": 2500000
                },
                {
                    "itag": 140,
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "url": "https://example.com/audio.m4a?expire=1999999999",
                    "bitrate": 131000,
                    "audioSampleRate": "44100"
                }
            ]
        }
    });

    let streams = parse_player_response(&payload).expect("should extract audio stream");
    assert_eq!(streams.len(), 1);
    assert_eq!(streams[0].bitrate_kbps, Some(131));
    assert_eq!(streams[0].sample_rate_hz, Some(44100));
    assert_eq!(streams[0].expires_at_unix, Some(1999999999));
}

#[test]
fn parse_next_radio_excludes_seed_video() {
    let payload = json!({
        "contents": {
            "singleColumnMusicWatchNextResultsRenderer": {
                "tabbedRenderer": {
                    "watchNextTabbedResultsRenderer": {
                        "tabs": [{
                            "tabRenderer": {
                                "content": {
                                    "musicQueueRenderer": {
                                        "content": {
                                            "playlistPanelRenderer": {
                                                "contents": [
                                                    {
                                                        "playlistPanelVideoRenderer": {
                                                            "videoId": "SEED1234567",
                                                            "title": { "runs": [{ "text": "Jeena Jeena" }] },
                                                            "longBylineText": { "runs": [{ "text": "Atif Aslam" }] },
                                                            "lengthText": { "runs": [{ "text": "3:49" }] }
                                                        }
                                                    },
                                                    {
                                                        "playlistPanelVideoRenderer": {
                                                            "videoId": "NEXT1234567",
                                                            "title": { "runs": [{ "text": "Tera Hone Laga Hoon" }] },
                                                            "longBylineText": { "runs": [{ "text": "Atif Aslam" }] },
                                                            "lengthText": { "runs": [{ "text": "4:59" }] }
                                                        }
                                                    }
                                                ]
                                            }
                                        }
                                    }
                                }
                            }
                        }]
                    }
                }
            }
        }
    });

    let radio = parse_next_radio(&payload, "SEED1234567");
    assert_eq!(radio.len(), 1);
    assert_eq!(radio[0].provider_track_id.0, "NEXT1234567");
}
