use sfy_app::recommend::{RecommendationEngine, SessionFeedback};
use sfy_domain::{ArtistRef, ProviderId, ProviderTrackId, TrackMeta};

fn mk_track(id: &str, title: &str, artist: &str, dur_ms: u64) -> TrackMeta {
    TrackMeta {
        provider: ProviderId("jiosaavn".into()),
        provider_track_id: ProviderTrackId(id.into()),
        title: title.into(),
        artists: vec![ArtistRef {
            id: None,
            name: artist.into(),
        }],
        album: Some("Test Album".into()),
        album_id: None,
        duration_ms: Some(dur_ms),
        artwork_url: None,
        explicit: false,
        isrc: None,
    }
}

#[test]
fn autoplay_never_repeats_seed_or_existing_queue_tracks() {
    let seed = mk_track("1", "Jeena Jeena", "Atif Aslam", 229_000);
    let in_queue = mk_track("2", "Tere Sang Yaara", "Atif Aslam", 290_000);
    let dup_seed = mk_track("999", "Jeena Jeena", "Atif Aslam", 229_000);
    let fresh1 = mk_track("3", "Pehli Dafa", "Atif Aslam", 250_000);
    let fresh2 = mk_track("4", "Tu Jaane Na", "Atif Aslam", 340_000);

    let ranked = RecommendationEngine::score_and_rerank(
        &seed,
        &[],
        &[],
        &[seed.clone(), in_queue.clone()],
        vec![
            (0, dup_seed),
            (0, in_queue),
            (0, fresh1.clone()),
            (1, fresh2.clone()),
        ],
    );

    let ids: Vec<&str> = ranked.iter().map(|t| t.provider_track_id.0.as_str()).collect();
    assert!(!ids.contains(&"1"));
    assert!(!ids.contains(&"2"));
    assert!(!ids.contains(&"999"));
    assert!(ids.contains(&"3"));
    assert!(ids.contains(&"4"));
}

#[test]
fn autoplay_penalizes_remixes_lofi_and_skipped_artists() {
    let seed = mk_track("1", "Kesariya", "Arijit Singh", 268_000);
    let remix = mk_track("2", "Kesariya (Slowed Lofi Remix)", "DJ Random", 260_000);
    let skipped = mk_track("3", "Boring Track", "Skipped Artist", 265_000);
    let good = mk_track("4", "Apna Bana Le", "Arijit Singh", 261_000);

    let mut feedback = SessionFeedback::default();
    feedback.record_skip(&skipped);
    feedback.record_skip(&skipped);

    let ranked = RecommendationEngine::score_and_rerank_with_feedback(
        &seed,
        &[],
        &[],
        &[seed.clone()],
        &feedback,
        vec![
            (true, 0, good),
            (false, 0, remix),
            (false, 0, skipped),
        ],
    );

    assert_eq!(ranked.first().unwrap().provider_track_id.0, "4");
}
