use sfy_prov_saavn::{decode_html_entities, map_song, upgrade_artwork, SongItem};

#[test]
fn decode_html_entities_cleans_jiosaavn_titles_and_artists() {
    assert_eq!(
        decode_html_entities("Love &amp; War &quot;Remix&quot; &#039;26"),
        "Love & War \"Remix\" '26"
    );
}

#[test]
fn map_song_handles_missing_and_html_encoded_fields() {
    let raw = r#"{
        "id": "abc123",
        "title": "Suno Na &amp; Suno Na",
        "subtitle": "Abhijeet",
        "image": "https://c.saavncdn.com/123/art-150x150.jpg",
        "explicit_content": "0",
        "more_info": {
            "album_id": "alb1",
            "album": "Chalte &quot;Chalte&quot;",
            "duration": "324",
            "320kbps": "true",
            "artistMap": {
                "primary_artists": [{"id": "a1", "name": "Abhijeet &amp; Friends"}]
            }
        }
    }"#;
    let item: SongItem = serde_json::from_str(raw).expect("valid SongItem");
    let meta = map_song(&item).expect("mapped TrackMeta");
    assert_eq!(meta.title, "Suno Na & Suno Na");
    assert_eq!(meta.album.as_deref(), Some("Chalte \"Chalte\""));
    assert_eq!(meta.duration_ms, Some(324_000));
    assert_eq!(meta.artists[0].name, "Abhijeet & Friends");
    assert!(upgrade_artwork(Some("https://c.saavncdn.com/123/art-150x150.jpg"))
        .unwrap()
        .contains("500x500"));
}

#[test]
fn map_song_rejects_missing_id_or_title() {
    let missing_id: SongItem = serde_json::from_str(r#"{"title":"Orphan"}"#).unwrap();
    assert!(map_song(&missing_id).is_none());

    let missing_title: SongItem = serde_json::from_str(r#"{"id":"x1"}"#).unwrap();
    assert!(map_song(&missing_title).is_none());
}
