//! Single-actor playback engine, Symphonia decoder + rubato resampler,
//! lock-free `rtrb` ring buffer, and sample-accurate position tracking.

pub mod source;

use crate::source::{RangeFetcher, RecoverableRangeSource, ReqwestRangeFetcher, UrlRefresher};
use rtrb::RingBuffer;
use rubato::{FftFixedInOut, Resampler};
use serde::{Deserialize, Serialize};
use sfy_domain::{BitrateSource, Codec, StreamCandidate};
use sfy_dsp::{Equalizer14, SharedEqState};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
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
    ) -> Result<(), EngineError> {
        self.stop_flag.store(false, Ordering::SeqCst);
        let stop = self.stop_flag.clone();
        let captured = self.captured.clone();
        self.worker = Some(std::thread::spawn(move || {
            while !stop.load(Ordering::Relaxed) {
                if paused.load(Ordering::Relaxed) {
                    std::thread::sleep(Duration::from_millis(5));
                    continue;
                }
                let mut drained = 0u64;
                while let Ok(s) = consumer.pop() {
                    captured.lock().unwrap().push(s);
                    drained += 1;
                }
                if drained > 0 {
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
        mut consumer: rtrb::Consumer<f32>,
        delivered_samples: Arc<AtomicU64>,
        paused: Arc<AtomicBool>,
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
                let config = cpal::StreamConfig {
                    channels,
                    sample_rate: cpal::SampleRate(sample_rate),
                    buffer_size: cpal::BufferSize::Default,
                };
                let stream = device
                    .build_output_stream(
                        &config,
                        move |data: &mut [f32], _| {
                            // Real-time safe callback: zero allocations, zero locks, zero IO.
                            if paused.load(Ordering::Relaxed) {
                                data.fill(0.0);
                                return;
                            }
                            let mut count = 0u64;
                            for sample in data.iter_mut() {
                                match consumer.pop() {
                                    Ok(v) => {
                                        *sample = v;
                                        count += 1;
                                    }
                                    Err(_) => *sample = 0.0,
                                }
                            }
                            delivered_samples.fetch_add(count, Ordering::Relaxed);
                        },
                        |err| tracing::error!(error = %err, "cpal output stream error"),
                        None,
                    )
                    .map_err(|e| EngineError::Output(e.to_string()))?;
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

pub enum EngineCommand {
    LoadAndPlay {
        candidate: StreamCandidate,
        duration_ms: Option<u64>,
        refresher: Option<UrlRefresher>,
    },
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
        let worker_eq = eq_state.clone();

        tokio::spawn(async move {
            let mut active_stop: Option<Arc<AtomicBool>> = None;
            let mut active_paused: Option<Arc<AtomicBool>> = None;
            let mut active_seek: Option<Arc<AtomicU64>> = None;
            let mut active_seek_pending: Option<Arc<AtomicBool>> = None;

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
                        let stop = Arc::new(AtomicBool::new(false));
                        let paused = Arc::new(AtomicBool::new(false));
                        let seek_ms = Arc::new(AtomicU64::new(0));
                        let seek_pending = Arc::new(AtomicBool::new(false));
                        active_stop = Some(stop.clone());
                        active_paused = Some(paused.clone());
                        active_seek = Some(seek_ms.clone());
                        active_seek_pending = Some(seek_pending.clone());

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
                        });

                        let eq_for_worker = worker_eq.clone();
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
                            );
                        });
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
                        }
                    }
                    EngineCommand::Stop => {
                        if let Some(prev) = active_stop.take() {
                            prev.store(true, Ordering::SeqCst);
                        }
                        let _ = snap_tx.send(PlaybackSnapshot::default());
                    }
                    EngineCommand::Shutdown => {
                        if let Some(prev) = active_stop.take() {
                            prev.store(true, Ordering::SeqCst);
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
        }
    }

    pub fn set_eq_bands(&self, gains_db: &[f32], preamp_db: f32) {
        self.eq_state.set_bands(gains_db, preamp_db);
    }

    pub async fn send(&self, cmd: EngineCommand) {
        let _ = self.tx.send(cmd).await;
    }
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
) {
    let source = match RecoverableRangeSource::open(
        fetcher,
        candidate.url.clone(),
        candidate.headers.clone(),
        refresher,
    ) {
        Ok(s) => s,
        Err(e) => {
            snap_tx.send_modify(|s| {
                s.status = PlaybackStatus::Error;
                s.last_error = Some(e.to_string());
            });
            return;
        }
    };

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
            }
        }
    }

    let mss = MediaSourceStream::new(Box::new(source), Default::default());
    let probed = match symphonia::default::get_probe().format(
        &hint,
        mss,
        &FormatOptions::default(),
        &MetadataOptions::default(),
    ) {
        Ok(p) => p,
        Err(e) => {
            snap_tx.send_modify(|s| {
                s.status = PlaybackStatus::Error;
                s.last_error = Some(format!("probe failed: {e}"));
            });
            return;
        }
    };

    let mut format = probed.format;
    let Some(track) = format.default_track().cloned() else {
        snap_tx.send_modify(|s| {
            s.status = PlaybackStatus::Error;
            s.last_error = Some("no default audio track".into());
        });
        return;
    };

    let src_rate = track.codec_params.sample_rate.unwrap_or(44_100);
    let src_channels = track.codec_params.channels.map(|c| c.count()).unwrap_or(2);
    let mut decoder = match symphonia::default::get_codecs()
        .make(&track.codec_params, &DecoderOptions::default())
    {
        Ok(d) => d,
        Err(e) => {
            snap_tx.send_modify(|s| {
                s.status = PlaybackStatus::Error;
                s.last_error = Some(format!("decoder init: {e}"));
            });
            return;
        }
    };

    let mut sink = match sink_factory() {
        Ok(s) => s,
        Err(e) => {
            snap_tx.send_modify(|s| {
                s.status = PlaybackStatus::Error;
                s.last_error = Some(e.to_string());
            });
            return;
        }
    };

    let out_rate = sink.sample_rate_hz();
    let out_channels = sink.channels();
    let resampled = src_rate != out_rate;
    let mut resampler = if resampled {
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

    let (mut prod, cons) = RingBuffer::<f32>::new(out_rate as usize * out_channels as usize * 2);
    let ring_cap_samples = (out_rate as u64) * (out_channels as u64) * 2;
    let delivered_samples = Arc::new(AtomicU64::new(0));
    let mut base_seek_ms = 0u64;
    let mut skip_old_samples = 0u64;

    if let Err(e) = sink.start(cons, delivered_samples.clone(), paused.clone()) {
        snap_tx.send_modify(|s| {
            s.status = PlaybackStatus::Error;
            s.last_error = Some(e.to_string());
        });
        return;
    }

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
        output_device: sink.device_name(),
        resampled,
    };

    snap_tx.send_modify(|s| {
        s.status = if paused.load(Ordering::Relaxed) {
            PlaybackStatus::Paused
        } else {
            PlaybackStatus::Playing
        };
        s.format_report = Some(report);
    });

    let mut sample_buf: Option<SampleBuffer<f32>> = None;
    let mut pending_planar: Vec<Vec<f32>> = vec![Vec::new(); out_channels as usize];
    let mut eq = Equalizer14::new(out_rate, out_channels);

    while !stop.load(Ordering::Relaxed) {
        if seek_pending.swap(false, Ordering::SeqCst) {
            let target_ms = seek_ms.load(Ordering::SeqCst);
            let secs = target_ms / 1000;
            let frac = (target_ms % 1000) as f64 / 1000.0;
            if format
                .seek(
                    SeekMode::Accurate,
                    SeekTo::Time {
                        time: Time::new(secs, frac),
                        track_id: Some(track.id),
                    },
                )
                .is_ok()
            {
                decoder.reset();
                let old_queued = ring_cap_samples.saturating_sub(prod.slots() as u64);
                skip_old_samples = old_queued;
                delivered_samples.store(0, Ordering::SeqCst);
                base_seek_ms = target_ms;
                for ch in &mut pending_planar {
                    ch.clear();
                }
            }
        }

        let packet = match format.next_packet() {
            Ok(p) => p,
            Err(symphonia::core::errors::Error::IoError(ref io_err))
                if io_err.kind() == std::io::ErrorKind::UnexpectedEof =>
            {
                break;
            }
            Err(e) => {
                snap_tx.send_modify(|s| {
                    s.status = PlaybackStatus::Error;
                    s.last_error = Some(format!("demux error: {e}"));
                });
                break;
            }
        };
        if packet.track_id() != track.id {
            continue;
        }

        let decoded = match decoder.decode(&packet) {
            Ok(d) => d,
            Err(symphonia::core::errors::Error::DecodeError(_)) => continue,
            Err(e) => {
                snap_tx.send_modify(|s| {
                    s.status = PlaybackStatus::Error;
                    s.last_error = Some(format!("decode error: {e}"));
                });
                break;
            }
        };

        let spec = *decoded.spec();
        let frames = decoded.frames();
        let sb = sample_buf.get_or_insert_with(|| SampleBuffer::<f32>::new(frames as u64, spec));
        if sb.capacity() < frames * src_channels {
            *sb = SampleBuffer::<f32>::new(frames as u64, spec);
        }
        sb.copy_interleaved_ref(decoded);
        eq.sync_from(&eq_state);

        if let Some(ref mut rs) = resampler {
            for frame_idx in 0..frames {
                for (ch, ch_buf) in pending_planar
                    .iter_mut()
                    .enumerate()
                    .take(out_channels as usize)
                {
                    let src_ch = ch.min(src_channels - 1);
                    ch_buf.push(sb.samples()[frame_idx * src_channels + src_ch]);
                }
            }
            let chunk_frames = rs.input_frames_next();
            while pending_planar[0].len() >= chunk_frames && !stop.load(Ordering::Relaxed) {
                let block: Vec<Vec<f32>> = pending_planar
                    .iter_mut()
                    .map(|ch| ch.drain(..chunk_frames).collect())
                    .collect();
                if let Ok(out_planar) = rs.process(&block, None) {
                    let out_frames = out_planar[0].len();
                    let mut interleaved = Vec::with_capacity(out_frames * out_channels as usize);
                    for f in 0..out_frames {
                        for ch_vec in &out_planar {
                            interleaved.push(ch_vec[f]);
                        }
                    }
                    eq.process_interleaved(&mut interleaved);
                    for s in interleaved {
                        while prod.push(s).is_err() {
                            if stop.load(Ordering::Relaxed) {
                                break;
                            }
                            std::thread::sleep(Duration::from_millis(2));
                        }
                    }
                }
            }
        } else {
            let mut interleaved = sb.samples().to_vec();
            eq.process_interleaved(&mut interleaved);
            for s in interleaved {
                while prod.push(s).is_err() {
                    if stop.load(Ordering::Relaxed) {
                        break;
                    }
                    std::thread::sleep(Duration::from_millis(2));
                }
            }
        }

        // Update sample-accurate playback position from delivered output samples.
        let delivered = delivered_samples.load(Ordering::Relaxed);
        let frames_delivered =
            delivered.saturating_sub(skip_old_samples) / out_channels.max(1) as u64;
        let pos_ms = base_seek_ms + (frames_delivered * 1000) / out_rate.max(1) as u64;
        snap_tx.send_modify(|s| {
            s.position_ms = pos_ms;
            if duration_ms.is_some() {
                s.duration_ms = duration_ms;
            }
        });
    }

    // Allow remaining ring-buffer samples to drain unless stopped.
    while !stop.load(Ordering::Relaxed)
        && prod.slots() < out_rate as usize * out_channels as usize * 2
    {
        let delivered = delivered_samples.load(Ordering::Relaxed);
        let frames_delivered =
            delivered.saturating_sub(skip_old_samples) / out_channels.max(1) as u64;
        let pos_ms = base_seek_ms + (frames_delivered * 1000) / out_rate.max(1) as u64;
        snap_tx.send_modify(|s| s.position_ms = pos_ms);
        if cons_empty_check(&prod, out_rate as usize * out_channels as usize * 2) {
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
