use sfy_audio::source::{FetchError, RangeFetcher};
use sfy_audio::{EngineCommand, EngineHandle, FakeSink, PlaybackStatus, SinkFactory};
use sfy_domain::{BitrateSource, Codec, Container, StreamCandidate};
use std::sync::{Arc, Mutex};
use std::time::Duration;

fn make_sine_wav(duration_secs: usize, sample_rate: u32) -> Vec<u8> {
    let channels: u16 = 2;
    let bits: u16 = 16;
    let num_frames = sample_rate as usize * duration_secs;
    let data_bytes = (num_frames * channels as usize * 2) as u32;
    let mut buf = Vec::with_capacity(44 + data_bytes as usize);
    buf.extend_from_slice(b"RIFF");
    buf.extend_from_slice(&(36 + data_bytes).to_le_bytes());
    buf.extend_from_slice(b"WAVEfmt ");
    buf.extend_from_slice(&16u32.to_le_bytes());
    buf.extend_from_slice(&1u16.to_le_bytes());
    buf.extend_from_slice(&channels.to_le_bytes());
    buf.extend_from_slice(&sample_rate.to_le_bytes());
    let byte_rate = sample_rate * channels as u32 * (bits / 8) as u32;
    buf.extend_from_slice(&byte_rate.to_le_bytes());
    buf.extend_from_slice(&(channels * (bits / 8)).to_le_bytes());
    buf.extend_from_slice(&bits.to_le_bytes());
    buf.extend_from_slice(b"data");
    buf.extend_from_slice(&data_bytes.to_le_bytes());
    for i in 0..num_frames {
        let t = i as f32 / sample_rate as f32;
        let sample = ((2.0 * std::f32::consts::PI * 440.0 * t).sin() * 12000.0) as i16;
        buf.extend_from_slice(&sample.to_le_bytes());
        buf.extend_from_slice(&sample.to_le_bytes());
    }
    buf
}

struct SelectiveFetcher {
    valid_wav: Vec<u8>,
}

impl RangeFetcher for SelectiveFetcher {
    fn content_length(
        &self,
        url: &str,
        _headers: &[(String, String)],
    ) -> Result<Option<u64>, FetchError> {
        if url.contains("dead") {
            return Err(FetchError::Fatal("404 not found".into()));
        }
        Ok(Some(self.valid_wav.len() as u64))
    }

    fn fetch_range(
        &self,
        url: &str,
        _headers: &[(String, String)],
        start: u64,
        end_inclusive: u64,
    ) -> Result<Vec<u8>, FetchError> {
        if url.contains("dead") {
            return Err(FetchError::Fatal("404 not found".into()));
        }
        let s = start as usize;
        if s >= self.valid_wav.len() {
            return Ok(Vec::new());
        }
        let e = (end_inclusive as usize + 1).min(self.valid_wav.len());
        Ok(self.valid_wav[s..e].to_vec())
    }
}

fn wav_candidate(url: &str) -> StreamCandidate {
    StreamCandidate {
        url: url.into(),
        expires_at_unix: None,
        codec: Codec::Pcm,
        container: Container::Wav,
        bitrate_kbps: Some(1536),
        bitrate_source: BitrateSource::Measured,
        sample_rate_hz: Some(48_000),
        bit_depth: Some(16),
        headers: vec![],
        needs_refresh: false,
    }
}

#[tokio::test]
async fn crossmix_does_not_bump_track_seq_when_next_track_fails() {
    let fetcher = Arc::new(SelectiveFetcher {
        valid_wav: make_sine_wav(1, 48_000),
    });
    let captured = Arc::new(Mutex::new(Vec::<f32>::new()));
    let cap_clone = captured.clone();
    let sink_factory: SinkFactory = Arc::new(move || {
        let mut s = FakeSink::new(48_000, 2);
        s.captured = cap_clone.clone();
        Ok(Box::new(s))
    });

    let engine = EngineHandle::spawn(fetcher, sink_factory);
    engine.set_mix_config(true, 400);

    engine
        .send(EngineCommand::LoadAndPlay {
            candidate: wav_candidate("https://test.invalid/good.wav"),
            duration_ms: Some(1000),
            refresher: None,
        })
        .await;
    engine
        .send(EngineCommand::QueueNext {
            candidate: wav_candidate("https://test.invalid/dead.wav"),
            duration_ms: Some(1000),
            refresher: None,
        })
        .await;

    let mut rx = engine.snapshots.clone();
    let mut seqs = Vec::new();
    let deadline = tokio::time::Instant::now() + Duration::from_secs(4);
    while tokio::time::Instant::now() < deadline {
        if tokio::time::timeout(Duration::from_millis(200), rx.changed())
            .await
            .is_ok()
        {
            let snap = rx.borrow().clone();
            if seqs.last().copied() != Some(snap.track_seq) {
                seqs.push(snap.track_seq);
            }
            if snap.status == PlaybackStatus::Stopped {
                break;
            }
        }
    }

    assert!(
        !captured.lock().unwrap().is_empty(),
        "good track must have produced audio"
    );
    assert!(
        seqs.len() <= 1,
        "dead incoming track must NEVER bump track_seq; saw seqs={seqs:?}"
    );
}

#[tokio::test]
async fn clear_next_prevents_auto_advance() {
    let fetcher = Arc::new(SelectiveFetcher {
        valid_wav: make_sine_wav(1, 48_000),
    });
    let captured = Arc::new(Mutex::new(Vec::<f32>::new()));
    let cap_clone = captured.clone();
    let sink_factory: SinkFactory = Arc::new(move || {
        let mut s = FakeSink::new(48_000, 2);
        s.captured = cap_clone.clone();
        Ok(Box::new(s))
    });

    let engine = EngineHandle::spawn(fetcher, sink_factory);
    engine.set_mix_config(true, 0);

    engine
        .send(EngineCommand::LoadAndPlay {
            candidate: wav_candidate("https://test.invalid/t1.wav"),
            duration_ms: Some(1000),
            refresher: None,
        })
        .await;
    engine
        .send(EngineCommand::QueueNext {
            candidate: wav_candidate("https://test.invalid/t2.wav"),
            duration_ms: Some(1000),
            refresher: None,
        })
        .await;
    engine.send(EngineCommand::ClearNext).await;

    let mut rx = engine.snapshots.clone();
    let mut seqs = Vec::new();
    let deadline = tokio::time::Instant::now() + Duration::from_secs(4);
    while tokio::time::Instant::now() < deadline {
        if tokio::time::timeout(Duration::from_millis(200), rx.changed())
            .await
            .is_ok()
        {
            let snap = rx.borrow().clone();
            if seqs.last().copied() != Some(snap.track_seq) {
                seqs.push(snap.track_seq);
            }
            if snap.status == PlaybackStatus::Stopped {
                break;
            }
        }
    }

    assert!(
        seqs.len() <= 1,
        "ClearNext must prevent auto-advance to t2; saw seqs={seqs:?}"
    );
}
