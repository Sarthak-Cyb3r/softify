//! Single-actor playback engine, Symphonia decoder + rubato resampler,
//! lock-free `rtrb` ring buffer, and sample-accurate position tracking.

pub mod source;

use crate::source::{RangeFetcher, RecoverableRangeSource, ReqwestRangeFetcher, UrlRefresher};
use rtrb::RingBuffer;
use rubato::{FftFixedInOut, Resampler};
use serde::{Deserialize, Serialize};
use sfy_domain::{BitrateSource, Codec, StreamCandidate};
use sfy_dsp::{
    AudioLabDsp, Equalizer14, MasterLimiter, SharedAudioLabState, SharedEqState,
    SharedSpatialState, SpatialEngine,
};
use std::collections::VecDeque;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::DecoderOptions;
use symphonia::core::formats::{FormatOptions, SeekMode, SeekTo};
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;
use symphonia::core::units::Time;
use thiserror::Error;
use tokio::sync::{mpsc, watch};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum PlaybackStatus {
    Stopped,
    Buffering,
    Playing,
    Paused,
    Error,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AudioFormatReport {
    pub source_codec: Codec,
    pub source_bitrate_kbps: Option<u32>,
    pub bitrate_source: BitrateSource,
    pub source_sample_rate_hz: u32,
    pub source_bit_depth: Option<u8>,
    pub decoded_pcm_format: String,
    pub output_sample_rate_hz: u32,
    pub output_channels: u16,
    pub output_device: String,
    pub resampled: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlaybackSnapshot {
    pub status: PlaybackStatus,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    pub format_report: Option<AudioFormatReport>,
    pub last_error: Option<String>,
    pub url_refreshes: usize,
    pub retries: usize,
    pub track_seq: u64,
}

impl Default for PlaybackSnapshot {
    fn default() -> Self {
        Self {
            status: PlaybackStatus::Stopped,
            position_ms: 0,
            duration_ms: None,
            format_report: None,
            last_error: None,
            url_refreshes: 0,
            retries: 0,
            track_seq: 0,
        }
    }
}

#[derive(Debug, Error)]
pub enum EngineError {
    #[error("stream open failed: {0}")]
    Open(String),
    #[error("decode failed: {0}")]
    Decode(String),
    #[error("audio output failed: {0}")]
    Output(String),
}

/// Abstract audio sink so real-time callback behavior can be verified with `FakeSink`
/// in unit tests or `CpalSink` on physical devices.
pub trait AudioSink: Send {
    fn device_name(&self) -> String;
    fn sample_rate_hz(&self) -> u32;
    fn channels(&self) -> u16;
    fn start(
        &mut self,
        consumer: rtrb::Consumer<f32>,
        delivered_samples: Arc<AtomicU64>,
        paused: Arc<AtomicBool>,
        seek_flush: Arc<AtomicBool>,
        eq_state: Arc<SharedEqState>,
        spatial_state: Arc<SharedSpatialState>,
        lab_state: Arc<SharedAudioLabState>,
    ) -> Result<(), EngineError>;
    fn stop(&mut self);
}

/// Deterministic fake sink for unit & fault-injection tests (drains `rtrb` synchronously).
pub struct FakeSink {
    pub name: String,
    pub sample_rate: u32,
    pub channels: u16,
    pub captured: Arc<std::sync::Mutex<Vec<f32>>>,
    stop_flag: Arc<AtomicBool>,
    worker: Option<std::thread::JoinHandle<()>>,
}

impl FakeSink {
    pub fn new(sample_rate: u32, channels: u16) -> Self {
        Self {
            name: "FakeOutput".into(),
            sample_rate,
            channels,
            captured: Arc::new(std::sync::Mutex::new(Vec::new())),
            stop_flag: Arc::new(AtomicBool::new(false)),
            worker: None,
        }
    }
}

impl AudioSink for FakeSink {
    fn device_name(&self) -> String {
        self.name.clone()
    }
    fn sample_rate_hz(&self) -> u32 {
        self.sample_rate
    }
    fn channels(&self) -> u16 {
        self.channels
    }
    fn start(
        &mut self,
        mut consumer: rtrb::Consumer<f32>,
        delivered_samples: Arc<AtomicU64>,
        paused: Arc<AtomicBool>,
        seek_flush: Arc<AtomicBool>,
        eq_state: Arc<SharedEqState>,
        spatial_state: Arc<SharedSpatialState>,
        lab_state: Arc<SharedAudioLabState>,
    ) -> Result<(), EngineError> {
        self.stop_flag.store(false, Ordering::SeqCst);
        let stop = self.stop_flag.clone();
        let captured = self.captured.clone();
        let mut eq = Equalizer14::new(self.sample_rate, self.channels);
        let mut spatial = SpatialEngine::new(self.sample_rate, self.channels);
        let mut lab = AudioLabDsp::new(self.sample_rate, self.channels);
        let mut master_limiter = MasterLimiter::new(self.sample_rate, self.channels);
        self.worker = Some(std::thread::spawn(move || {
            let mut batch = Vec::with_capacity(2048);
            while !stop.load(Ordering::Relaxed) {
                if seek_flush.swap(false, Ordering::SeqCst) {
                    while consumer.pop().is_ok() {}
                    delivered_samples.store(0, Ordering::SeqCst);
                }
                if paused.load(Ordering::Relaxed) {
                    std::thread::sleep(Duration::from_millis(5));
                    continue;
                }
                batch.clear();
                while let Ok(s) = consumer.pop() {
                    batch.push(s);
                    if batch.len() >= 2048 {
                        break;
                    }
                }
                if !batch.is_empty() {
                    let drained = batch.len() as u64;
                    if !lab_state.is_bit_perfect() {
                        eq.sync_from(&eq_state);
                        eq.process_interleaved_raw(&mut batch);
                        spatial.sync_from(&spatial_state);
                        spatial.process_interleaved_raw(&mut batch);
                        lab.sync_from(&lab_state);
                        lab.process_interleaved(&mut batch, eq_state.master_volume(), &lab_state);
                        master_limiter.process_with_volume(&mut batch, 1.0);
                    }
                    captured.lock().unwrap().extend_from_slice(&batch);
                    delivered_samples.fetch_add(drained, Ordering::Relaxed);
                } else {
                    std::thread::sleep(Duration::from_millis(2));
                }
            }
        }));
        Ok(())
    }
    fn stop(&mut self) {
        self.stop_flag.store(true, Ordering::SeqCst);
        if let Some(h) = self.worker.take() {
            let _ = h.join();
        }
    }
}

#[cfg(feature = "cpal-out")]
pub struct CpalSink {
    device_name: String,
    sample_rate: u32,
    channels: u16,
    stop_tx: Option<std::sync::mpsc::Sender<()>>,
}

#[cfg(feature = "cpal-out")]
impl CpalSink {
    pub fn try_default() -> Result<Self, EngineError> {
        use cpal::traits::{DeviceTrait, HostTrait};
        let host = cpal::default_host();
        let device = host
            .default_output_device()
            .ok_or_else(|| EngineError::Output("no default output device".into()))?;
        let device_name = device.name().unwrap_or_else(|_| "Default".into());
        let cfg = device
            .default_output_config()
            .map_err(|e| EngineError::Output(e.to_string()))?;
        Ok(Self {
            device_name,
            sample_rate: cfg.sample_rate().0,
            channels: cfg.channels(),
            stop_tx: None,
        })
    }
}

#[cfg(feature = "cpal-out")]
impl AudioSink for CpalSink {
    fn device_name(&self) -> String {
        self.device_name.clone()
    }
    fn sample_rate_hz(&self) -> u32 {
        self.sample_rate
    }
    fn channels(&self) -> u16 {
        self.channels
    }
    fn start(
        &mut self,
        consumer: rtrb::Consumer<f32>,
        delivered_samples: Arc<AtomicU64>,
        paused: Arc<AtomicBool>,
        seek_flush: Arc<AtomicBool>,
        eq_state: Arc<SharedEqState>,
        spatial_state: Arc<SharedSpatialState>,
        lab_state: Arc<SharedAudioLabState>,
    ) -> Result<(), EngineError> {
        let (stop_tx, stop_rx) = std::sync::mpsc::channel::<()>();
        let (init_tx, init_rx) = std::sync::mpsc::channel::<Result<(), EngineError>>();
        let channels = self.channels;
        let sample_rate = self.sample_rate;

        std::thread::spawn(move || {
            use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
            let res = (|| -> Result<cpal::Stream, EngineError> {
                let host = cpal::default_host();
                let device = host
                    .default_output_device()
                    .ok_or_else(|| EngineError::Output("no default output device".into()))?;
                let shared_consumer = Arc::new(Mutex::new(Some(consumer)));
                let candidates = [
                    cpal::BufferSize::Fixed(1024),
                    cpal::BufferSize::Fixed(2048),
                    cpal::BufferSize::Default,
                ];
                let mut stream_res: Option<cpal::Stream> = None;
                let mut last_err: Option<EngineError> = None;
                for buffer_size in candidates {
                    let config = cpal::StreamConfig {
                        channels,
                        sample_rate: cpal::SampleRate(sample_rate),
                        buffer_size,
                    };
                    let mut eq = Equalizer14::new(sample_rate, channels);
                    let mut spatial = SpatialEngine::new(sample_rate, channels);
                    let mut lab = AudioLabDsp::new(sample_rate, channels);
                    let mut master_limiter = MasterLimiter::new(sample_rate, channels);
                    let mut local_consumer: Option<rtrb::Consumer<f32>> = None;
                    let consumer_slot = shared_consumer.clone();
                    let paused_cb = paused.clone();
                    let flush_cb = seek_flush.clone();
                    let delivered_cb = delivered_samples.clone();
                    let eq_cb = eq_state.clone();
                    let spatial_cb = spatial_state.clone();
                    let lab_cb = lab_state.clone();
                    match device.build_output_stream(
                        &config,
                        move |data: &mut [f32], _| {
                            // Real-time safe callback after initial consumer handoff.
                            if local_consumer.is_none() {
                                if let Ok(mut guard) = consumer_slot.try_lock() {
                                    local_consumer = guard.take();
                                }
                            }
                            if flush_cb.swap(false, Ordering::SeqCst) {
                                if let Some(ref mut c) = local_consumer {
                                    while c.pop().is_ok() {}
                                }
                                delivered_cb.store(0, Ordering::SeqCst);
                                data.fill(0.0);
                                return;
                            }
                            if paused_cb.load(Ordering::Relaxed) {
                                data.fill(0.0);
                                return;
                            }
                            let mut count = 0u64;
                            if let Some(ref mut c) = local_consumer {
                                for sample in data.iter_mut() {
                                    match c.pop() {
                                        Ok(v) => {
                                            *sample = v;
                                            count += 1;
                                        }
                                        Err(_) => *sample = 0.0,
                                    }
                                }
                            } else {
                                data.fill(0.0);
                            }
                            if count > 0 {
                                if lab_cb.is_bit_perfect() {
                                    for s in data.iter_mut() {
                                        if !s.is_finite() {
                                            *s = 0.0;
                                        } else {
                                            *s = s.clamp(-1.0, 1.0);
                                        }
                                    }
                                } else {
                                    eq.sync_from(&eq_cb);
                                    eq.process_interleaved_raw(data);
                                    spatial.sync_from(&spatial_cb);
                                    spatial.process_interleaved_raw(data);
                                    let master_vol = eq_cb.master_volume();
                                    lab.sync_from(&lab_cb);
                                    lab.process_interleaved(data, master_vol, &lab_cb);
                                    master_limiter.process_with_volume(data, master_vol);
                                }
                            }
                            delivered_cb.fetch_add(count, Ordering::Relaxed);
                        },
                        |err| tracing::error!(error = %err, "cpal output stream error"),
                        None,
                    ) {
                        Ok(s) => {
                            stream_res = Some(s);
                            break;
                        }
                        Err(e) => {
                            last_err = Some(EngineError::Output(e.to_string()));
                        }
                    }
                }
                let stream = stream_res.ok_or_else(|| {
                    last_err.unwrap_or_else(|| {
                        EngineError::Output("failed to open output stream".into())
                    })
                })?;
                stream
                    .play()
                    .map_err(|e| EngineError::Output(e.to_string()))?;
                Ok(stream)
            })();

            match res {
                Ok(_stream) => {
                    let _ = init_tx.send(Ok(()));
                    let _ = stop_rx.recv();
                }
                Err(e) => {
                    let _ = init_tx.send(Err(e));
                }
            }
        });

        init_rx
            .recv()
            .map_err(|_| EngineError::Output("cpal thread exited".into()))??;
        self.stop_tx = Some(stop_tx);
        Ok(())
    }
    fn stop(&mut self) {
        if let Some(tx) = self.stop_tx.take() {
            let _ = tx.send(());
        }
    }
}

/// Lock-free gapless & crossfade mix configuration shared with the decode thread.
#[derive(Debug)]
pub struct SharedMixConfig {
    pub gapless: AtomicBool,
    pub crossfade_ms: AtomicU32,
}

impl Default for SharedMixConfig {
    fn default() -> Self {
        Self {
            gapless: AtomicBool::new(true),
            crossfade_ms: AtomicU32::new(0),
        }
    }
}

impl SharedMixConfig {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn set(&self, gapless: bool, crossfade_ms: u32) {
        self.gapless.store(gapless, Ordering::Relaxed);
        self.crossfade_ms
            .store(crossfade_ms.min(15_000), Ordering::Relaxed);
    }

    pub fn get(&self) -> (bool, u32) {
        (
            self.gapless.load(Ordering::Relaxed),
            self.crossfade_ms.load(Ordering::Relaxed),
        )
    }
}

#[derive(Clone)]
struct QueuedTrack {
    candidate: StreamCandidate,
    duration_ms: Option<u64>,
    refresher: Option<UrlRefresher>,
}

pub enum EngineCommand {
    LoadAndPlay {
        candidate: StreamCandidate,
        duration_ms: Option<u64>,
        refresher: Option<UrlRefresher>,
    },
    QueueNext {
        candidate: StreamCandidate,
        duration_ms: Option<u64>,
        refresher: Option<UrlRefresher>,
    },
    ClearNext,
    Pause,
    Resume,
    Seek(u64),
    Stop,
    Shutdown,
}

pub type SinkFactory = Arc<dyn Fn() -> Result<Box<dyn AudioSink>, EngineError> + Send + Sync>;

#[derive(Clone)]
pub struct EngineHandle {
    tx: mpsc::Sender<EngineCommand>,
    pub snapshots: watch::Receiver<PlaybackSnapshot>,
    pub eq_state: Arc<SharedEqState>,
    pub spatial_state: Arc<SharedSpatialState>,
    pub lab_state: Arc<SharedAudioLabState>,
    pub mix_config: Arc<SharedMixConfig>,
}

impl EngineHandle {
    pub fn spawn_default() -> Self {
        let fetcher: Arc<dyn RangeFetcher> = Arc::new(ReqwestRangeFetcher::new());
        let sink_factory: SinkFactory = Arc::new(|| {
            #[cfg(feature = "cpal-out")]
            {
                Ok(Box::new(CpalSink::try_default()?))
            }
            #[cfg(not(feature = "cpal-out"))]
            {
                Ok(Box::new(FakeSink::new(48_000, 2)))
            }
        });
        Self::spawn(fetcher, sink_factory)
    }

    pub fn spawn(fetcher: Arc<dyn RangeFetcher>, sink_factory: SinkFactory) -> Self {
        let (tx, mut rx) = mpsc::channel::<EngineCommand>(32);
        let (snap_tx, snap_rx) = watch::channel(PlaybackSnapshot::default());
        let eq_state = Arc::new(SharedEqState::new());
        let spatial_state = Arc::new(SharedSpatialState::new());
        let lab_state = Arc::new(SharedAudioLabState::new());
        let mix_config = Arc::new(SharedMixConfig::new());
        let track_seq = Arc::new(AtomicU64::new(0));
        let worker_eq = eq_state.clone();
        let worker_spatial = spatial_state.clone();
        let worker_lab = lab_state.clone();
        let worker_mix = mix_config.clone();

        tokio::spawn(async move {
            let mut active_stop: Option<Arc<AtomicBool>> = None;
            let mut active_paused: Option<Arc<AtomicBool>> = None;
            let mut active_seek: Option<Arc<AtomicU64>> = None;
            let mut active_seek_pending: Option<Arc<AtomicBool>> = None;
            let mut active_queued_next: Option<Arc<Mutex<Option<QueuedTrack>>>> = None;

            while let Some(cmd) = rx.recv().await {
                match cmd {
                    EngineCommand::LoadAndPlay {
                        candidate,
                        duration_ms,
                        refresher,
                    } => {
                        if let Some(prev) = active_stop.take() {
                            prev.store(true, Ordering::SeqCst);
                        }
                        if let Some(prev_paused) = active_paused.take() {
                            // Immediately mute previous CpalSink inside its real-time callback
                            // so old audio can never overlap even if its decode thread is blocked in HTTP.
                            prev_paused.store(true, Ordering::SeqCst);
                        }
                        if let Some(prev_q) = active_queued_next.take() {
                            *prev_q.lock().unwrap() = None;
                        }
                        let stop = Arc::new(AtomicBool::new(false));
                        let paused = Arc::new(AtomicBool::new(false));
                        let seek_ms = Arc::new(AtomicU64::new(0));
                        let seek_pending = Arc::new(AtomicBool::new(false));
                        let queued_next = Arc::new(Mutex::new(None));
                        active_stop = Some(stop.clone());
                        active_paused = Some(paused.clone());
                        active_seek = Some(seek_ms.clone());
                        active_seek_pending = Some(seek_pending.clone());
                        active_queued_next = Some(queued_next.clone());

                        let fetcher = fetcher.clone();
                        let sink_factory = sink_factory.clone();
                        let snap_tx = snap_tx.clone();
                        let _ = snap_tx.send(PlaybackSnapshot {
                            status: PlaybackStatus::Buffering,
                            position_ms: 0,
                            duration_ms,
                            format_report: None,
                            last_error: None,
                            url_refreshes: 0,
                            retries: 0,
                            track_seq: track_seq.load(Ordering::SeqCst),
                        });

                        let eq_for_worker = worker_eq.clone();
                        let spatial_for_worker = worker_spatial.clone();
                        let lab_for_worker = worker_lab.clone();
                        let mix_for_worker = worker_mix.clone();
                        let seq_for_worker = track_seq.clone();
                        std::thread::spawn(move || {
                            run_decode_loop(
                                candidate,
                                duration_ms,
                                refresher,
                                fetcher,
                                sink_factory,
                                snap_tx,
                                stop,
                                paused,
                                seek_ms,
                                seek_pending,
                                eq_for_worker,
                                spatial_for_worker,
                                lab_for_worker,
                                mix_for_worker,
                                queued_next,
                                seq_for_worker,
                            );
                        });
                    }
                    EngineCommand::QueueNext {
                        candidate,
                        duration_ms,
                        refresher,
                    } => {
                        if let Some(q) = &active_queued_next {
                            *q.lock().unwrap() = Some(QueuedTrack {
                                candidate,
                                duration_ms,
                                refresher,
                            });
                        }
                    }
                    EngineCommand::ClearNext => {
                        if let Some(q) = &active_queued_next {
                            *q.lock().unwrap() = None;
                        }
                    }
                    EngineCommand::Pause => {
                        if let Some(p) = &active_paused {
                            p.store(true, Ordering::SeqCst);
                            snap_tx.send_modify(|s| s.status = PlaybackStatus::Paused);
                        }
                    }
                    EngineCommand::Resume => {
                        if let Some(p) = &active_paused {
                            p.store(false, Ordering::SeqCst);
                            snap_tx.send_modify(|s| s.status = PlaybackStatus::Playing);
                        }
                    }
                    EngineCommand::Seek(ms) => {
                        if let (Some(sm), Some(sp)) = (&active_seek, &active_seek_pending) {
                            sm.store(ms, Ordering::SeqCst);
                            sp.store(true, Ordering::SeqCst);
                            snap_tx.send_modify(|s| s.position_ms = ms);
                        }
                    }
                    EngineCommand::Stop => {
                        if let Some(prev) = active_stop.take() {
                            prev.store(true, Ordering::SeqCst);
                        }
                        if let Some(prev_paused) = active_paused.take() {
                            prev_paused.store(true, Ordering::SeqCst);
                        }
                        if let Some(prev_q) = active_queued_next.take() {
                            *prev_q.lock().unwrap() = None;
                        }
                        let _ = snap_tx.send(PlaybackSnapshot {
                            track_seq: track_seq.load(Ordering::SeqCst),
                            ..PlaybackSnapshot::default()
                        });
                    }
                    EngineCommand::Shutdown => {
                        if let Some(prev) = active_stop.take() {
                            prev.store(true, Ordering::SeqCst);
                        }
                        if let Some(prev_q) = active_queued_next.take() {
                            *prev_q.lock().unwrap() = None;
                        }
                        break;
                    }
                }
            }
        });

        Self {
            tx,
            snapshots: snap_rx,
            eq_state,
            spatial_state,
            lab_state,
            mix_config,
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn set_lab_config(
        &self,
        bit_perfect: bool,
        preamp_db: f32,
        loudness_contour: bool,
        loudness_norm: bool,
        crossfeed_enabled: bool,
        crossfeed_pct: u32,
        pitch_semitones: f32,
    ) {
        self.lab_state.set_config(
            bit_perfect,
            preamp_db,
            loudness_contour,
            loudness_norm,
            crossfeed_enabled,
            crossfeed_pct,
            pitch_semitones,
        );
    }

    pub fn lab_telemetry(&self) -> (f32, f32, f32, bool) {
        let (bpm, vocal, beat) = self.lab_state.telemetry();
        (bpm, vocal, beat, self.lab_state.is_bit_perfect())
    }

    pub fn set_eq_enabled(&self, enabled: bool) {
        self.eq_state.set_enabled(enabled);
    }

    pub fn set_eq_bands(&self, gains_db: &[f32], preamp_db: f32) {
        self.eq_state.set_bands(gains_db, preamp_db);
    }

    pub fn set_volume(&self, volume: f32) {
        self.eq_state.set_master_volume(volume);
    }

    #[allow(clippy::too_many_arguments)]
    pub fn set_spatial_config(
        &self,
        widening_enabled: bool,
        widening_3d_pct: u32,
        eight_d_enabled: bool,
        eight_d_speed_hz: f32,
        eight_d_depth_pct: u32,
        reverb_enabled: bool,
        reverb_mix_pct: u32,
        reverb_room_pct: u32,
        reverb_damp_pct: u32,
        mono_enabled: bool,
    ) {
        self.spatial_state.set_config(
            widening_enabled,
            widening_3d_pct,
            eight_d_enabled,
            eight_d_speed_hz,
            eight_d_depth_pct,
            reverb_enabled,
            reverb_mix_pct,
            reverb_room_pct,
            reverb_damp_pct,
            mono_enabled,
        );
    }

    pub fn set_mix_config(&self, gapless: bool, crossfade_ms: u32) {
        self.mix_config.set(gapless, crossfade_ms);
    }

    pub fn set_vocal_separator(
        &self,
        mode: u32,
        vocal_level_pct: u32,
        instrumental_level_pct: u32,
    ) {
        self.spatial_state
            .set_vocal_separator(mode, vocal_level_pct, instrumental_level_pct);
    }

    pub fn mix_config(&self) -> (bool, u32) {
        self.mix_config.get()
    }

    pub async fn send(&self, cmd: EngineCommand) {
        let _ = self.tx.send(cmd).await;
    }
}

enum TrackDecoder {
    Symphonia(Box<dyn symphonia::core::codecs::Decoder>),
    Opus {
        dec: Box<opus_pure::OpusDecoder>,
        channels: usize,
        out_buf: Vec<f32>,
    },
}

struct DecodedTrack {
    format: Box<dyn symphonia::core::formats::FormatReader>,
    track_id: u32,
    src_channels: usize,
    out_channels: u16,
    decoder: TrackDecoder,
    resampler: Option<FftFixedInOut<f32>>,
    pending_planar: Vec<Vec<f32>>,
    sample_buf: Option<SampleBuffer<f32>>,
    report: AudioFormatReport,
    duration_ms: Option<u64>,
}

impl DecodedTrack {
    fn open(
        candidate: &StreamCandidate,
        duration_ms: Option<u64>,
        refresher: Option<UrlRefresher>,
        fetcher: Arc<dyn RangeFetcher>,
        out_rate: u32,
        out_channels: u16,
        output_device: String,
    ) -> Result<Self, String> {
        let source = RecoverableRangeSource::open(
            fetcher,
            candidate.url.clone(),
            candidate.headers.clone(),
            refresher,
        )
        .map_err(|e| e.to_string())?;

        let mut hint = Hint::new();
        match candidate.container {
            sfy_domain::Container::Mp4 => {
                hint.with_extension("mp4");
            }
            sfy_domain::Container::Mp3 => {
                hint.with_extension("mp3");
            }
            sfy_domain::Container::Flac => {
                hint.with_extension("flac");
            }
            sfy_domain::Container::Wav => {
                hint.with_extension("wav");
            }
            sfy_domain::Container::Ogg => {
                hint.with_extension("ogg");
            }
            sfy_domain::Container::Webm => {
                hint.with_extension("webm");
            }
            sfy_domain::Container::Unknown => {
                if candidate.url.contains(".mp4") || candidate.url.contains(".m4a") {
                    hint.with_extension("mp4");
                } else if candidate.url.contains(".mp3") {
                    hint.with_extension("mp3");
                } else if candidate.url.contains(".flac") {
                    hint.with_extension("flac");
                } else if candidate.url.contains(".wav") {
                    hint.with_extension("wav");
                } else if candidate.url.contains(".ogg") {
                    hint.with_extension("ogg");
                } else if candidate.url.contains("webm") {
                    hint.with_extension("webm");
                }
            }
        }

        let mss = MediaSourceStream::new(Box::new(source), Default::default());
        let probed = symphonia::default::get_probe()
            .format(
                &hint,
                mss,
                &FormatOptions::default(),
                &MetadataOptions::default(),
            )
            .map_err(|e| format!("probe failed: {e}"))?;

        let format = probed.format;
        let track = format
            .default_track()
            .cloned()
            .ok_or_else(|| "no default audio track".to_string())?;

        let is_opus = track.codec_params.codec == symphonia::core::codecs::CODEC_TYPE_OPUS;
        let src_rate = if is_opus {
            48_000
        } else {
            track.codec_params.sample_rate.unwrap_or(44_100)
        };
        let src_channels = if is_opus {
            track
                .codec_params
                .channels
                .map(|c| c.count())
                .unwrap_or(2)
                .clamp(1, 2)
        } else {
            track.codec_params.channels.map(|c| c.count()).unwrap_or(2)
        };
        let decoder = if is_opus {
            let dec = opus_pure::OpusDecoder::new(48_000, src_channels)
                .map_err(|e| format!("opus decoder init: {e:?}"))?;
            TrackDecoder::Opus {
                dec: Box::new(dec),
                channels: src_channels,
                out_buf: vec![0.0f32; 5760 * src_channels],
            }
        } else {
            let dec = symphonia::default::get_codecs()
                .make(&track.codec_params, &DecoderOptions::default())
                .map_err(|e| format!("decoder init: {e}"))?;
            TrackDecoder::Symphonia(dec)
        };

        let resampled = src_rate != out_rate;
        let resampler = if resampled {
            FftFixedInOut::<f32>::new(
                src_rate as usize,
                out_rate as usize,
                1024,
                out_channels as usize,
            )
            .ok()
        } else {
            None
        };

        let report = AudioFormatReport {
            source_codec: candidate.codec,
            source_bitrate_kbps: candidate.bitrate_kbps,
            bitrate_source: candidate.bitrate_source,
            source_sample_rate_hz: src_rate,
            source_bit_depth: candidate
                .bit_depth
                .or_else(|| track.codec_params.bits_per_sample.map(|b| b as u8)),
            decoded_pcm_format: "f32 interleaved PCM".into(),
            output_sample_rate_hz: out_rate,
            output_channels: out_channels,
            output_device,
            resampled,
        };

        Ok(Self {
            format,
            track_id: track.id,
            src_channels,
            out_channels,
            decoder,
            resampler,
            pending_planar: vec![Vec::new(); out_channels as usize],
            sample_buf: None,
            report,
            duration_ms,
        })
    }

    fn seek(&mut self, target_ms: u64) -> bool {
        let secs = target_ms / 1000;
        let frac = (target_ms % 1000) as f64 / 1000.0;
        let ok = self
            .format
            .seek(
                SeekMode::Accurate,
                SeekTo::Time {
                    time: Time::new(secs, frac),
                    track_id: Some(self.track_id),
                },
            )
            .or_else(|_| {
                self.format.seek(
                    SeekMode::Coarse,
                    SeekTo::Time {
                        time: Time::new(secs, frac),
                        track_id: Some(self.track_id),
                    },
                )
            })
            .is_ok();
        if ok {
            match &mut self.decoder {
                TrackDecoder::Symphonia(dec) => dec.reset(),
                TrackDecoder::Opus { dec, channels, .. } => {
                    if let Ok(fresh) = opus_pure::OpusDecoder::new(48_000, *channels) {
                        **dec = fresh;
                    }
                }
            }
            for ch in &mut self.pending_planar {
                ch.clear();
            }
        }
        ok
    }

    /// Decode the next chunk of interleaved `f32` PCM at `(out_rate, out_channels)` with EQ applied.
    /// Returns `Ok(None)` on EOF.
    fn next_pcm_chunk(&mut self, stop: &AtomicBool) -> Result<Option<Vec<f32>>, String> {
        while !stop.load(Ordering::Relaxed) {
            let packet = match self.format.next_packet() {
                Ok(p) => p,
                Err(symphonia::core::errors::Error::IoError(ref io_err))
                    if io_err.kind() == std::io::ErrorKind::UnexpectedEof =>
                {
                    return Ok(None);
                }
                Err(e) => return Err(format!("demux error: {e}")),
            };
            if packet.track_id() != self.track_id {
                continue;
            }

            let src_ch = self.src_channels;
            let frames: usize;
            let interleaved_slice: &[f32];
            match &mut self.decoder {
                TrackDecoder::Symphonia(dec) => {
                    let decoded = match dec.decode(&packet) {
                        Ok(d) => d,
                        Err(symphonia::core::errors::Error::DecodeError(_)) => continue,
                        Err(e) => return Err(format!("decode error: {e}")),
                    };
                    let spec = *decoded.spec();
                    frames = decoded.frames();
                    let sb = self
                        .sample_buf
                        .get_or_insert_with(|| SampleBuffer::<f32>::new(frames as u64, spec));
                    if sb.capacity() < frames * src_ch {
                        *sb = SampleBuffer::<f32>::new(frames as u64, spec);
                    }
                    sb.copy_interleaved_ref(decoded);
                    interleaved_slice = sb.samples();
                }
                TrackDecoder::Opus {
                    dec,
                    channels,
                    out_buf,
                } => {
                    let pkt = packet.buf();
                    if pkt.is_empty() {
                        continue;
                    }
                    match dec.decode(pkt, 5760, out_buf) {
                        Ok(decoded_frames) if decoded_frames > 0 => {
                            frames = decoded_frames;
                            interleaved_slice = &out_buf[..decoded_frames * (*channels)];
                        }
                        Ok(_) => continue,
                        Err(_) => continue,
                    }
                }
            }

            if let Some(ref mut rs) = self.resampler {
                for frame_idx in 0..frames {
                    for (ch, ch_buf) in self
                        .pending_planar
                        .iter_mut()
                        .enumerate()
                        .take(self.out_channels as usize)
                    {
                        let mapped_ch = ch.min(src_ch - 1);
                        ch_buf.push(interleaved_slice[frame_idx * src_ch + mapped_ch]);
                    }
                }
                let chunk_frames = rs.input_frames_next();
                let mut out_interleaved = Vec::new();
                while self.pending_planar[0].len() >= chunk_frames && !stop.load(Ordering::Relaxed)
                {
                    let block: Vec<Vec<f32>> = self
                        .pending_planar
                        .iter_mut()
                        .map(|ch| ch.drain(..chunk_frames).collect())
                        .collect();
                    if let Ok(out_planar) = rs.process(&block, None) {
                        let out_frames = out_planar[0].len();
                        out_interleaved.reserve(out_frames * self.out_channels as usize);
                        for f in 0..out_frames {
                            for ch_vec in &out_planar {
                                out_interleaved.push(ch_vec[f]);
                            }
                        }
                    }
                }
                if !out_interleaved.is_empty() {
                    return Ok(Some(out_interleaved));
                }
            } else {
                let interleaved = interleaved_slice.to_vec();
                if !interleaved.is_empty() {
                    return Ok(Some(interleaved));
                }
            }
        }
        Ok(None)
    }
}

fn push_samples_to_ring(
    prod: &mut rtrb::Producer<f32>,
    samples: impl IntoIterator<Item = f32>,
    stop: &AtomicBool,
    paused: &AtomicBool,
    seek_pending: Option<&AtomicBool>,
) -> bool {
    let mut stalled_ms = 0u64;
    for s in samples {
        while prod.push(s).is_err() {
            if stop.load(Ordering::Relaxed) {
                return false;
            }
            if seek_pending.is_some_and(|sp| sp.load(Ordering::Relaxed)) {
                return true;
            }
            std::thread::sleep(Duration::from_millis(2));
            if paused.load(Ordering::Relaxed) {
                stalled_ms = 0;
            } else {
                stalled_ms += 2;
                if stalled_ms >= 15_000 {
                    return false;
                }
            }
        }
        stalled_ms = 0;
    }
    true
}

#[allow(clippy::too_many_arguments)]
fn run_decode_loop(
    candidate: StreamCandidate,
    duration_ms: Option<u64>,
    refresher: Option<UrlRefresher>,
    fetcher: Arc<dyn RangeFetcher>,
    sink_factory: SinkFactory,
    snap_tx: watch::Sender<PlaybackSnapshot>,
    stop: Arc<AtomicBool>,
    paused: Arc<AtomicBool>,
    seek_ms: Arc<AtomicU64>,
    seek_pending: Arc<AtomicBool>,
    eq_state: Arc<SharedEqState>,
    spatial_state: Arc<SharedSpatialState>,
    lab_state: Arc<SharedAudioLabState>,
    mix_config: Arc<SharedMixConfig>,
    queued_next: Arc<Mutex<Option<QueuedTrack>>>,
    track_seq: Arc<AtomicU64>,
) {
    if stop.load(Ordering::Relaxed) {
        return;
    }

    let mut sink = match sink_factory() {
        Ok(s) => s,
        Err(e) => {
            if !stop.load(Ordering::Relaxed) {
                snap_tx.send_modify(|s| {
                    s.status = PlaybackStatus::Error;
                    s.last_error = Some(e.to_string());
                });
            }
            return;
        }
    };

    let out_rate = sink.sample_rate_hz();
    let out_channels = sink.channels();
    let output_device = sink.device_name();

    let mut current = match DecodedTrack::open(
        &candidate,
        duration_ms,
        refresher,
        fetcher.clone(),
        out_rate,
        out_channels,
        output_device.clone(),
    ) {
        Ok(t) => t,
        Err(e) => {
            if !stop.load(Ordering::Relaxed) {
                snap_tx.send_modify(|s| {
                    s.status = PlaybackStatus::Error;
                    s.last_error = Some(e);
                });
            }
            return;
        }
    };

    if stop.load(Ordering::Relaxed) {
        return;
    }

    let ring_cap_samples = (out_rate as usize) * (out_channels as usize) * 4;
    let (mut prod, cons) = RingBuffer::<f32>::new(ring_cap_samples);
    let delivered_samples = Arc::new(AtomicU64::new(0));
    let seek_flush = Arc::new(AtomicBool::new(false));
    let mut base_seek_ms = 0u64;
    let mut skip_old_samples = 0u64;

    if stop.load(Ordering::Relaxed) {
        return;
    }

    if let Err(e) = sink.start(
        cons,
        delivered_samples.clone(),
        paused.clone(),
        seek_flush.clone(),
        eq_state,
        spatial_state,
        lab_state,
    ) {
        if !stop.load(Ordering::Relaxed) {
            snap_tx.send_modify(|s| {
                s.status = PlaybackStatus::Error;
                s.last_error = Some(e.to_string());
            });
        }
        return;
    }

    if stop.load(Ordering::Relaxed) {
        sink.stop();
        return;
    }

    snap_tx.send_modify(|s| {
        s.status = if paused.load(Ordering::Relaxed) {
            PlaybackStatus::Paused
        } else {
            PlaybackStatus::Playing
        };
        s.format_report = Some(current.report.clone());
        if current.duration_ms.is_some() {
            s.duration_ms = current.duration_ms;
        }
    });

    let mut tail_buf: VecDeque<f32> = VecDeque::new();

    'track_loop: while !stop.load(Ordering::Relaxed) {
        if seek_pending.swap(false, Ordering::SeqCst) {
            let target_ms = seek_ms.load(Ordering::SeqCst);
            if current.seek(target_ms) {
                seek_flush.store(true, Ordering::SeqCst);
                skip_old_samples = 0;
                delivered_samples.store(0, Ordering::SeqCst);
                base_seek_ms = target_ms;
                tail_buf.clear();
                let is_paused = paused.load(Ordering::Relaxed);
                snap_tx.send_modify(|s| {
                    s.position_ms = target_ms;
                    if !is_paused {
                        s.status = PlaybackStatus::Playing;
                    }
                });
            }
        }

        let (gapless, crossfade_ms) = mix_config.get();
        let target_tail_samples =
            ((out_rate as u64 * crossfade_ms as u64) / 1000) as usize * out_channels as usize;

        match current.next_pcm_chunk(&stop) {
            Ok(Some(chunk)) => {
                tail_buf.extend(chunk);
                if tail_buf.len() > target_tail_samples {
                    let excess = tail_buf.len() - target_tail_samples;
                    if !push_samples_to_ring(
                        &mut prod,
                        tail_buf.drain(..excess),
                        &stop,
                        &paused,
                        Some(&seek_pending),
                    ) && !stop.load(Ordering::Relaxed)
                    {
                        snap_tx.send_modify(|s| {
                            s.status = PlaybackStatus::Error;
                            s.last_error = Some("Audio output device stalled".into());
                        });
                        break 'track_loop;
                    }
                }

                // Update sample-accurate playback position from delivered output samples.
                if !stop.load(Ordering::Relaxed) {
                    let delivered = delivered_samples.load(Ordering::Relaxed);
                    let frames_delivered =
                        delivered.saturating_sub(skip_old_samples) / out_channels.max(1) as u64;
                    let pos_ms = base_seek_ms + (frames_delivered * 1000) / out_rate.max(1) as u64;
                    let cur_dur = current.duration_ms;
                    snap_tx.send_modify(|s| {
                        s.position_ms = pos_ms;
                        if cur_dur.is_some() {
                            s.duration_ms = cur_dur;
                        }
                    });
                }
            }
            Ok(None) => {
                if stop.load(Ordering::Relaxed) {
                    break;
                }
                let next_opt = if gapless || crossfade_ms > 0 {
                    queued_next.lock().unwrap().take()
                } else {
                    None
                };

                let Some(next) = next_opt else {
                    // No next track (or gapless+crossfade disabled): flush tail and finish.
                    push_samples_to_ring(&mut prod, tail_buf.drain(..), &stop, &paused, None);
                    // Detect premature mid-song CDN drops (UnexpectedEof far before end of track)
                    // so Dart transparently refreshes the stream URL and resumes instead of stopping.
                    let delivered = delivered_samples.load(Ordering::Relaxed);
                    let frames_delivered =
                        delivered.saturating_sub(skip_old_samples) / out_channels.max(1) as u64;
                    let pos_ms = base_seek_ms + (frames_delivered * 1000) / out_rate.max(1) as u64;
                    if !stop.load(Ordering::Relaxed) {
                        if let Some(dur_ms) = current.duration_ms {
                            if dur_ms > 20_000 && pos_ms + 10_000 < dur_ms {
                                snap_tx.send_modify(|s| {
                                    s.status = PlaybackStatus::Error;
                                    s.position_ms = pos_ms;
                                    s.last_error = Some(format!(
                                        "Stream ended prematurely at {pos_ms}ms / {dur_ms}ms"
                                    ));
                                });
                            }
                        }
                    }
                    break;
                };

                let next_open = DecodedTrack::open(
                    &next.candidate,
                    next.duration_ms,
                    next.refresher.clone(),
                    fetcher.clone(),
                    out_rate,
                    out_channels,
                    output_device.clone(),
                )
                .or_else(|_| {
                    // Single transient retry before abandoning Crossmix
                    DecodedTrack::open(
                        &next.candidate,
                        next.duration_ms,
                        next.refresher,
                        fetcher.clone(),
                        out_rate,
                        out_channels,
                        output_device.clone(),
                    )
                });
                let mut next_track = match next_open {
                    Ok(t) => t,
                    Err(_) => {
                        // Gracefully flush outgoing tail instead of aborting playback on crossmix open failure.
                        push_samples_to_ring(&mut prod, tail_buf.drain(..), &stop, &paused, None);
                        break;
                    }
                };

                let queued_in_ring = (ring_cap_samples as u64).saturating_sub(prod.slots() as u64);
                skip_old_samples = queued_in_ring;
                delivered_samples.store(0, Ordering::SeqCst);
                base_seek_ms = 0;

                if crossfade_ms > 0 && !tail_buf.is_empty() {
                    let ch = out_channels.max(1) as usize;
                    // Trim only true dead silence at the end of outgoing tail so vocals actually overlap.
                    let silence_thresh = 0.0018f32;
                    let min_keep = (((out_rate as usize) * 3) / 2 * ch).min(tail_buf.len());
                    while tail_buf.len() > min_keep {
                        let tail_peak = tail_buf
                            .iter()
                            .rev()
                            .take(ch * 64)
                            .fold(0.0f32, |acc, &v| acc.max(v.abs()));
                        if tail_peak < silence_thresh {
                            let drop_n = (ch * 64).min(tail_buf.len() - min_keep);
                            tail_buf.truncate(tail_buf.len() - drop_n);
                        } else {
                            break;
                        }
                    }

                    let mut incoming: VecDeque<f32> = VecDeque::new();
                    let mut incoming_failed = false;
                    let mut trimmed_lead = false;
                    while incoming.len() < tail_buf.len() && !stop.load(Ordering::Relaxed) {
                        match next_track.next_pcm_chunk(&stop) {
                            Ok(Some(c)) => {
                                if !trimmed_lead {
                                    // Skip leading silence frames so the incoming vocal/beat enters immediately during overlap.
                                    let first_audible = c.chunks_exact(ch).position(|fr| {
                                        fr.iter().any(|&s| s.abs() >= silence_thresh)
                                    });
                                    if let Some(pos) = first_audible {
                                        trimmed_lead = true;
                                        incoming.extend(&c[pos * ch..]);
                                    }
                                } else {
                                    incoming.extend(c);
                                }
                            }
                            Ok(None) => break,
                            Err(_) => {
                                incoming_failed = true;
                                break;
                            }
                        }
                    }

                    if incoming_failed && incoming.is_empty() {
                        // Do NOT bump track_seq or report Playing when incoming track failed to decode.
                        push_samples_to_ring(&mut prod, tail_buf.drain(..), &stop, &paused, None);
                        break;
                    }

                    let next_seq = track_seq.fetch_add(1, Ordering::SeqCst) + 1;
                    snap_tx.send_modify(|s| {
                        s.status = if paused.load(Ordering::Relaxed) {
                            PlaybackStatus::Paused
                        } else {
                            PlaybackStatus::Playing
                        };
                        s.position_ms = 0;
                        s.duration_ms = next_track.duration_ms;
                        s.format_report = Some(next_track.report.clone());
                        s.track_seq = next_seq;
                    });

                    let mix_frames = tail_buf.len().min(incoming.len()) / ch;
                    if mix_frames > 0 {
                        let mut mixed_out = Vec::with_capacity(mix_frames * ch);
                        // Gentle 1-pole bass-swap low-pass state on outgoing track during overlap
                        // so both tracks' vocals remain full and overlapping while sub-bass stays clean.
                        let lp_a =
                            1.0 - (-2.0 * std::f32::consts::PI * 190.0 / (out_rate as f32)).exp();
                        let mut out_lp = vec![0.0f32; ch];
                        for f in 0..mix_frames {
                            let t = (f as f32 + 0.5) / (mix_frames as f32);
                            // Mochy equal-power vocal-overlap S-curve:
                            // - Incoming vocals & groove enter strong over the first 58%
                            // - Outgoing vocals stay full strength through the first 42% so BOTH overlap
                            let in_phase = (t / 0.58).clamp(0.0, 1.0);
                            let out_phase = ((t - 0.42) / 0.58).clamp(0.0, 1.0);
                            let in_s = in_phase * in_phase * (3.0 - 2.0 * in_phase);
                            let out_s = out_phase * out_phase * (3.0 - 2.0 * out_phase);
                            let raw_in = (in_s * std::f32::consts::FRAC_PI_2).sin();
                            let raw_out = (out_s * std::f32::consts::FRAC_PI_2).cos();
                            // Overlap RMS headroom clamp prevents loud dual-chorus clipping
                            let power = raw_out * raw_out + raw_in * raw_in;
                            let headroom = if power > 1.0 { 1.0 / power.sqrt() } else { 1.0 };
                            let fade_out = raw_out * headroom;
                            let fade_in = raw_in * headroom;
                            // Progressively thin outgoing sub-bass past 35% of the transition
                            let bass_cut = ((t - 0.35) / 0.65).clamp(0.0, 1.0) * 0.78;
                            for lp in out_lp.iter_mut().take(ch) {
                                let a = tail_buf.pop_front().unwrap_or(0.0);
                                let b = incoming.pop_front().unwrap_or(0.0);
                                *lp += lp_a * (a - *lp);
                                let a_clean = a - *lp * bass_cut;
                                mixed_out
                                    .push((a_clean * fade_out + b * fade_in).clamp(-0.98, 0.98));
                            }
                        }
                        push_samples_to_ring(&mut prod, mixed_out, &stop, &paused, None);
                    }
                    // Flush any leftover outgoing tail (if incoming was shorter than crossmix).
                    if !tail_buf.is_empty() {
                        push_samples_to_ring(&mut prod, tail_buf.drain(..), &stop, &paused, None);
                    }
                    // Retain any leftover incoming samples in tail_buf for the new track.
                    tail_buf = incoming;
                } else {
                    let next_seq = track_seq.fetch_add(1, Ordering::SeqCst) + 1;
                    snap_tx.send_modify(|s| {
                        s.status = if paused.load(Ordering::Relaxed) {
                            PlaybackStatus::Paused
                        } else {
                            PlaybackStatus::Playing
                        };
                        s.position_ms = 0;
                        s.duration_ms = next_track.duration_ms;
                        s.format_report = Some(next_track.report.clone());
                        s.track_seq = next_seq;
                    });
                    // Pure gapless: flush any remaining samples and hand off with zero silence.
                    push_samples_to_ring(&mut prod, tail_buf.drain(..), &stop, &paused, None);
                }

                current = next_track;
            }
            Err(e) => {
                if !stop.load(Ordering::Relaxed) {
                    snap_tx.send_modify(|s| {
                        s.status = PlaybackStatus::Error;
                        s.last_error = Some(e);
                    });
                }
                break;
            }
        }
    }

    // Allow remaining ring-buffer samples to drain unless stopped.
    while !stop.load(Ordering::Relaxed) && prod.slots() < ring_cap_samples {
        let delivered = delivered_samples.load(Ordering::Relaxed);
        let frames_delivered =
            delivered.saturating_sub(skip_old_samples) / out_channels.max(1) as u64;
        let pos_ms = base_seek_ms + (frames_delivered * 1000) / out_rate.max(1) as u64;
        snap_tx.send_modify(|s| s.position_ms = pos_ms);
        if cons_empty_check(&prod, ring_cap_samples) {
            break;
        }
        std::thread::sleep(Duration::from_millis(10));
    }

    sink.stop();
    if !stop.load(Ordering::Relaxed) {
        snap_tx.send_modify(|s| {
            if s.status != PlaybackStatus::Error {
                s.status = PlaybackStatus::Stopped;
            }
        });
    }
}

fn cons_empty_check(prod: &rtrb::Producer<f32>, capacity: usize) -> bool {
    prod.slots() >= capacity
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::source::FetchError;
    use std::io::{Read, Seek, SeekFrom};
    use std::sync::atomic::AtomicUsize;

    /// Build a minimal valid 1-second 44100 Hz stereo 16-bit PCM WAV in memory.
    fn make_test_wav(seconds: u32, sample_rate: u32) -> Vec<u8> {
        let num_channels = 2u16;
        let bits_per_sample = 16u16;
        let num_samples = sample_rate * seconds * num_channels as u32;
        let data_size = num_samples * 2;
        let mut out = Vec::with_capacity(44 + data_size as usize);
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&(36 + data_size).to_le_bytes());
        out.extend_from_slice(b"WAVEfmt ");
        out.extend_from_slice(&16u32.to_le_bytes());
        out.extend_from_slice(&1u16.to_le_bytes()); // PCM
        out.extend_from_slice(&num_channels.to_le_bytes());
        out.extend_from_slice(&sample_rate.to_le_bytes());
        let byte_rate = sample_rate * num_channels as u32 * 2;
        out.extend_from_slice(&byte_rate.to_le_bytes());
        out.extend_from_slice(&(num_channels * 2).to_le_bytes());
        out.extend_from_slice(&bits_per_sample.to_le_bytes());
        out.extend_from_slice(b"data");
        out.extend_from_slice(&data_size.to_le_bytes());
        for i in 0..num_samples {
            let val = ((i % 100) as i16) * 100;
            out.extend_from_slice(&val.to_le_bytes());
        }
        out
    }

    struct FaultInjectingFetcher {
        bytes: Vec<u8>,
        fail_first_with_403: AtomicBool,
        transient_drops_left: AtomicUsize,
    }

    impl RangeFetcher for FaultInjectingFetcher {
        fn content_length(
            &self,
            url: &str,
            _headers: &[(String, String)],
        ) -> Result<Option<u64>, FetchError> {
            if url.contains("expired") && self.fail_first_with_403.swap(false, Ordering::SeqCst) {
                return Err(FetchError::ExpiredOrForbidden(403));
            }
            Ok(Some(self.bytes.len() as u64))
        }

        fn fetch_range(
            &self,
            url: &str,
            _headers: &[(String, String)],
            start: u64,
            end_inclusive: u64,
        ) -> Result<Vec<u8>, FetchError> {
            if url.contains("expired") {
                return Err(FetchError::ExpiredOrForbidden(403));
            }
            if self.transient_drops_left.load(Ordering::SeqCst) > 0 {
                self.transient_drops_left.fetch_sub(1, Ordering::SeqCst);
                return Err(FetchError::Transient("simulated network drop".into()));
            }
            let s = start as usize;
            let e = (end_inclusive as usize + 1).min(self.bytes.len());
            Ok(self.bytes[s..e].to_vec())
        }
    }

    #[test]
    fn url_refresh_and_network_drop_recovery() {
        let wav = make_test_wav(1, 44_100);
        let fetcher = Arc::new(FaultInjectingFetcher {
            bytes: wav.clone(),
            fail_first_with_403: AtomicBool::new(true),
            transient_drops_left: AtomicUsize::new(2),
        });
        let refresher: UrlRefresher =
            Arc::new(|| Ok(("https://fresh.invalid/test.wav".into(), vec![])));
        let mut src = RecoverableRangeSource::open(
            fetcher,
            "https://expired.invalid/test.wav".into(),
            vec![],
            Some(refresher),
        )
        .unwrap();

        let mut read_back = Vec::new();
        src.read_to_end(&mut read_back).unwrap();
        assert_eq!(read_back, wav);
        assert_eq!(src.refresh_count, 1);
        assert_eq!(src.retry_count, 2);

        // Seek accuracy check
        src.seek(SeekFrom::Start(44)).unwrap();
        let mut four = [0u8; 4];
        src.read_exact(&mut four).unwrap();
        assert_eq!(four, wav[44..48]);
    }

    #[tokio::test]
    async fn engine_plays_and_resamples_with_fake_output() {
        let wav = make_test_wav(1, 44_100);
        let fetcher = Arc::new(FaultInjectingFetcher {
            bytes: wav,
            fail_first_with_403: AtomicBool::new(false),
            transient_drops_left: AtomicUsize::new(0),
        });
        let captured = Arc::new(std::sync::Mutex::new(Vec::<f32>::new()));
        let captured_clone = captured.clone();

        let sink_factory: SinkFactory = Arc::new(move || {
            let mut s = FakeSink::new(48_000, 2);
            s.captured = captured_clone.clone();
            Ok(Box::new(s))
        });

        let handle = EngineHandle::spawn(fetcher, sink_factory);
        let cand = StreamCandidate {
            url: "https://fresh.invalid/test.wav".into(),
            expires_at_unix: None,
            codec: Codec::Pcm,
            container: sfy_domain::Container::Wav,
            bitrate_kbps: Some(1411),
            bitrate_source: BitrateSource::Measured,
            sample_rate_hz: Some(44_100),
            bit_depth: Some(16),
            headers: vec![],
            needs_refresh: false,
        };
        handle
            .send(EngineCommand::LoadAndPlay {
                candidate: cand,
                duration_ms: Some(1000),
                refresher: None,
            })
            .await;

        let mut saw_playing = false;
        let mut saw_resampled = false;
        for _ in 0..40 {
            let snap = handle.snapshots.borrow().clone();
            if snap.status == PlaybackStatus::Playing || !captured.lock().unwrap().is_empty() {
                saw_playing = true;
            }
            if let Some(rep) = snap.format_report {
                saw_resampled = rep.resampled && rep.output_sample_rate_hz == 48_000;
            }
            if saw_playing && saw_resampled && snap.status == PlaybackStatus::Stopped {
                break;
            }
            tokio::time::sleep(Duration::from_millis(25)).await;
        }
        assert!(saw_playing);
        assert!(saw_resampled);
        assert!(!captured.lock().unwrap().is_empty());
        handle.send(EngineCommand::Shutdown).await;
    }

    fn make_wav_candidate(url: &str, sample_rate_hz: u32) -> StreamCandidate {
        StreamCandidate {
            url: url.into(),
            expires_at_unix: None,
            codec: Codec::Pcm,
            container: sfy_domain::Container::Wav,
            bitrate_kbps: Some(1536),
            bitrate_source: BitrateSource::Measured,
            sample_rate_hz: Some(sample_rate_hz),
            bit_depth: Some(16),
            headers: vec![],
            needs_refresh: false,
        }
    }

    #[tokio::test]
    async fn gapless_transition_has_zero_silence_gap() {
        let wav = make_test_wav(1, 48_000);
        let single_track_samples = 48_000usize * 2;
        let fetcher = Arc::new(FaultInjectingFetcher {
            bytes: wav,
            fail_first_with_403: AtomicBool::new(false),
            transient_drops_left: AtomicUsize::new(0),
        });
        let captured = Arc::new(Mutex::new(Vec::<f32>::new()));
        let captured_clone = captured.clone();

        let sink_factory: SinkFactory = Arc::new(move || {
            let mut s = FakeSink::new(48_000, 2);
            s.captured = captured_clone.clone();
            Ok(Box::new(s))
        });

        let handle = EngineHandle::spawn(fetcher, sink_factory);
        handle.set_mix_config(true, 0);
        assert_eq!(handle.mix_config(), (true, 0));

        let cand1 = make_wav_candidate("https://fresh.invalid/track1.wav", 48_000);
        let cand2 = make_wav_candidate("https://fresh.invalid/track2.wav", 48_000);

        handle
            .send(EngineCommand::LoadAndPlay {
                candidate: cand1,
                duration_ms: Some(1000),
                refresher: None,
            })
            .await;
        handle
            .send(EngineCommand::QueueNext {
                candidate: cand2,
                duration_ms: Some(1000),
                refresher: None,
            })
            .await;

        let mut saw_playing = false;
        let mut saw_stopped_before_second = false;
        for _ in 0..80 {
            let snap = handle.snapshots.borrow().clone();
            let len = captured.lock().unwrap().len();
            if snap.status == PlaybackStatus::Playing || len > 0 {
                saw_playing = true;
            }
            if saw_playing && snap.status == PlaybackStatus::Stopped {
                if len < single_track_samples * 2 {
                    saw_stopped_before_second = true;
                }
                break;
            }
            tokio::time::sleep(Duration::from_millis(25)).await;
        }
        handle.send(EngineCommand::Shutdown).await;

        let samples = captured.lock().unwrap().clone();
        assert!(saw_playing);
        assert!(
            !saw_stopped_before_second,
            "must not emit Stopped between gapless tracks"
        );
        assert_eq!(samples.len(), single_track_samples * 2);

        // Check around the track boundary for any consecutive zero-silence run.
        let boundary = single_track_samples;
        let window = &samples[boundary - 200..boundary + 200];
        let max_zero_run = window
            .split(|&s| s.abs() > 1e-6)
            .map(|run| run.len())
            .max()
            .unwrap_or(0);
        assert!(
            max_zero_run <= 2,
            "unexpected silence gap at boundary: max_zero_run={max_zero_run}"
        );
    }

    #[tokio::test]
    async fn crossfade_blends_outgoing_and_incoming_without_clipping() {
        let wav = make_test_wav(1, 48_000);
        let single_track_samples = 48_000usize * 2;
        let fetcher = Arc::new(FaultInjectingFetcher {
            bytes: wav,
            fail_first_with_403: AtomicBool::new(false),
            transient_drops_left: AtomicUsize::new(0),
        });
        let captured = Arc::new(Mutex::new(Vec::<f32>::new()));
        let captured_clone = captured.clone();

        let sink_factory: SinkFactory = Arc::new(move || {
            let mut s = FakeSink::new(48_000, 2);
            s.captured = captured_clone.clone();
            Ok(Box::new(s))
        });

        let handle = EngineHandle::spawn(fetcher, sink_factory);
        handle.set_mix_config(true, 200);
        assert_eq!(handle.mix_config(), (true, 200));

        // Also verify clamping to 12000ms.
        handle.set_mix_config(true, 99_999);
        assert_eq!(handle.mix_config(), (true, 15_000));
        handle.set_mix_config(true, 200);

        let cand1 = make_wav_candidate("https://fresh.invalid/track1.wav", 48_000);
        let cand2 = make_wav_candidate("https://fresh.invalid/track2.wav", 48_000);

        handle
            .send(EngineCommand::LoadAndPlay {
                candidate: cand1,
                duration_ms: Some(1000),
                refresher: None,
            })
            .await;
        handle
            .send(EngineCommand::QueueNext {
                candidate: cand2,
                duration_ms: Some(1000),
                refresher: None,
            })
            .await;

        let mut saw_playing = false;
        for _ in 0..80 {
            let snap = handle.snapshots.borrow().clone();
            if snap.status == PlaybackStatus::Playing || !captured.lock().unwrap().is_empty() {
                saw_playing = true;
            }
            if saw_playing && snap.status == PlaybackStatus::Stopped {
                break;
            }
            tokio::time::sleep(Duration::from_millis(25)).await;
        }
        handle.send(EngineCommand::Shutdown).await;

        let samples = captured.lock().unwrap().clone();
        assert!(saw_playing);
        let expected_crossfade_samples = (48_000usize * 200 / 1000) * 2;
        let expected_len = single_track_samples * 2 - expected_crossfade_samples;
        assert!(
            samples.len().abs_diff(expected_len) <= 128,
            "crossfaded output should overlap by ~200ms (got {}, expected ~{})",
            samples.len(),
            expected_len
        );
        assert!(
            samples
                .iter()
                .all(|s| s.is_finite() && (-1.0..=1.0).contains(s)),
            "crossfade output clipped outside [-1.0, 1.0]"
        );
    }

    #[tokio::test]
    #[ignore]
    async fn live_decodes_ytmusic_m4a_range_stream() {
        let out = std::process::Command::new("yt-dlp")
            .args([
                "-f",
                "140",
                "-g",
                "--no-playlist",
                "--no-warnings",
                "https://music.youtube.com/watch?v=5U5Ru0nTiUM",
            ])
            .output()
            .expect("yt-dlp");
        assert!(out.status.success());
        let url = String::from_utf8_lossy(&out.stdout).trim().to_string();
        assert!(!url.is_empty());

        let captured = Arc::new(std::sync::Mutex::new(Vec::<f32>::new()));
        let captured_clone = captured.clone();
        let fetcher = Arc::new(ReqwestRangeFetcher::new());
        let sink_factory: SinkFactory = Arc::new(move || {
            let mut s = FakeSink::new(48_000, 2);
            s.captured = captured_clone.clone();
            Ok(Box::new(s))
        });

        let handle = EngineHandle::spawn(fetcher, sink_factory);
        let cand = StreamCandidate {
            url,
            expires_at_unix: None,
            codec: Codec::Aac,
            container: sfy_domain::Container::Mp4,
            bitrate_kbps: Some(130),
            bitrate_source: BitrateSource::Declared,
            sample_rate_hz: Some(44_100),
            bit_depth: None,
            headers: vec![],
            needs_refresh: true,
        };
        handle
            .send(EngineCommand::LoadAndPlay {
                candidate: cand,
                duration_ms: Some(280_000),
                refresher: None,
            })
            .await;

        let mut saw_playing = false;
        let mut last_err = None;
        for _ in 0..80 {
            let snap = handle.snapshots.borrow().clone();
            if snap.status == PlaybackStatus::Error {
                last_err = snap.last_error.clone();
                break;
            }
            if snap.status == PlaybackStatus::Playing && captured.lock().unwrap().len() > 4096 {
                saw_playing = true;
                break;
            }
            tokio::time::sleep(Duration::from_millis(50)).await;
        }
        handle.send(EngineCommand::Shutdown).await;
        assert!(
            saw_playing,
            "expected live m4a playback, err={last_err:?}, samples={}",
            captured.lock().unwrap().len()
        );
    }
}
