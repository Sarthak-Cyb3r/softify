//! Modular real-time-safe DSP effects: 14-band peaking biquad equalizer + preamp.

use std::f32::consts::PI;
use std::sync::atomic::{AtomicBool, AtomicI32, AtomicU32, AtomicU64, Ordering};

pub const EQ_BAND_FREQS_HZ: [f32; 14] = [
    32.0, 64.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 3000.0, 4000.0, 6000.0, 8000.0, 10000.0,
    12000.0, 16000.0,
];

/// Lock-free atomic EQ parameters shared between UI/app and the audio thread.
pub struct SharedEqState {
    enabled: AtomicBool,
    gains_mdb: [AtomicI32; 14],
    preamp_mdb: AtomicI32,
    version: AtomicU64,
}

impl Default for SharedEqState {
    fn default() -> Self {
        Self::new()
    }
}

impl SharedEqState {
    pub fn new() -> Self {
        Self {
            enabled: AtomicBool::new(true),
            gains_mdb: std::array::from_fn(|_| AtomicI32::new(0)),
            preamp_mdb: AtomicI32::new(0),
            version: AtomicU64::new(1),
        }
    }

    pub fn set_enabled(&self, enabled: bool) {
        self.enabled.store(enabled, Ordering::Relaxed);
        self.version.fetch_add(1, Ordering::Release);
    }

    pub fn set_bands(&self, gains_db: &[f32], preamp_db: f32) {
        for (i, slot) in self.gains_mdb.iter().enumerate() {
            let db = gains_db.get(i).copied().unwrap_or(0.0).clamp(-12.0, 12.0);
            slot.store((db * 1000.0).round() as i32, Ordering::Relaxed);
        }
        self.preamp_mdb.store(
            (preamp_db.clamp(-12.0, 12.0) * 1000.0).round() as i32,
            Ordering::Relaxed,
        );
        self.version.fetch_add(1, Ordering::Release);
    }

    pub fn snapshot_db(&self) -> ([f32; 14], f32) {
        let mut bands = [0.0f32; 14];
        for (i, slot) in self.gains_mdb.iter().enumerate() {
            bands[i] = slot.load(Ordering::Relaxed) as f32 / 1000.0;
        }
        let preamp = self.preamp_mdb.load(Ordering::Relaxed) as f32 / 1000.0;
        (bands, preamp)
    }

    pub fn is_enabled(&self) -> bool {
        self.enabled.load(Ordering::Relaxed)
    }

    pub fn version(&self) -> u64 {
        self.version.load(Ordering::Acquire)
    }
}

#[derive(Clone, Copy, Default)]
struct BiquadCoeffs {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
    bypass: bool,
}

impl BiquadCoeffs {
    fn peaking(freq_hz: f32, sample_rate_hz: f32, gain_db: f32, q: f32) -> Self {
        if gain_db.abs() < 0.05 || freq_hz >= sample_rate_hz * 0.49 {
            return Self {
                b0: 1.0,
                b1: 0.0,
                b2: 0.0,
                a1: 0.0,
                a2: 0.0,
                bypass: true,
            };
        }
        let a = 10.0f32.powf(gain_db / 40.0);
        let w0 = 2.0 * PI * freq_hz / sample_rate_hz;
        let sin_w0 = w0.sin();
        let cos_w0 = w0.cos();
        let alpha = sin_w0 / (2.0 * q);

        let b0 = 1.0 + alpha * a;
        let b1 = -2.0 * cos_w0;
        let b2 = 1.0 - alpha * a;
        let a0 = 1.0 + alpha / a;
        let a1 = -2.0 * cos_w0;
        let a2 = 1.0 - alpha / a;

        Self {
            b0: b0 / a0,
            b1: b1 / a0,
            b2: b2 / a0,
            a1: a1 / a0,
            a2: a2 / a0,
            bypass: false,
        }
    }
}

#[derive(Clone, Copy, Default)]
struct BiquadChannelState {
    x1: f32,
    x2: f32,
    y1: f32,
    y2: f32,
}

