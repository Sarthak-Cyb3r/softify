use sfy_domain::client_health::AdaptiveClientHealth;
use sfy_domain::matcher::{core_title, fold_text, score_track_match};

#[test]
fn rejects_jeena_jeena_remixes_and_wrong_singers() {
    let remix_score = score_track_match(
        "Jeena Jeena",
        "Sachin-Jigar, Atif Aslam",
        228_969,
        "Badlapur",
        "",
        "Jeena Jeena (Bannet Dosanjh Remix)",
        "Sachin-Jigar, Bannet Dosanjh",
        229_000,
        "Jeena Jeena (Bannet Dosanjh Remix)",
        "",
    );
    assert!(
        remix_score < 0.62,
        "remix should be rejected, got {remix_score}"
    );

    let dj_score = score_track_match(
        "Jeena Jeena",
        "Sachin-Jigar, Atif Aslam",
        228_969,
        "Badlapur",
        "",
        "Jeena Jeena (DJ Aqeel Remix)",
        "Sachin-Jigar, DJ Aqeel",
        228_000,
        "DJ Aqeel Remixes",
        "",
    );
    assert!(dj_score < 0.62, "DJ remix should be rejected, got {dj_score}");
}

#[test]
fn rejects_tere_liye_prince_vs_veer_zaara_collision() {
    let collision = score_track_match(
        "Tere Liye",
        "Sachin Gupta, Atif Aslam, Shreya Ghoshal",
        279_826,
        "Prince",
        "",
        "Tere Liye",
        "Lata Mangeshkar, Roop Kumar Rathod",
        331_000,
        "Veer-Zaara",
        "",
    );
    assert!(
        collision < 0.50,
        "Prince vs Veer-Zaara must never match, got {collision}"
    );
}

#[test]
fn rejects_chhod_diya_wrong_movie_and_slowed_kahani_suno() {
    let chhod_diya = score_track_match(
        "Chhod Diya",
        "Shad Saif, Rajan Jadhav",
        215_000,
        "Chhod Diya",
        "",
        "Chhod Diya",
        "Arijit Singh",
        319_000,
        "Baazaar",
        "",
    );
    assert!(
        chhod_diya < 0.50,
        "Shad Saif vs Arijit Singh Chhod Diya must fail, got {chhod_diya}"
    );

    let slowed = score_track_match(
        "Kahani Suno 2.0",
        "Kaiffi Khalil",
        155_846,
        "Kahani Suno 2.0",
        "",
        "Kahani Suno 2.0 (feat. Kaifi Khalil) (Slowed and Reverbed)",
        "Arian opu",
        202_000,
        "Slowed and Reverbed",
        "",
    );
    assert!(
        slowed < 0.62,
        "slowed/reverbed cover must fail, got {slowed}"
    );
}

#[test]
fn accepts_original_track_with_minor_punctuation_and_diacritics() {
    let s = score_track_match(
        "Jeena Jeena",
        "Sachin-Jigar, Atif Aslam",
        228_969,
        "Badlapur (Original Motion Picture Soundtrack)",
        "",
        "Jeena Jeena",
        "Sachin-Jigar & Atif Aslam",
        229_000,
        "Badlapur",
        "",
    );
    assert!(
        s >= 0.78,
        "exact original release must score high, got {s}"
    );

    assert_eq!(fold_text("Café\u{00A0}—\u{2019}s"), "cafe -'s");
    assert_eq!(core_title("Song Name (Official Video)"), "song name");
}

#[test]
fn adaptive_client_health_demotes_login_required_clients() {
    let h = AdaptiveClientHealth::new();
    h.record_failure("VISIONOS", true);
    h.record_failure("ANDROID_VR", true);
    h.record_success("ANDROID", 180);
    h.record_success("IOS", 210);

    let order = h.order_clients(&[
        "VISIONOS".into(),
        "ANDROID_VR".into(),
        "ANDROID".into(),
        "IOS".into(),
    ]);
    assert_eq!(order[0], "ANDROID");
    assert_eq!(order[1], "IOS");
}
