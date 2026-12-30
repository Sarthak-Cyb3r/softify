use sfy_audio::source::{FetchError, RangeFetcher, RecoverableRangeSource};
use sfy_audio::{
    AudioSink, EngineCommand, EngineError, EngineHandle, PlaybackStatus, SinkFactory,
};
use sfy_domain::{BitrateSource, Codec, Container, StreamCandidate};
use sfy_dsp::{SharedAudioLabState, SharedEqState, SharedSpatialState};
use std::io::Read;
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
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

struct TrackingSink {
    paused_flags: Arc<Mutex<Vec<Arc<AtomicBool>>>>,
    starts: Arc<AtomicUsize>,
}

impl AudioSink for TrackingSink {
    fn device_name(&self) -> String {
        "TrackingSink".into()
    }
    fn sample_rate_hz(&self) -> u32 {
        48_000
    }
    fn channels(&self) -> u16 {
        2
    }
    fn start(
        &mut self,
        _consumer: rtrb::Consumer<f32>,
        _delivered_samples: Arc<AtomicU64>,
        paused: Arc<AtomicBool>,
        _seek_flush: Arc<AtomicBool>,
        _eq_state: Arc<SharedEqState>,
        _spatial_state: Arc<SharedSpatialState>,
        _lab_state: Arc<SharedAudioLabState>,
    ) -> Result<(), EngineError> {
        self.starts.fetch_add(1, Ordering::SeqCst);
        self.paused_flags.lock().unwrap().push(paused);
        Ok(())
    }
    fn stop(&mut self) {}
}

struct DelayedFetcher {
    wav: Vec<u8>,
}

impl RangeFetcher for DelayedFetcher {
    fn content_length(
        &self,
        url: &str,
        _headers: &[(String, String)],
    ) -> Result<Option<u64>, FetchError> {
        if url.contains("slow_open") {
            std::thread::sleep(Duration::from_millis(350));
        }
        Ok(Some(self.wav.len() as u64))
    }

    fn fetch_range(
        &self,
        url: &str,
        _headers: &[(String, String)],
        start: u64,
        end_inclusive: u64,
    ) -> Result<Vec<u8>, FetchError> {
        if url.contains("blocked_mid") && start > 0 {
            std::thread::sleep(Duration::from_millis(450));
        }
        let s = start as usize;
        if s >= self.wav.len() {
            return Ok(Vec::new());
        }
        let e = (end_inclusive as usize + 1).min(self.wav.len());
        Ok(self.wav[s..e].to_vec())
    }
}

#[tokio::test]
async fn switching_tracks_immediately_mutes_previous_sink_and_skips_superseded_open() {
    let fetcher = Arc::new(DelayedFetcher {
        wav: make_sine_wav(1, 48_000),
    });
    let paused_flags = Arc::new(Mutex::new(Vec::<Arc<AtomicBool>>::new()));
    let starts = Arc::new(AtomicUsize::new(0));
    let pf_c = paused_flags.clone();
    let st_c = starts.clone();
    let sink_factory: SinkFactory = Arc::new(move || {
        Ok(Box::new(TrackingSink {
            paused_flags: pf_c.clone(),
            starts: st_c.clone(),
        }))
    });

    let engine = EngineHandle::spawn(fetcher, sink_factory);

    // Load track 1 (fast), let it start playing, then load slow track 2, immediately superseded by track 3.
    engine
        .send(EngineCommand::LoadAndPlay {
            candidate: wav_candidate("https://test.invalid/t1_blocked_mid.wav"),
            duration_ms: Some(1000),
            refresher: None,
        })
        .await;
    tokio::time::sleep(Duration::from_millis(120)).await;
    assert_eq!(starts.load(Ordering::SeqCst), 1);

    let t1_paused = paused_flags.lock().unwrap()[0].clone();

    engine
        .send(EngineCommand::LoadAndPlay {
            candidate: wav_candidate("https://test.invalid/t2_slow_open.wav"),
            duration_ms: Some(1000),
            refresher: None,
        })
        .await;
    engine
        .send(EngineCommand::LoadAndPlay {
            candidate: wav_candidate("https://test.invalid/t3_fast.wav"),
            duration_ms: Some(1000),
            refresher: None,
        })
        .await;

    tokio::time::sleep(Duration::from_millis(550)).await;

    assert!(
        t1_paused.load(Ordering::SeqCst),
        "Track 1 sink MUST be muted immediately on track switch so audio never overlaps"
    );
    assert_eq!(
        starts.load(Ordering::SeqCst),
        2,
        "Superseded slow Track 2 MUST NOT open a competing sink after Track 3 replaced it"
    );

    let snap = engine.snapshots.borrow().clone();
    assert_ne!(
        snap.status,
        PlaybackStatus::Error,
        "Superseded tracks must never poison current track status with Error"
    );
}

#[test]
fn transient_403_without_refresher_retries_once_instead_of_dying() {
    struct Flaky403Fetcher {
        wav: Vec<u8>,
        failed_once: AtomicBool,
    }
    impl RangeFetcher for Flaky403Fetcher {
        fn content_length(
            &self,
            _url: &str,
            _headers: &[(String, String)],
        ) -> Result<Option<u64>, FetchError> {
            Ok(Some(self.wav.len() as u64))
        }
        fn fetch_range(
            &self,
            _url: &str,
            _headers: &[(String, String)],
            start: u64,
            end_inclusive: u64,
        ) -> Result<Vec<u8>, FetchError> {
            if !self.failed_once.swap(true, Ordering::SeqCst) {
                return Err(FetchError::ExpiredOrForbidden(403));
            }
            let s = start as usize;
            let e = (end_inclusive as usize + 1).min(self.wav.len());
            Ok(self.wav[s..e].to_vec())
        }
    }

    let wav = make_sine_wav(1, 48_000);
    let fetcher = Arc::new(Flaky403Fetcher {
        wav: wav.clone(),
        failed_once: AtomicBool::new(false),
    });
    let mut src = RecoverableRangeSource::open(
        fetcher,
        "https://test.invalid/flaky.wav".into(),
        vec![],
        None,
    )
    .unwrap();

    let mut out = Vec::new();
    src.read_to_end(&mut out).expect("single transient 403 must recover");
    assert_eq!(out, wav);
    assert_eq!(src.retry_count, 1);
}
