use async_trait::async_trait;
use sfy_domain::{
    ArtistRef, PlaylistId, ProviderId, ProviderTrackId, StoreError, TrackId, TrackMeta,
};
use sfy_lyrics::{
    score_candidate, LyricsCandidate, LyricsError, LyricsService, LyricsSource,
};
use sfy_ports::{CachedLyrics, PlaylistSummary, SavedPlaybackState, Store};
use std::collections::HashMap;
use std::sync::{Arc, Mutex};

fn prince_tere_liye() -> TrackMeta {
    TrackMeta {
        provider: ProviderId("jiosaavn".into()),
        provider_track_id: ProviderTrackId("prince_tere_liye".into()),
        title: "Tere Liye".into(),
        artists: vec![
            ArtistRef {
                id: None,
                name: "Sachin Gupta".into(),
            },
            ArtistRef {
                id: None,
                name: "Atif Aslam".into(),
            },
            ArtistRef {
                id: None,
                name: "Shreya Ghoshal".into(),
            },
        ],
        album: Some("Prince".into()),
        album_id: None,
        duration_ms: Some(279_826),
        artwork_url: None,
        explicit: false,
        isrc: None,
    }
}

struct StubLyricsSource {
    id: &'static str,
    result: Option<LyricsCandidate>,
}

#[async_trait]
impl LyricsSource for StubLyricsSource {
    fn id(&self) -> &'static str {
        self.id
    }
    async fn fetch(&self, _meta: &TrackMeta) -> Result<Option<LyricsCandidate>, LyricsError> {
        Ok(self.result.clone())
    }
}

struct MemoryLyricsStore {
    map: Mutex<HashMap<String, CachedLyrics>>,
}

impl Store for MemoryLyricsStore {
    fn schema_version(&self) -> Result<u32, StoreError> { Ok(1) }
    fn save_track(&self, _canonical_id: &TrackId, _meta: &TrackMeta) -> Result<(), StoreError> { Ok(()) }
    fn search_tracks(&self, _query: &str, _limit: u32) -> Result<Vec<(TrackId, TrackMeta)>, StoreError> { Ok(vec![]) }
    fn create_playlist(&self, _id: &PlaylistId, _name: &str) -> Result<(), StoreError> { Ok(()) }
    fn list_playlists(&self) -> Result<Vec<PlaylistSummary>, StoreError> { Ok(vec![]) }
    fn add_to_playlist(&self, _playlist_id: &PlaylistId, _track_id: &TrackId) -> Result<(), StoreError> { Ok(()) }
    fn list_playlist_tracks(&self, _playlist_id: &PlaylistId) -> Result<Vec<TrackId>, StoreError> { Ok(vec![]) }
    fn list_playlist_track_metas(&self, _playlist_id: &PlaylistId) -> Result<Vec<TrackMeta>, StoreError> { Ok(vec![]) }
    fn set_favorite(&self, _track_id: &TrackId, _meta: &TrackMeta, _liked: bool) -> Result<(), StoreError> { Ok(()) }
    fn is_favorite(&self, _track_id: &TrackId) -> Result<bool, StoreError> { Ok(false) }
    fn list_favorites(&self, _limit: u32) -> Result<Vec<TrackMeta>, StoreError> { Ok(vec![]) }
    fn record_history(&self, _track_id: &TrackId, _meta: &TrackMeta) -> Result<(), StoreError> { Ok(()) }
    fn list_history(&self, _limit: u32) -> Result<Vec<TrackMeta>, StoreError> { Ok(vec![]) }
    fn save_playback_state(&self, _state: &SavedPlaybackState) -> Result<(), StoreError> { Ok(()) }
    fn load_playback_state(&self) -> Result<SavedPlaybackState, StoreError> {
        Ok(SavedPlaybackState {
            queue: vec![],
            current_index: None,
            position_ms: 0,
            repeat_mode: "off".into(),
            shuffle: false,
        })
    }
    fn get_setting(&self, _key: &str) -> Result<Option<String>, StoreError> { Ok(None) }
    fn set_setting(&self, _key: &str, _value: &str) -> Result<(), StoreError> { Ok(()) }
    fn get_lyrics(&self, track_id: &TrackId) -> Result<Option<CachedLyrics>, StoreError> {
        Ok(self.map.lock().unwrap().get(&track_id.0).cloned())
    }
    fn save_lyrics(&self, entry: &CachedLyrics) -> Result<(), StoreError> {
        self.map
            .lock()
            .unwrap()
            .insert(entry.track_id.0.clone(), entry.clone());
        Ok(())
    }
}

