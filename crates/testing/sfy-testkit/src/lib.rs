//! Shared test doubles and provider contract suite for Softify.

use async_trait::async_trait;
use sfy_domain::{
    AlbumMeta, ArtistMeta, ArtistRef, BitrateSource, Codec, Container, Cursor, Page,
    ProviderAlbumId, ProviderArtistId, ProviderCapabilities, ProviderError, ProviderId,
    ProviderPlaylistId, ProviderTrackId, SearchPage, SearchQuery, StreamCandidate, TrackMeta,
};
use sfy_ports::{AudioOutput, MusicProvider};

pub struct FakeProvider {
    pub id: ProviderId,
    pub tracks: Vec<TrackMeta>,
    pub streams: Vec<StreamCandidate>,
}

impl FakeProvider {
    pub fn sample() -> Self {
        let pid = ProviderId("fake".into());
        let track = TrackMeta {
            provider: pid.clone(),
            provider_track_id: ProviderTrackId("fake-1".into()),
            title: "Sample Track".into(),
            artists: vec![ArtistRef {
                id: None,
                name: "Sample Artist".into(),
            }],
            album: Some("Sample Album".into()),
            album_id: None,
            duration_ms: Some(180_000),
            artwork_url: None,
            explicit: false,
            isrc: None,
        };
        let stream = StreamCandidate {
            url: "https://example.invalid/sample_320.mp4".into(),
            expires_at_unix: None,
            codec: Codec::Aac,
            container: Container::Mp4,
            bitrate_kbps: Some(320),
            bitrate_source: BitrateSource::Declared,
            sample_rate_hz: Some(44_100),
            bit_depth: None,
            headers: vec![],
            needs_refresh: false,
        };
        Self {
            id: pid,
            tracks: vec![track],
            streams: vec![stream],
        }
    }
}

#[async_trait]
impl MusicProvider for FakeProvider {
    fn id(&self) -> ProviderId {
        self.id.clone()
    }

    fn capabilities(&self) -> ProviderCapabilities {
        ProviderCapabilities {
            max_known_bitrate_kbps: Some(320),
            supports_lossless: false,
            supports_radio: false,
            stable: true,
        }
    }

    async fn search(&self, q: &SearchQuery) -> Result<SearchPage, ProviderError> {
        let items = self
            .tracks
            .iter()
            .filter(|t| t.title.to_lowercase().contains(&q.text.to_lowercase()))
            .take(q.limit as usize)
            .cloned()
            .collect();
        Ok(Page {
            items,
            next: Cursor(None),
        })
    }

    async fn track(&self, id: &ProviderTrackId) -> Result<TrackMeta, ProviderError> {
        self.tracks
            .iter()
            .find(|t| &t.provider_track_id == id)
            .cloned()
            .ok_or(ProviderError::NotFound)
    }

    async fn album(&self, _id: &ProviderAlbumId) -> Result<AlbumMeta, ProviderError> {
        Err(ProviderError::Unsupported)
    }

    async fn artist(&self, _id: &ProviderArtistId) -> Result<ArtistMeta, ProviderError> {
        Err(ProviderError::Unsupported)
    }

    async fn playlist(
        &self,
        _id: &ProviderPlaylistId,
        _cursor: Cursor,
    ) -> Result<Page<TrackMeta>, ProviderError> {
        Err(ProviderError::Unsupported)
    }

    async fn resolve_streams(
        &self,
        id: &ProviderTrackId,
    ) -> Result<Vec<StreamCandidate>, ProviderError> {
        self.track(id).await?;
        Ok(self.streams.clone())
    }
}

pub struct FakeOutput {
    pub name: String,
    pub rate_hz: u32,
}

impl AudioOutput for FakeOutput {
    fn device_name(&self) -> String {
        self.name.clone()
    }

    fn sample_rate_hz(&self) -> u32 {
        self.rate_hz
    }
}

/// Shared provider contract suite run against any `MusicProvider` implementation.
pub async fn assert_provider_contract(p: &dyn MusicProvider, query: &str) {
    let page = p
        .search(&SearchQuery {
            text: query.into(),
            limit: 5,
            cursor: Cursor(None),
        })
        .await
        .expect("search must succeed");
    assert!(!page.items.is_empty(), "search returned no items");
    let first = &page.items[0];
    let streams = p
        .resolve_streams(&first.provider_track_id)
        .await
        .expect("resolve_streams must succeed");
    assert!(!streams.is_empty(), "no streams returned");
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn fake_provider_satisfies_contract() {
        let p = FakeProvider::sample();
        assert_provider_contract(&p, "Sample").await;
    }
}
