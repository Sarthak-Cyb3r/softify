//! JioSaavn `MusicProvider` implementation (primary audio provider).
//! Isolated behind `sfy-ports::MusicProvider`; never selects streams internally.

use async_trait::async_trait;
use base64::{engine::general_purpose::STANDARD as B64, Engine as _};
use cipher::{block_padding::Pkcs7, BlockDecryptMut, KeyInit};
use des::Des;
use ecb::Decryptor;
use reqwest::Client;
use serde::Deserialize;
use sfy_domain::{
    AlbumMeta, ArtistMeta, ArtistRef, BitrateSource, Codec, Container, Cursor, Page,
    ProviderAlbumId, ProviderArtistId, ProviderCapabilities, ProviderError, ProviderId,
    ProviderPlaylistId, ProviderTrackId, SearchPage, SearchQuery, StreamCandidate, TrackMeta,
};
use sfy_ports::MusicProvider;

type DesEcbDec = Decryptor<Des>;
const SAAVN_DES_KEY: &[u8; 8] = b"38346591";
const DEFAULT_BASE_URL: &str = "https://www.jiosaavn.com/api.php";

pub struct SaavnProvider {
    client: Client,
    base_url: String,
}

impl Default for SaavnProvider {
    fn default() -> Self {
        Self::new()
    }
}

impl SaavnProvider {
    pub fn new() -> Self {
        let client = Client::builder()
            .user_agent(
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/125.0.0.0 Safari/537.36",
            )
            .build()
            .expect("reqwest client");
        Self {
            client,
            base_url: DEFAULT_BASE_URL.to_string(),
        }
    }

    pub fn with_base_url(base_url: impl Into<String>) -> Self {
        let mut s = Self::new();
        s.base_url = base_url.into();
        s
    }

    async fn get_json<T: for<'de> Deserialize<'de>>(
        &self,
        params: &[(&str, &str)],
    ) -> Result<T, ProviderError> {
        let resp = self
            .client
            .get(&self.base_url)
            .query(params)
            .send()
            .await
            .map_err(|e| ProviderError::Network(e.to_string()))?;

        let status = resp.status();
        if status.as_u16() == 429 {
            return Err(ProviderError::RateLimited);
        }
        if status.as_u16() == 403 {
            return Err(ProviderError::Blocked);
        }
        if !status.is_success() {
            return Err(ProviderError::Network(format!("HTTP {status}")));
        }

        let text = resp
            .text()
            .await
            .map_err(|e| ProviderError::Network(e.to_string()))?;
        serde_json::from_str(&text)
            .map_err(|e| ProviderError::UpstreamChanged(format!("json parse: {e}")))
    }
}

#[derive(Debug, Deserialize)]
pub struct SearchResponse {
    #[serde(default)]
    pub results: Vec<SongItem>,
}

#[derive(Debug, Deserialize)]
pub struct SongDetailsResponse {
    #[serde(default)]
    pub songs: Vec<SongItem>,
}

#[derive(Debug, Deserialize)]
pub struct AlbumDetailsResponse {
    pub id: Option<String>,
    pub title: Option<String>,
    pub year: Option<String>,
    pub image: Option<String>,
    #[serde(default)]
    pub list: Vec<SongItem>,
}