#[test]
fn score_candidate_matches_lead_singer_even_when_composer_is_first() {
    let meta = prince_tere_liye();
    let prince_cand = LyricsCandidate {
        source: "lrclib".into(),
        track_name: "Tere Liye".into(),
        artist_name: "Atif Aslam".into(),
        album_name: Some("Prince".into()),
        duration_secs: Some(280.0),
        synced_lrc: Some("[00:10.00]O tere liye\n[04:30.00]End".into()),
        plain_lyrics: None,
        ttml: None,
    };
    let veer_zaara_cand = LyricsCandidate {
        source: "lrclib".into(),
        track_name: "Tere Liye".into(),
        artist_name: "Lata Mangeshkar".into(),
        album_name: Some("Veer-Zaara".into()),
        duration_secs: Some(331.0),
        synced_lrc: Some("[00:10.00]Tere liye hum hain jiye\n[05:25.00]End".into()),
        plain_lyrics: None,
        ttml: None,
    };
    assert!(
        score_candidate(&meta, &prince_cand) > score_candidate(&meta, &veer_zaara_cand) + 60,
        "Prince/Atif Aslam candidate must decisively outscore Veer-Zaara"
    );
}

#[tokio::test]
async fn fetch_for_track_rejects_mismatched_duration_synced_lyrics() {
    let svc = LyricsService::new(vec![
        Arc::new(StubLyricsSource {
            id: "bad_veer_zaara",
            result: Some(LyricsCandidate {
                source: "bad".into(),
                track_name: "Tere Liye".into(),
                artist_name: "Lata Mangeshkar".into(),
                album_name: Some("Veer-Zaara".into()),
                duration_secs: Some(331.0),
                synced_lrc: Some("[00:05.00]Tere liye hum hain jiye\n[05:35.00]End".into()),
                plain_lyrics: None,
                ttml: None,
            }),
        }),
        Arc::new(StubLyricsSource {
            id: "good_prince",
            result: Some(LyricsCandidate {
                source: "good".into(),
                track_name: "Tere Liye".into(),
                artist_name: "Atif Aslam".into(),
                album_name: Some("Prince".into()),
                duration_secs: Some(280.0),
                synced_lrc: Some("[00:08.00]Jiya jaaye na\n[04:32.00]Tere liye".into()),
                plain_lyrics: None,
                ttml: None,
            }),
        }),
    ]);

    let doc = svc
        .fetch_for_track(&prince_tere_liye())
        .await
        .expect("must return good doc");
    assert_eq!(doc.source, "good");
}

#[tokio::test]
async fn get_or_fetch_upgrades_plain_only_cache_to_synced() {
    let store = MemoryLyricsStore {
        map: Mutex::new(HashMap::new()),
    };
    let tid = TrackId("jiosaavn:prince_tere_liye".into());
    store
        .save_lyrics(&CachedLyrics {
            track_id: tid.clone(),
            source: "saavn".into(),
            synced_lrc: None,
            plain_text: Some("old plain lyrics".into()),
            offset_ms: 0,
            user_corrected: false,
        })
        .unwrap();

    let svc = LyricsService::new(vec![Arc::new(StubLyricsSource {
        id: "lrclib",
        result: Some(LyricsCandidate {
            source: "lrclib".into(),
            track_name: "Tere Liye".into(),
            artist_name: "Atif Aslam".into(),
            album_name: Some("Prince".into()),
            duration_secs: Some(280.0),
            synced_lrc: Some("[00:12.00]Synced line\n[04:20.00]Outro".into()),
            plain_lyrics: None,
            ttml: None,
        }),
    })]);

    let doc = svc
        .get_or_fetch(&store, &tid, &prince_tere_liye())
        .await
        .expect("must return upgraded lyrics");
    assert!(doc.is_synced(), "plain-only cache must upgrade to synced lyrics");
    assert_eq!(doc.source, "lrclib");
}