/// Real-time-safe 14-band equalizer processor for interleaved `f32` PCM.
pub struct Equalizer14 {
    sample_rate_hz: f32,
    channels: usize,
    coeffs: [BiquadCoeffs; 14],
    states: Vec<[BiquadChannelState; 14]>,
    preamp_lin: f32,
    last_version: u64,
}

impl Equalizer14 {
    pub fn new(sample_rate_hz: u32, channels: u16) -> Self {
        let ch = channels.max(1) as usize;
        Self {
            sample_rate_hz: sample_rate_hz.max(8_000) as f32,
            channels: ch,
            coeffs: [BiquadCoeffs::default(); 14],
            states: vec![[BiquadChannelState::default(); 14]; ch],
            preamp_lin: 1.0,
            last_version: 0,
        }
    }

    pub fn sync_from(&mut self, shared: &SharedEqState) {
        let v = shared.version();
        if v == self.last_version {
            return;
        }
        self.last_version = v;
        if !shared.is_enabled() {
            self.preamp_lin = 1.0;
            for c in &mut self.coeffs {
                *c = BiquadCoeffs::default();
            }
            return;
        }
        let (gains_db, preamp_db) = shared.snapshot_db();
        self.preamp_lin = 10.0f32.powf(preamp_db / 20.0);
        for (i, &freq) in EQ_BAND_FREQS_HZ.iter().enumerate() {
            self.coeffs[i] = BiquadCoeffs::peaking(freq, self.sample_rate_hz, gains_db[i], 1.41);
        }
    }

    pub fn process_interleaved(&mut self, samples: &mut [f32]) {
        let all_bypass = self.coeffs.iter().all(|c| c.bypass);
        if all_bypass && (self.preamp_lin - 1.0).abs() < 0.001 {
            return;
        }
        for frame in samples.chunks_exact_mut(self.channels) {
            for (ch, sample) in frame.iter_mut().enumerate() {
                let mut x = *sample * self.preamp_lin;
                let ch_states = &mut self.states[ch];
                for (b, coeffs) in self.coeffs.iter().enumerate() {
                    if coeffs.bypass {
                        continue;
                    }
                    let st = &mut ch_states[b];
                    let y = coeffs.b0 * x + coeffs.b1 * st.x1 + coeffs.b2 * st.x2
                        - coeffs.a1 * st.y1
                        - coeffs.a2 * st.y2;
                    st.x2 = st.x1;
                    st.x1 = x;
                    st.y2 = st.y1;
                    st.y1 = y;
                    x = y;
                }
                *sample = x.clamp(-0.99, 0.99);
            }
        }
    }
}

/// Lock-free parameters for Mochy-style 3D widening, 8D orbital panning, studio reverb, and mono.
pub struct SharedSpatialState {
    widening_enabled: AtomicBool,
    widening_3d_pct: AtomicU32,
    eight_d_enabled: AtomicBool,
    eight_d_speed_mhz: AtomicU32,
    eight_d_depth_pct: AtomicU32,
    reverb_enabled: AtomicBool,
    reverb_mix_pct: AtomicU32,
    reverb_room_pct: AtomicU32,
    reverb_damp_pct: AtomicU32,
    mono_enabled: AtomicBool,
    version: AtomicU64,
}

impl Default for SharedSpatialState {
    fn default() -> Self {
        Self::new()
    }
}