#[derive(Debug, Deserialize)]
pub struct PlaylistDetailsResponse {
    #[serde(default)]
    pub list: Vec<SongItem>,
    pub list_count: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct SongItem {
    pub id: Option<String>,
    pub title: Option<String>,
    pub subtitle: Option<String>,
    pub image: Option<String>,
    pub explicit_content: Option<String>,
    pub more_info: Option<MoreInfo>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MoreInfo {
    #[serde(rename = "album_id")]
    pub album_id: Option<String>,
    pub album: Option<String>,
    pub duration: Option<String>,
    #[serde(rename = "encrypted_media_url")]
    pub encrypted_media_url: Option<String>,
    #[serde(rename = "320kbps")]
    pub is_320kbps: Option<String>,
    pub artist_map: Option<ArtistMap>,
}

#[derive(Debug, Deserialize)]
pub struct ArtistMap {
    #[serde(default)]
    pub primary_artists: Vec<ArtistEntry>,
}

#[derive(Debug, Deserialize)]
pub struct ArtistEntry {
    pub id: Option<String>,
    pub name: Option<String>,
}

pub fn decode_html_entities(s: &str) -> String {
    s.replace("&quot;", "\"")
        .replace("&amp;", "&")
        .replace("&#039;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

pub fn upgrade_artwork(url: Option<&str>) -> Option<String> {
    url.map(|u| {
        u.replace("150x150.jpg", "500x500.jpg")
            .replace("50x50.jpg", "500x500.jpg")
    })
}

pub fn decrypt_media_url(enc: &str) -> Result<String, ProviderError> {
    let mut buf = B64
        .decode(enc.trim())
        .map_err(|e| ProviderError::UpstreamChanged(format!("base64: {e}")))?;
    let dec = DesEcbDec::new_from_slice(SAAVN_DES_KEY)
        .map_err(|e| ProviderError::UpstreamChanged(format!("des key: {e}")))?
        .decrypt_padded_mut::<Pkcs7>(&mut buf)
        .map_err(|e| ProviderError::UpstreamChanged(format!("des decrypt: {e}")))?;
    String::from_utf8(dec.to_vec())
        .map_err(|e| ProviderError::UpstreamChanged(format!("utf8: {e}")))
}

pub fn map_song(item: &SongItem) -> Option<TrackMeta> {
    let id = item.id.clone()?;
    let title = decode_html_entities(item.title.as_deref()?);
    let mi = item.more_info.as_ref();
    let artists = mi
        .and_then(|m| m.artist_map.as_ref())
        .map(|am| {
            am.primary_artists
                .iter()
                .filter_map(|a| {
                    a.name.as_ref().map(|n| ArtistRef {
                        id: a.id.clone().map(ProviderArtistId),
                        name: decode_html_entities(n),
                    })
                })
                .collect::<Vec<_>>()
        })
        .unwrap_or_default();

    let artists = if artists.is_empty() {
        item.subtitle
            .as_deref()
            .filter(|s| !s.is_empty())
            .map(|s| {
                vec![ArtistRef {
                    id: None,
                    name: decode_html_entities(s),
                }]
            })
            .unwrap_or_default()
    } else {
        artists
    };

    let duration_ms = mi
        .and_then(|m| m.duration.as_deref())
        .and_then(|d| d.parse::<u64>().ok())
        .map(|s| s * 1000);

    Some(TrackMeta {
        provider: ProviderId("jiosaavn".into()),
        provider_track_id: ProviderTrackId(id),
        title,
        artists,
        album: mi
            .and_then(|m| m.album.as_deref())
            .map(decode_html_entities),
        album_id: mi.and_then(|m| m.album_id.clone()).map(ProviderAlbumId),
        duration_ms,
        artwork_url: upgrade_artwork(item.image.as_deref()),
        explicit: item.explicit_content.as_deref() == Some("1"),
        isrc: None,
    })
}

pub fn build_stream_candidates(item: &SongItem) -> Result<Vec<StreamCandidate>, ProviderError> {
    let mi = item
        .more_info
        .as_ref()
        .ok_or_else(|| ProviderError::UpstreamChanged("missing more_info".into()))?;
    let enc = mi
        .encrypted_media_url
        .as_deref()
        .ok_or(ProviderError::NotFound)?;
    let base_url = decrypt_media_url(enc)?;
    let has_320 = mi.is_320kbps.as_deref() == Some("true");

    let mut out = Vec::new();
    let make_candidate = |url: String, kbps: u32| StreamCandidate {
        url,
        expires_at_unix: None,
        codec: Codec::Aac,
        container: Container::Mp4,
        bitrate_kbps: Some(kbps),
        bitrate_source: BitrateSource::Declared,
        sample_rate_hz: Some(44_100),
        bit_depth: None,
        headers: vec![],
        needs_refresh: false,
    };

    let normalize_url = |suffix: &str| -> String {
        base_url
            .replace("_320.mp4", suffix)
            .replace("_160.mp4", suffix)
            .replace("_96.mp4", suffix)
    };

    if has_320 {
        out.push(make_candidate(normalize_url("_320.mp4"), 320));
    }
    out.push(make_candidate(normalize_url("_160.mp4"), 160));
    out.push(make_candidate(normalize_url("_96.mp4"), 96));
    Ok(out)
}

#[async_trait]
impl MusicProvider for SaavnProvider {
    fn id(&self) -> ProviderId {
        ProviderId("jiosaavn".into())
    }

    fn capabilities(&self) -> ProviderCapabilities {
        ProviderCapabilities {
            max_known_bitrate_kbps: Some(320),
            supports_lossless: false,
            supports_radio: true,
            stable: false,
        }
    }

    async fn search(&self, q: &SearchQuery) -> Result<SearchPage, ProviderError> {
        let page_num = q
            .cursor
            .0
            .as_deref()
            .and_then(|c| c.parse::<u32>().ok())
            .unwrap_or(1);
        let page_str = page_num.to_string();
        let limit_str = q.limit.clamp(1, 50).to_string();

        let res: SearchResponse = self
            .get_json(&[
                ("__call", "search.getResults"),
                ("_format", "json"),
                ("_marker", "0"),
                ("api_version", "4"),
                ("ctx", "web6dot0"),
                ("n", &limit_str),
                ("p", &page_str),
                ("q", &q.text),
            ])
            .await?;

        let items: Vec<TrackMeta> = res.results.iter().filter_map(map_song).collect();
        let next = if items.len() >= q.limit.clamp(1, 50) as usize {
            Cursor(Some((page_num + 1).to_string()))
        } else {
            Cursor(None)
        };
        Ok(Page { items, next })
    }

    async fn track(&self, id: &ProviderTrackId) -> Result<TrackMeta, ProviderError> {
        let res: SongDetailsResponse = self
            .get_json(&[
                ("__call", "song.getDetails"),
                ("_format", "json"),
                ("_marker", "0"),
                ("api_version", "4"),
                ("ctx", "web6dot0"),
                ("pids", &id.0),
            ])
            .await?;
        res.songs
            .first()
            .and_then(map_song)
            .ok_or(ProviderError::NotFound)
    }

    async fn album(&self, id: &ProviderAlbumId) -> Result<AlbumMeta, ProviderError> {
        let res: AlbumDetailsResponse = self
            .get_json(&[
                ("__call", "content.getAlbumDetails"),
                ("_format", "json"),
                ("_marker", "0"),
                ("api_version", "4"),
                ("ctx", "web6dot0"),
                ("albumid", &id.0),
            ])
            .await?;
        let tracks: Vec<TrackMeta> = res.list.iter().filter_map(map_song).collect();
        let artists = tracks
            .first()
            .map(|t| t.artists.clone())
            .unwrap_or_default();
        Ok(AlbumMeta {
            provider: self.id(),
            provider_album_id: ProviderAlbumId(res.id.unwrap_or_else(|| id.0.clone())),
            title: decode_html_entities(res.title.as_deref().unwrap_or("Unknown Album")),
            artists,
            year: res.year.as_deref().and_then(|y| y.parse().ok()),
            artwork_url: upgrade_artwork(res.image.as_deref()),
            tracks,
        })
    }

    async fn artist(&self, _id: &ProviderArtistId) -> Result<ArtistMeta, ProviderError> {
        Err(ProviderError::Unsupported)
    }

    async fn playlist(
        &self,
        id: &ProviderPlaylistId,
        _cursor: Cursor,
    ) -> Result<Page<TrackMeta>, ProviderError> {
        let res: PlaylistDetailsResponse = self
            .get_json(&[
                ("__call", "playlist.getDetails"),
                ("_format", "json"),
                ("_marker", "0"),
                ("api_version", "4"),
                ("ctx", "web6dot0"),
                ("listid", &id.0),
            ])
            .await?;
        let items: Vec<TrackMeta> = res.list.iter().filter_map(map_song).collect();
        Ok(Page {
            items,
            next: Cursor(None),
        })
    }

    async fn resolve_streams(
        &self,
        id: &ProviderTrackId,
    ) -> Result<Vec<StreamCandidate>, ProviderError> {
        let res: SongDetailsResponse = self
            .get_json(&[
                ("__call", "song.getDetails"),
                ("_format", "json"),
                ("_marker", "0"),
                ("api_version", "4"),
                ("ctx", "web6dot0"),
                ("pids", &id.0),
            ])
            .await?;
        let song = res.songs.first().ok_or(ProviderError::NotFound)?;
        build_stream_candidates(song)
    }

    async fn recommendations(&self, id: &ProviderTrackId) -> Result<Vec<TrackMeta>, ProviderError> {
        let raw: serde_json::Value = self
            .get_json(&[
                ("__call", "reco.getreco"),
                ("_format", "json"),
                ("_marker", "0"),
                ("api_version", "4"),
                ("ctx", "web6dot0"),
                ("pid", &id.0),
            ])
            .await?;
        let items: Vec<SongItem> = if raw.is_array() {
            serde_json::from_value(raw).unwrap_or_default()
        } else if let Some(arr) = raw.get("songs").or_else(|| raw.get("results")) {
            serde_json::from_value(arr.clone()).unwrap_or_default()
        } else {
            Vec::new()
        };
        Ok(items.iter().filter_map(map_song).collect())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn offline_fixtures_parse_and_emit_all_candidates() {
        let search_json = include_str!("../tests/fixtures/search.json");
        let search: SearchResponse = serde_json::from_str(search_json).unwrap();
        assert!(!search.results.is_empty());
        let first = map_song(&search.results[0]).unwrap();
        assert!(first.title.contains("Kesariya"));
        assert!(first
            .artwork_url
            .as_deref()
            .unwrap()
            .contains("500x500.jpg"));

        let song_json = include_str!("../tests/fixtures/song.json");
        let song_res: SongDetailsResponse = serde_json::from_str(song_json).unwrap();
        let candidates = build_stream_candidates(&song_res.songs[0]).unwrap();
        assert_eq!(candidates.len(), 3);
        assert_eq!(candidates[0].bitrate_kbps, Some(320));
        assert_eq!(candidates[1].bitrate_kbps, Some(160));
        assert_eq!(candidates[2].bitrate_kbps, Some(96));
        assert!(candidates[0].url.starts_with("https://"));
        assert!(candidates[0].url.ends_with("_320.mp4"));

        let album_json = include_str!("../tests/fixtures/album.json");
        let album_res: AlbumDetailsResponse = serde_json::from_str(album_json).unwrap();
        assert!(!album_res.list.is_empty());
    }
}
