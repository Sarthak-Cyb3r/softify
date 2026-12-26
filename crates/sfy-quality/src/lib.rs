//! Pure, deterministic stream selection policy (`PLAN.md` Section 5).
//!
//! Ranks `StreamCandidate`s by quality tier rather than raw kbps:
//! 1. Lossless (FLAC / ALAC / PCM), if offered.
//! 2. 320 kbps MP3 / AAC.
//! 3. Highest remaining using the documented codec-efficiency table below.
//! 4. Lower-quality fallback only when needed.

use sfy_domain::{BitrateSource, Codec, QualityPreference, StreamCandidate};

/// Documented codec-efficiency table (`PLAN.md` Section 5).
/// Maps a codec + nominal kbps to an equivalent perceptual AAC-kbps score.
/// Example: Opus ~160 kbps ≈ AAC ~256 kbps (efficiency factor 1.6x).
pub fn perceptual_equivalent_kbps(codec: Codec, kbps: u32) -> u32 {
    let multiplier_num = match codec {
        Codec::Flac | Codec::Alac | Codec::Pcm => return 10_000 + kbps,
        Codec::Opus => 160,   // 1.60x
        Codec::Vorbis => 125, // 1.25x
        Codec::Aac => 100,    // 1.00x
        Codec::Mp3 => 85,     // 0.85x
        Codec::Unknown => 70, // conservative unknown penalty
    };
    (kbps * multiplier_num) / 100
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
enum QualityTier {
    FallbackUnknown = 0,
    Lossy = 1,
    High320 = 2,
    Lossless = 3,
}

fn is_lossless(c: &StreamCandidate) -> bool {
    matches!(c.codec, Codec::Flac | Codec::Alac | Codec::Pcm)
}

fn is_320_standard(c: &StreamCandidate) -> bool {
    matches!(c.codec, Codec::Aac | Codec::Mp3) && c.bitrate_kbps == Some(320)
}

fn candidate_tier(c: &StreamCandidate) -> QualityTier {
    if is_lossless(c) {
        QualityTier::Lossless
    } else if is_320_standard(c) {
        QualityTier::High320
    } else if c.bitrate_kbps.is_some() {
        QualityTier::Lossy
    } else {
        QualityTier::FallbackUnknown
    }
}

fn effective_kbps(c: &StreamCandidate) -> u32 {
    match c.bitrate_kbps {
        Some(kbps) => perceptual_equivalent_kbps(c.codec, kbps),
        None => 0,
    }
}

fn source_confidence_rank(src: BitrateSource) -> u8 {
    match src {
        BitrateSource::Measured => 3,
        BitrateSource::Declared => 2,
        BitrateSource::Unknown => 1,
    }
}

/// Rank all candidates in descending preference order for the given `QualityPreference`.
/// Returns indices or cloned candidates sorted best-first; never mutates or fabricates bitrate attributes.
pub fn rank_candidates(
    candidates: &[StreamCandidate],
    pref: QualityPreference,
) -> Vec<StreamCandidate> {
    let mut ranked = candidates.to_vec();
    ranked.sort_by(|a, b| compare_candidates(a, b, pref).reverse());
    ranked
}

/// Select the best single `StreamCandidate`, if any.
pub fn select_best(
    candidates: &[StreamCandidate],
    pref: QualityPreference,
) -> Option<StreamCandidate> {
    rank_candidates(candidates, pref).into_iter().next()
}

fn compare_candidates(
    a: &StreamCandidate,
    b: &StreamCandidate,
    pref: QualityPreference,
) -> std::cmp::Ordering {
    match pref {
        QualityPreference::MaxQuality => {
            let ta = candidate_tier(a);
            let tb = candidate_tier(b);
            ta.cmp(&tb)
                .then_with(|| effective_kbps(a).cmp(&effective_kbps(b)))
                .then_with(|| {
                    source_confidence_rank(a.bitrate_source)
                        .cmp(&source_confidence_rank(b.bitrate_source))
                })
        }
        QualityPreference::Prefer320 => {
            // 320 kbps MP3/AAC is preferred over heavier lossless if both exist,
            // otherwise lossless > remaining perceptual > fallback.
            let rank = |c: &StreamCandidate| -> u8 {
                if is_320_standard(c) {
                    4
                } else if is_lossless(c) {
                    3
                } else if c.bitrate_kbps.is_some() {
                    2
                } else {
                    1
                }
            };
            rank(a)
                .cmp(&rank(b))
                .then_with(|| effective_kbps(a).cmp(&effective_kbps(b)))
                .then_with(|| {
                    source_confidence_rank(a.bitrate_source)
                        .cmp(&source_confidence_rank(b.bitrate_source))
                })
        }
        QualityPreference::DataSaver => {
            // Prefer lowest known bitrate >= 96 kbps (or lowest non-zero bitrate),
            // keeping Opus efficiency advantage at equal low bitrates.
            let saver_score = |c: &StreamCandidate| -> (u8, i64, u32) {
                match c.bitrate_kbps {
                    Some(kbps) if kbps >= 96 => (3, -(kbps as i64), effective_kbps(c)),
                    Some(kbps) => (2, kbps as i64, effective_kbps(c)),
                    None => (1, 0, 0),
                }
            };
            saver_score(a).cmp(&saver_score(b))
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use sfy_domain::Container;

    fn cand(
        codec: Codec,
        container: Container,
        kbps: Option<u32>,
        src: BitrateSource,
    ) -> StreamCandidate {
        StreamCandidate {
            url: format!("https://example.invalid/{codec:?}_{kbps:?}"),
            expires_at_unix: None,
            codec,
            container,
            bitrate_kbps: kbps,
            bitrate_source: src,
            sample_rate_hz: Some(44_100),
            bit_depth: None,
            headers: vec![],
            needs_refresh: false,
        }
    }

    #[test]
    fn max_quality_prefers_lossless_then_320_then_opus_efficiency() {
        let items = vec![
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(160),
                BitrateSource::Declared,
            ),
            cand(
                Codec::Opus,
                Container::Webm,
                Some(160),
                BitrateSource::Declared,
            ), // equiv 256
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(192),
                BitrateSource::Declared,
            ), // equiv 192
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(320),
                BitrateSource::Declared,
            ),
            cand(
                Codec::Flac,
                Container::Flac,
                Some(950),
                BitrateSource::Measured,
            ),
        ];

        let ranked = rank_candidates(&items, QualityPreference::MaxQuality);
        assert_eq!(ranked[0].codec, Codec::Flac);
        assert_eq!(ranked[1].bitrate_kbps, Some(320));
        assert_eq!(ranked[2].codec, Codec::Opus);
        assert_eq!(ranked[3].bitrate_kbps, Some(192));
        assert_eq!(ranked[4].bitrate_kbps, Some(160));
    }

    #[test]
    fn prefer_320_picks_320_aac_over_all_lower_tiers() {
        let items = vec![
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(96),
                BitrateSource::Declared,
            ),
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(160),
                BitrateSource::Declared,
            ),
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(320),
                BitrateSource::Declared,
            ),
        ];
        let best = select_best(&items, QualityPreference::Prefer320).unwrap();
        assert_eq!(best.bitrate_kbps, Some(320));
        assert_eq!(best.codec, Codec::Aac);
    }

    #[test]
    fn data_saver_prefers_compact_96_kbps_stream() {
        let items = vec![
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(320),
                BitrateSource::Declared,
            ),
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(160),
                BitrateSource::Declared,
            ),
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(96),
                BitrateSource::Declared,
            ),
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(48),
                BitrateSource::Declared,
            ),
        ];
        let best = select_best(&items, QualityPreference::DataSaver).unwrap();
        assert_eq!(best.bitrate_kbps, Some(96));
    }

    #[test]
    fn opus_160_beats_aac_192_in_perceptual_tier() {
        let items = vec![
            cand(
                Codec::Aac,
                Container::Mp4,
                Some(192),
                BitrateSource::Declared,
            ),
            cand(
                Codec::Opus,
                Container::Webm,
                Some(160),
                BitrateSource::Declared,
            ),
        ];
        let best = select_best(&items, QualityPreference::MaxQuality).unwrap();
        assert_eq!(best.codec, Codec::Opus);
    }

    #[test]
    fn does_not_fabricate_bitrate_when_unknown() {
        let items = vec![cand(
            Codec::Unknown,
            Container::Unknown,
            None,
            BitrateSource::Unknown,
        )];
        let best = select_best(&items, QualityPreference::MaxQuality).unwrap();
        assert_eq!(best.bitrate_kbps, None);
        assert_eq!(best.bitrate_source, BitrateSource::Unknown);
    }
}