impl SharedSpatialState {
    pub fn new() -> Self {
        Self {
            widening_enabled: AtomicBool::new(false),
            widening_3d_pct: AtomicU32::new(50),
            eight_d_enabled: AtomicBool::new(false),
            eight_d_speed_mhz: AtomicU32::new(160),
            eight_d_depth_pct: AtomicU32::new(85),
            reverb_enabled: AtomicBool::new(false),
            reverb_mix_pct: AtomicU32::new(35),
            reverb_room_pct: AtomicU32::new(55),
            reverb_damp_pct: AtomicU32::new(45),
            mono_enabled: AtomicBool::new(false),
            version: AtomicU64::new(1),
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn set_config(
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
        self.widening_enabled
            .store(widening_enabled, Ordering::Relaxed);
        self.widening_3d_pct
            .store(widening_3d_pct.min(100), Ordering::Relaxed);
        self.eight_d_enabled
            .store(eight_d_enabled, Ordering::Relaxed);
        let mhz = (eight_d_speed_hz.clamp(0.05, 1.5) * 1000.0).round() as u32;
        self.eight_d_speed_mhz.store(mhz, Ordering::Relaxed);
        self.eight_d_depth_pct
            .store(eight_d_depth_pct.min(100), Ordering::Relaxed);
        self.reverb_enabled.store(reverb_enabled, Ordering::Relaxed);
        self.reverb_mix_pct
            .store(reverb_mix_pct.min(80), Ordering::Relaxed);
        self.reverb_room_pct
            .store(reverb_room_pct.min(100), Ordering::Relaxed);
        self.reverb_damp_pct
            .store(reverb_damp_pct.min(100), Ordering::Relaxed);
        self.mono_enabled.store(mono_enabled, Ordering::Relaxed);
        self.version.fetch_add(1, Ordering::Release);
    }
}

struct CombFilter {
    buf: Vec<f32>,
    idx: usize,
    filter_store: f32,
}

impl CombFilter {
    fn new(len: usize) -> Self {
        Self {
            buf: vec![0.0; len.max(1)],
            idx: 0,
            filter_store: 0.0,
        }
    }

    #[inline]
    fn process(&mut self, input: f32, feedback: f32, damp: f32) -> f32 {
        let out = self.buf[self.idx];
        self.filter_store = out * (1.0 - damp) + self.filter_store * damp;
        if self.filter_store.abs() < 1e-18 {
            self.filter_store = 0.0;
        }
        self.buf[self.idx] = input + self.filter_store * feedback;
        self.idx = (self.idx + 1) % self.buf.len();
        out
    }
}

struct AllpassFilter {
    buf: Vec<f32>,
    idx: usize,
}

impl AllpassFilter {
    fn new(len: usize) -> Self {
        Self {
            buf: vec![0.0; len.max(1)],
            idx: 0,
        }
    }

    #[inline]
    fn process(&mut self, input: f32) -> f32 {
        let buf_out = self.buf[self.idx];
        let out = -input + buf_out;
        self.buf[self.idx] = input + buf_out * 0.5;
        self.idx = (self.idx + 1) % self.buf.len();
        out
    }
}

/// Real-time Mochy-style spatial processor: 3D widening + 8D orbital panner + Freeverb tank.
pub struct SpatialEngine {
    sample_rate: u32,
    channels: usize,
    last_version: u64,
    widening_enabled: bool,
    widening_3d: f32,
    eight_d_enabled: bool,
    eight_d_speed_hz: f32,
    eight_d_depth: f32,
    reverb_enabled: bool,
    reverb_mix: f32,
    reverb_room: f32,
    reverb_damp: f32,
    mono_enabled: bool,
    phase_8d: f32,
    lp_back_l: f32,
    lp_back_r: f32,
    haas_buf: Vec<f32>,
    haas_idx: usize,
    combs_l: Vec<CombFilter>,
    combs_r: Vec<CombFilter>,
    allpass_l: Vec<AllpassFilter>,
    allpass_r: Vec<AllpassFilter>,
}

impl SpatialEngine {
    pub fn new(sample_rate: u32, channels: u16) -> Self {
        let sr = sample_rate.max(8_000) as f32;
        let scale = sr / 44_100.0;
        let comb_tunings = [1116usize, 1188, 1277, 1356];
        let allpass_tunings = [556usize, 441];
        let spread = 23usize;
        let haas_len = ((0.012 * sr) as usize).max(16);

        Self {
            sample_rate: sample_rate.max(8_000),
            channels: channels.max(1) as usize,
            last_version: 0,
            widening_enabled: false,
            widening_3d: 0.5,
            eight_d_enabled: false,
            eight_d_speed_hz: 0.16,
            eight_d_depth: 0.85,
            reverb_enabled: false,
            reverb_mix: 0.35,
            reverb_room: 0.55,
            reverb_damp: 0.45,
            mono_enabled: false,
            phase_8d: std::f32::consts::FRAC_PI_2,
            lp_back_l: 0.0,
            lp_back_r: 0.0,
            haas_buf: vec![0.0; haas_len],
            haas_idx: 0,
            combs_l: comb_tunings
                .iter()
                .map(|&t| CombFilter::new(((t as f32) * scale) as usize))
                .collect(),
            combs_r: comb_tunings
                .iter()
                .map(|&t| CombFilter::new((((t + spread) as f32) * scale) as usize))
                .collect(),
            allpass_l: allpass_tunings
                .iter()
                .map(|&t| AllpassFilter::new(((t as f32) * scale) as usize))
                .collect(),
            allpass_r: allpass_tunings
                .iter()
                .map(|&t| AllpassFilter::new((((t + spread) as f32) * scale) as usize))
                .collect(),
        }
    }

    pub fn sync_from(&mut self, shared: &SharedSpatialState) {
        let ver = shared.version.load(Ordering::Acquire);
        if ver == self.last_version {
            return;
        }
        self.last_version = ver;
        self.widening_enabled = shared.widening_enabled.load(Ordering::Relaxed);
        self.widening_3d = shared.widening_3d_pct.load(Ordering::Relaxed) as f32 / 100.0;
        let next_8d = shared.eight_d_enabled.load(Ordering::Relaxed);
        if next_8d && !self.eight_d_enabled {
            self.phase_8d = std::f32::consts::FRAC_PI_2;
        }
        self.eight_d_enabled = next_8d;
        self.eight_d_speed_hz = shared.eight_d_speed_mhz.load(Ordering::Relaxed) as f32 / 1000.0;
        self.eight_d_depth = shared.eight_d_depth_pct.load(Ordering::Relaxed) as f32 / 100.0;
        self.reverb_enabled = shared.reverb_enabled.load(Ordering::Relaxed);
        self.reverb_mix = shared.reverb_mix_pct.load(Ordering::Relaxed) as f32 / 100.0;
        self.reverb_room = shared.reverb_room_pct.load(Ordering::Relaxed) as f32 / 100.0;
        self.reverb_damp = shared.reverb_damp_pct.load(Ordering::Relaxed) as f32 / 100.0;
        self.mono_enabled = shared.mono_enabled.load(Ordering::Relaxed);
    }

    pub fn process_interleaved(&mut self, samples: &mut [f32]) {
        if self.channels < 2
            || (!self.mono_enabled
                && (!self.widening_enabled || self.widening_3d <= 0.001)
                && !self.eight_d_enabled
                && (!self.reverb_enabled || self.reverb_mix <= 0.001))
        {
            return;
        }

        let phase_step = (2.0 * PI * self.eight_d_speed_hz) / (self.sample_rate as f32);
        let feedback = 0.68 + self.reverb_room * 0.27;
        let damp = 0.1 + self.reverb_damp * 0.55;

        for frame in samples.chunks_exact_mut(self.channels) {
            let mut l = frame[0];
            let mut r = frame[1];

            if self.mono_enabled {
                let m = 0.5 * (l + r);
                l = m;
                r = m;
            }

            // 1. 3D Sims (Mid/Side expansion + 12ms Haas side decorrelation)
            if self.widening_enabled && self.widening_3d > 0.001 {
                let mid = 0.5 * (l + r);
                let side = 0.5 * (l - r);
                let haas_side = self.haas_buf[self.haas_idx];
                self.haas_buf[self.haas_idx] = side + mid * 0.12;
                self.haas_idx = (self.haas_idx + 1) % self.haas_buf.len();

                let wide_side =
                    side * (1.0 + 1.4 * self.widening_3d) + haas_side * (0.45 * self.widening_3d);
                l = mid + wide_side;
                r = mid - wide_side;
            }

            // 2. 8D Orbital Auto-Panner + rear low-pass air absorption
            if self.eight_d_enabled {
                let pan = self.phase_8d.sin() * self.eight_d_depth * 0.95;
                let back = ((-self.phase_8d.cos()) * 0.5 + 0.5) * self.eight_d_depth;
                self.phase_8d += phase_step;
                if self.phase_8d >= 2.0 * PI {
                    self.phase_8d -= 2.0 * PI;
                }

                let gain_l = ((1.0 - pan) * 0.5).clamp(0.02, 1.0).sqrt() * 1.25;
                let gain_r = ((1.0 + pan) * 0.5).clamp(0.02, 1.0).sqrt() * 1.25;
                let raw_l = l * gain_l;
                let raw_r = r * gain_r;
                self.lp_back_l = self.lp_back_l * 0.72 + raw_l * 0.28;
                self.lp_back_r = self.lp_back_r * 0.72 + raw_r * 0.28;
                let air = back * 0.5;
                l = raw_l * (1.0 - air) + self.lp_back_l * air;
                r = raw_r * (1.0 - air) + self.lp_back_r * air;
            }

            // 3. Studio Reverb (Freeverb parallel combs + series allpass)
            if self.reverb_enabled && self.reverb_mix > 0.001 {
                let mono_in = (l + r) * 0.045;
                let mut wet_l = 0.0;
                let mut wet_r = 0.0;
                for c in &mut self.combs_l {
                    wet_l += c.process(mono_in, feedback, damp);
                }
                for c in &mut self.combs_r {
                    wet_r += c.process(mono_in, feedback, damp);
                }
                for a in &mut self.allpass_l {
                    wet_l = a.process(wet_l);
                }
                for a in &mut self.allpass_r {
                    wet_r = a.process(wet_r);
                }
                let dry = 1.0 - self.reverb_mix * 0.35;
                let wet = self.reverb_mix * 1.65;
                l = l * dry + wet_l * wet;
                r = r * dry + wet_r * wet;
            }

            // 4. Soft Limiter
            frame[0] = (l * 0.98).tanh();
            frame[1] = (r * 0.98).tanh();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sine_rms(freq_hz: f32, sr: u32, eq: &mut Equalizer14) -> f32 {
        let n = 4096;
        let mut buf: Vec<f32> = (0..n)
            .map(|i| 0.25 * (2.0 * PI * freq_hz * (i as f32) / (sr as f32)).sin())
            .collect();
        eq.process_interleaved(&mut buf);
        let sum_sq: f32 = buf[1024..].iter().map(|s| s * s).sum();
        (sum_sq / (n - 1024) as f32).sqrt()
    }

    #[test]
    fn eq_boosts_low_and_cuts_high_frequencies() {
        let shared = SharedEqState::new();
        let mut gains = [0.0f32; 14];
        gains[1] = 10.0; // +10 dB @ 64 Hz
        gains[10] = -10.0; // -10 dB @ 8000 Hz
        shared.set_bands(&gains, 0.0);

        let mut eq = Equalizer14::new(48_000, 1);
        eq.sync_from(&shared);
        let low_rms = sine_rms(64.0, 48_000, &mut eq);

        let mut eq_hi = Equalizer14::new(48_000, 1);
        eq_hi.sync_from(&shared);
        let high_rms = sine_rms(8_000.0, 48_000, &mut eq_hi);

        assert!(
            low_rms > 0.35,
            "expected +10dB boost at 64Hz, got {low_rms}"
        );
        assert!(
            high_rms < 0.10,
            "expected -10dB cut at 8kHz, got {high_rms}"
        );
    }

    #[test]
    fn spatial_3d_8d_and_reverb_process_without_nans_or_clipping() {
        let shared = SharedSpatialState::new();
        shared.set_config(true, 80, true, 0.5, 85, true, 35, 70, 45, false);
        let mut engine = SpatialEngine::new(48_000, 2);
        engine.sync_from(&shared);

        let mut stereo = vec![0.0f32; 4800 * 2];
        for i in 0..4800 {
            let s = 0.4 * (2.0 * PI * 440.0 * (i as f32) / 48_000.0).sin();
            stereo[i * 2] = s;
            stereo[i * 2 + 1] = s;
        }
        engine.process_interleaved(&mut stereo);
        assert!(stereo.iter().all(|v| v.is_finite() && v.abs() <= 1.0));
        let diff: f32 = stereo
            .as_chunks::<2>()
            .0
            .iter()
            .map(|lr| (lr[0] - lr[1]).abs())
            .sum();
        assert!(diff > 10.0, "expected 3D/8D stereo separation, diff={diff}");
    }
}
