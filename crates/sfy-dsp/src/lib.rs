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

#[derive(Clone, Copy)]
struct BiquadCoeffs {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
    bypass: bool,
}

impl Default for BiquadCoeffs {
    fn default() -> Self {
        Self {
            b0: 1.0,
            b1: 0.0,
            b2: 0.0,
            a1: 0.0,
            a2: 0.0,
            bypass: true,
        }
    }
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
    limiter: PeakLimiter,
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
            limiter: PeakLimiter::new(sample_rate_hz),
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
                *sample = x;
            }
            if frame.len() >= 2 {
                let (l, r) = self.limiter.process_stereo(frame[0], frame[1]);
                frame[0] = l;
                frame[1] = r;
            } else if let Some(s) = frame.first_mut() {
                let (l, _) = self.limiter.process_stereo(*s, *s);
                *s = l;
            }
        }
    }
}

/// Smooth envelope-following stereo peak limiter (zero static waveshaping tearing).
struct PeakLimiter {
    env: f32,
    attack_coeff: f32,
    release_coeff: f32,
}

impl PeakLimiter {
    fn new(sample_rate_hz: u32) -> Self {
        let sr = sample_rate_hz.max(8_000) as f32;
        Self {
            env: 0.0,
            attack_coeff: (-1.0 / (0.0004 * sr)).exp(),
            release_coeff: (-1.0 / (0.090 * sr)).exp(),
        }
    }

    #[inline]
    fn process_stereo(&mut self, l: f32, r: f32) -> (f32, f32) {
        let l = if l.is_finite() { l } else { 0.0 };
        let r = if r.is_finite() { r } else { 0.0 };
        let peak = l.abs().max(r.abs());
        if peak > self.env {
            self.env = self.attack_coeff * self.env + (1.0 - self.attack_coeff) * peak;
        } else {
            self.env = self.release_coeff * self.env + (1.0 - self.release_coeff) * peak;
        }
        let ceiling = 0.92;
        let gain = if self.env > ceiling {
            ceiling / self.env
        } else {
            1.0
        };
        ((l * gain).clamp(-0.99, 0.99), (r * gain).clamp(-0.99, 0.99))
    }
}

/// Lock-free parameters for Mochy-style 3D widening, 8D orbital panning, studio reverb, mono,
/// and 3-band Mid/Side vocal/instrumental separation.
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
    /// 0 = Off, 1 = Instrumental (remove center vocals), 2 = Vocals (isolate center vocals), 3 = Custom blend
    vocal_mode: AtomicU32,
    /// 0..=150 (100 = unity)
    vocal_level_pct: AtomicU32,
    /// 0..=150 (100 = unity)
    instrumental_level_pct: AtomicU32,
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
            vocal_mode: AtomicU32::new(0),
            vocal_level_pct: AtomicU32::new(100),
            instrumental_level_pct: AtomicU32::new(100),
            version: AtomicU64::new(1),
        }
    }

    pub fn set_vocal_separator(
        &self,
        mode: u32,
        vocal_level_pct: u32,
        instrumental_level_pct: u32,
    ) {
        self.vocal_mode.store(mode.min(3), Ordering::Relaxed);
        self.vocal_level_pct
            .store(vocal_level_pct.min(150), Ordering::Relaxed);
        self.instrumental_level_pct
            .store(instrumental_level_pct.min(150), Ordering::Relaxed);
        self.version.fetch_add(1, Ordering::Release);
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
    vocal_mode: u32,
    vocal_level: f32,
    instrumental_level: f32,
    // 3-band vocal/instrumental crossover states (Mid & Side)
    vs_lp_mid: f32,
    vs_lp_side: f32,
    vs_hp_mid: f32,
    vs_hp_side: f32,
    vs_env_vocal: f32,
    vs_env_inst: f32,
    phase_8d: f32,
    lp_back_l: f32,
    lp_back_r: f32,
    ap_8d_l: f32,
    ap_8d_r: f32,
    itd_buf_l: Vec<f32>,
    itd_buf_r: Vec<f32>,
    itd_idx: usize,
    rev_hp_x1: f32,
    rev_hp_y1: f32,
    haas_buf: Vec<f32>,
    haas_idx: usize,
    combs_l: Vec<CombFilter>,
    combs_r: Vec<CombFilter>,
    allpass_l: Vec<AllpassFilter>,
    allpass_r: Vec<AllpassFilter>,
    limiter: PeakLimiter,
}

impl SpatialEngine {
    pub fn new(sample_rate: u32, channels: u16) -> Self {
        let sr = sample_rate.max(8_000) as f32;
        let scale = sr / 44_100.0;
        let comb_tunings = [1116usize, 1188, 1277, 1356];
        let allpass_tunings = [556usize, 441];
        let spread = 23usize;
        let haas_len = ((0.012 * sr) as usize).max(16);
        let itd_len = ((0.002 * sr) as usize).max(32);

        Self {
            sample_rate: sample_rate.max(8_000),
            channels: channels.max(1) as usize,
            last_version: 0,
            widening_enabled: false,
            widening_3d: 0.5,
            eight_d_enabled: false,
            eight_d_speed_hz: 0.22,
            eight_d_depth: 0.85,
            reverb_enabled: false,
            reverb_mix: 0.35,
            reverb_room: 0.55,
            reverb_damp: 0.45,
            mono_enabled: false,
            vocal_mode: 0,
            vocal_level: 1.0,
            instrumental_level: 1.0,
            vs_lp_mid: 0.0,
            vs_lp_side: 0.0,
            vs_hp_mid: 0.0,
            vs_hp_side: 0.0,
            vs_env_vocal: 0.0,
            vs_env_inst: 0.0,
            phase_8d: std::f32::consts::FRAC_PI_2,
            lp_back_l: 0.0,
            lp_back_r: 0.0,
            ap_8d_l: 0.0,
            ap_8d_r: 0.0,
            itd_buf_l: vec![0.0; itd_len],
            itd_buf_r: vec![0.0; itd_len],
            itd_idx: 0,
            rev_hp_x1: 0.0,
            rev_hp_y1: 0.0,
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
            limiter: PeakLimiter::new(sample_rate),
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
        self.vocal_mode = shared.vocal_mode.load(Ordering::Relaxed);
        self.vocal_level = shared.vocal_level_pct.load(Ordering::Relaxed) as f32 / 100.0;
        self.instrumental_level =
            shared.instrumental_level_pct.load(Ordering::Relaxed) as f32 / 100.0;
    }

    pub fn process_interleaved(&mut self, samples: &mut [f32]) {
        if self.channels < 2
            || (!self.mono_enabled
                && self.vocal_mode == 0
                && (!self.widening_enabled || self.widening_3d <= 0.001)
                && !self.eight_d_enabled
                && (!self.reverb_enabled || self.reverb_mix <= 0.001))
        {
            return;
        }

        let phase_step = (2.0 * PI * self.eight_d_speed_hz) / (self.sample_rate as f32);
        let feedback = 0.72 + self.reverb_room * 0.22;
        let damp = 0.10 + self.reverb_damp * 0.48;
        let _max_itd_samples = 0.00068 * (self.sample_rate as f32);
        let itd_len = self.itd_buf_l.len();
        // ~130 Hz 1-pole high-pass coeff for keeping sub-bass drops out of reverb tank
        let hp_rc = 1.0 / (2.0 * PI * 130.0);
        let dt = 1.0 / (self.sample_rate as f32);
        let hp_alpha = hp_rc / (hp_rc + dt);

        let spatial_active = self.vocal_mode != 0
            || (self.widening_enabled && self.widening_3d > 0.001)
            || self.eight_d_enabled
            || (self.reverb_enabled && self.reverb_mix > 0.001);
        let head_gain = if spatial_active { 0.80 } else { 1.0 };

        // 3-band crossover coeffs for Mid/Side Vocal & Instrumental separation (~260 Hz and ~4.2 kHz)
        let vs_lp_a = 1.0 - (-2.0 * PI * 260.0 / (self.sample_rate as f32)).exp();
        let vs_hp_a = 1.0 - (-2.0 * PI * 4200.0 / (self.sample_rate as f32)).exp();
        let vs_env_att = (-1.0 / (0.008 * self.sample_rate as f32)).exp();
        let vs_env_rel = (-1.0 / (0.085 * self.sample_rate as f32)).exp();
        let (target_vocal_gain, target_inst_gain) = match self.vocal_mode {
            1 => (0.04, 1.18), // Instrumental / Karaoke: suppress center vocal band, preserve bass & width
            2 => (1.35, 0.08), // Vocals / Acapella: isolate center vocal presence, duck sides & sub-bass
            3 => (self.vocal_level, self.instrumental_level), // Custom blend
            _ => (1.0, 1.0),
        };

        for frame in samples.chunks_exact_mut(self.channels) {
            let mut l = frame[0] * head_gain;
            let mut r = frame[1] * head_gain;

            // 0. 3-Band Dynamic Mid/Side Vocal & Instrumental Separator
            if self.vocal_mode != 0 {
                let mid = 0.5 * (l + r);
                let side = 0.5 * (l - r);

                // Split Mid & Side into Low (<260Hz), Vocal-Band (260Hz..4.2kHz), High (>4.2kHz)
                self.vs_lp_mid += vs_lp_a * (mid - self.vs_lp_mid);
                self.vs_lp_side += vs_lp_a * (side - self.vs_lp_side);
                self.vs_hp_mid += vs_hp_a * (mid - self.vs_hp_mid);
                self.vs_hp_side += vs_hp_a * (side - self.vs_hp_side);

                let low_mid = self.vs_lp_mid;
                let high_mid = mid - self.vs_hp_mid;
                let vocal_mid = self.vs_hp_mid - self.vs_lp_mid;

                let low_side = self.vs_lp_side;
                let high_side = side - self.vs_hp_side;
                let mid_side = self.vs_hp_side - self.vs_lp_side;

                // Track energy ratio between center vocal band and stereo sides for clean adaptive gating
                let e_mid = vocal_mid.abs();
                let e_side = mid_side.abs();
                let coeff_v = if e_mid > self.vs_env_vocal {
                    vs_env_att
                } else {
                    vs_env_rel
                };
                let coeff_i = if e_side > self.vs_env_inst {
                    vs_env_att
                } else {
                    vs_env_rel
                };
                self.vs_env_vocal = coeff_v * self.vs_env_vocal + (1.0 - coeff_v) * e_mid;
                self.vs_env_inst = coeff_i * self.vs_env_inst + (1.0 - coeff_i) * e_side;

                let center_dominance = (self.vs_env_vocal
                    / (self.vs_env_vocal + self.vs_env_inst + 1e-5))
                    .clamp(0.0, 1.0);
                // Smooth mask boosts separation where vocals genuinely dominate the center channel
                let vocal_mask = ((center_dominance - 0.32) * 2.1).clamp(0.0, 1.0);

                // Combine vocal core vs instrumental bed
                let out_vocal_mid = vocal_mid
                    * (target_vocal_gain * (0.45 + 0.55 * vocal_mask)
                        + target_inst_gain * (1.0 - vocal_mask) * 0.25);
                let out_low_mid = low_mid * (target_inst_gain * 0.96 + target_vocal_gain * 0.14);
                let out_high_mid = high_mid * (target_inst_gain * 0.85 + target_vocal_gain * 0.35);

                let out_mid = out_low_mid + out_vocal_mid + out_high_mid;
                let out_side = (low_side + high_side) * target_inst_gain
                    + mid_side
                        * (target_inst_gain * (1.0 - vocal_mask * 0.15) + target_vocal_gain * 0.08);

                l = out_mid + out_side;
                r = out_mid - out_side;
            }

            // 1. 3D Sims (Mid/Side expansion + 12ms Haas side decorrelation)
            if self.widening_enabled && self.widening_3d > 0.001 {
                let mid = 0.5 * (l + r);
                let side = 0.5 * (l - r);
                let haas_side = self.haas_buf[self.haas_idx];
                self.haas_buf[self.haas_idx] = side + mid * 0.12;
                self.haas_idx = (self.haas_idx + 1) % self.haas_buf.len();

                let wide_side =
                    side * (1.0 + 1.8 * self.widening_3d) + haas_side * (0.55 * self.widening_3d);
                l = mid + wide_side;
                r = mid - wide_side;
            }

            // 2. Studio Reverb BEFORE 8D so the lush reverb tail orbits cleanly with the 8D panner
            //    (previously reverb summed post-8D L+R into mono and washed out 8D separation!).
            if self.reverb_enabled && self.reverb_mix > 0.001 {
                let raw_mono = 0.5 * (l + r);
                let hp_out = hp_alpha * (self.rev_hp_y1 + raw_mono - self.rev_hp_x1);
                self.rev_hp_x1 = raw_mono;
                self.rev_hp_y1 = hp_out;

                let tank_in = hp_out * 0.14;
                let mut wet_l = 0.0;
                let mut wet_r = 0.0;
                for c in &mut self.combs_l {
                    wet_l += c.process(tank_in, feedback, damp);
                }
                for c in &mut self.combs_r {
                    wet_r += c.process(tank_in, feedback, damp);
                }
                for a in &mut self.allpass_l {
                    wet_l = a.process(wet_l);
                }
                for a in &mut self.allpass_r {
                    wet_r = a.process(wet_r);
                }
                let dry = (1.0 - self.reverb_mix * 0.32).max(0.48);
                // When 8D is also active, trim wet slightly so spatial cues stay razor-sharp
                let wet_scale = if self.eight_d_enabled { 0.88 } else { 1.15 };
                let wet = self.reverb_mix * wet_scale;
                l = l * dry + wet_l * wet;
                r = r * dry + wet_r * wet;
            }

            // 3. True Cranial 8D Orbital Auto-Panner (travels around & through the skull)
            if self.eight_d_enabled {
                let raw_sin = self.phase_8d.sin();
                let raw_cos = self.phase_8d.cos();
                let pan = raw_sin * self.eight_d_depth;
                // back = 0 in front of face, 1 deep inside / behind the skull crossing
                let back = ((-raw_cos) * 0.5 + 0.5) * self.eight_d_depth;
                // center_cross peaks (1.0) right as the sound passes through the brain L <-> R
                let center_cross = (1.0 - raw_sin.abs()).powf(1.6) * self.eight_d_depth;
                self.phase_8d += phase_step;
                if self.phase_8d >= 2.0 * PI {
                    self.phase_8d -= 2.0 * PI;
                }

                // Write current L/R into ITD delay rings
                self.itd_buf_l[self.itd_idx] = l;
                self.itd_buf_r[self.itd_idx] = r;

                let read_delayed = |buf: &[f32], cur: usize, delay_samples: f32| -> f32 {
                    let d = delay_samples.clamp(0.0, (itd_len - 2) as f32);
                    let i0 = d.floor() as usize;
                    let frac = d - (i0 as f32);
                    let idx0 = (cur + itd_len - i0) % itd_len;
                    let idx1 = (cur + itd_len - i0 - 1) % itd_len;
                    buf[idx0] * (1.0 - frac) + buf[idx1] * frac
                };

                // Stronger ITD (up to 0.85ms) for deep lateralization
                let cranial_itd = (0.00085 * self.sample_rate as f32).min((itd_len - 3) as f32);
                let delay_l = if pan > 0.0 { pan * cranial_itd } else { 0.0 };
                let delay_r = if pan < 0.0 { (-pan) * cranial_itd } else { 0.0 };
                let del_l = read_delayed(&self.itd_buf_l, self.itd_idx, delay_l);
                let del_r = read_delayed(&self.itd_buf_r, self.itd_idx, delay_r);
                self.itd_idx = (self.itd_idx + 1) % itd_len;

                // Deep ILD contrast (near-total isolation at each ear peak)
                let gain_l = ((1.0 - pan) * 0.5).clamp(0.01, 1.0).powf(1.65) * 1.22;
                let gain_r = ((1.0 + pan) * 0.5).clamp(0.01, 1.0).powf(1.65) * 1.22;
                let raw_l = del_l * gain_l;
                let raw_r = del_r * gain_r;

                // Cranial head-absorption low-pass (tucks highs inside the skull when crossing)
                let lp_mix = (back * 0.55 + center_cross * back * 0.35).clamp(0.0, 0.82);
                let lp_a = 0.86;
                self.lp_back_l = self.lp_back_l * lp_a + raw_l * (1.0 - lp_a);
                self.lp_back_r = self.lp_back_r * lp_a + raw_r * (1.0 - lp_a);
                let mut ox_l = raw_l * (1.0 - lp_mix) + self.lp_back_l * lp_mix;
                let mut ox_r = raw_r * (1.0 - lp_mix) + self.lp_back_r * lp_mix;

                // Opposing-phase allpass swirl during rear/center crossing -> inside-the-head feel
                let ap_coeff = 0.55;
                let next_ap_l = -ap_coeff * ox_l + self.ap_8d_l;
                self.ap_8d_l = ox_l + ap_coeff * next_ap_l;
                let next_ap_r = -ap_coeff * ox_r + self.ap_8d_r;
                self.ap_8d_r = ox_r + ap_coeff * next_ap_r;
                let swirl = (back * center_cross * 0.45).clamp(0.0, 0.5);
                ox_l = ox_l * (1.0 - swirl) + next_ap_l * swirl;
                ox_r = ox_r * (1.0 - swirl) - next_ap_r * (swirl * 0.65);

                // Collapse into phantom center-skull point on back crossing, explode wide at ears
                let mid_c = 0.5 * (ox_l + ox_r);
                let side_c = 0.5 * (ox_l - ox_r);
                let width = (1.0 - back * center_cross * 0.38) + pan.abs() * 0.25;
                let dist = 1.0 - back * 0.08;
                l = (mid_c + side_c * width) * dist;
                r = (mid_c - side_c * width) * dist;
            }

            // 4. Mono collapse (if enabled, collapse after spatial/reverb so output is true mono)
            if self.mono_enabled {
                let m = 0.5 * (l + r);
                l = m;
                r = m;
            }

            // 5. Smooth Envelope-Following Peak Limiter (zero waveshaping tearing)
            let (out_l, out_r) = self.limiter.process_stereo(l, r);
            frame[0] = out_l;
            frame[1] = out_r;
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

    #[test]
    fn eight_d_pans_strongly_left_and_right_over_cycle() {
        let shared = SharedSpatialState::new();
        shared.set_config(false, 0, true, 1.0, 100, false, 0, 50, 50, false);
        let mut engine = SpatialEngine::new(48_000, 2);
        engine.sync_from(&shared);

        // 1 full cycle at 1.0 Hz = 48,000 frames; check 4 quarters of 12,000 frames.
        let mut max_r_over_l = 0.0f32;
        let mut max_l_over_r = 0.0f32;
        for q in 0..8 {
            let mut buf = vec![0.0f32; 6000 * 2];
            for i in 0..6000 {
                let n = q * 6000 + i;
                let s = 0.35 * (2.0 * PI * 440.0 * (n as f32) / 48_000.0).sin();
                buf[i * 2] = s;
                buf[i * 2 + 1] = s;
            }
            engine.process_interleaved(&mut buf);
            let l_rms = (buf.iter().step_by(2).map(|v| v * v).sum::<f32>() / 6000.0).sqrt();
            let r_rms = (buf.iter().skip(1).step_by(2).map(|v| v * v).sum::<f32>() / 6000.0).sqrt();
            max_r_over_l = max_r_over_l.max(r_rms / l_rms.max(1e-6));
            max_l_over_r = max_l_over_r.max(l_rms / r_rms.max(1e-6));
        }
        assert!(
            max_r_over_l > 3.0,
            "8D should pan strongly right, ratio={max_r_over_l}"
        );
        assert!(
            max_l_over_r > 3.0,
            "8D should pan strongly left, ratio={max_l_over_r}"
        );
    }

    #[test]
    fn reverb_produces_audible_decay_tail_after_impulse() {
        let shared = SharedSpatialState::new();
        shared.set_config(false, 0, false, 0.16, 85, true, 45, 75, 40, false);
        let mut engine = SpatialEngine::new(48_000, 2);
        engine.sync_from(&shared);

        // Feed a 50ms burst followed by 350ms of silence.
        let total = 48_000 * 400 / 1000;
        let burst = 48_000 * 50 / 1000;
        let mut stereo = vec![0.0f32; total * 2];
        for i in 0..burst {
            let s = 0.5 * (2.0 * PI * 330.0 * (i as f32) / 48_000.0).sin();
            stereo[i * 2] = s;
            stereo[i * 2 + 1] = s;
        }
        engine.process_interleaved(&mut stereo);
        assert!(stereo.iter().all(|v| v.is_finite() && v.abs() <= 1.0));

        // Measure tail energy well after the burst ends (skip first 40ms of silence).
        let tail_start = (burst + 48_000 * 40 / 1000) * 2;
        let tail = &stereo[tail_start..];
        let tail_rms = (tail.iter().map(|v| v * v).sum::<f32>() / tail.len() as f32).sqrt();
        assert!(
            tail_rms > 0.02,
            "reverb tail should be clearly audible, tail_rms={tail_rms}"
        );
    }

    #[test]
    fn widening_3d_expands_stereo_side_energy() {
        let shared = SharedSpatialState::new();
        shared.set_config(true, 80, false, 0.16, 85, false, 0, 50, 50, false);
        let mut engine = SpatialEngine::new(48_000, 2);
        engine.sync_from(&shared);

        let mut buf = vec![0.0f32; 4800 * 2];
        for i in 0..4800 {
            let l = 0.35 * (2.0 * PI * 440.0 * (i as f32) / 48_000.0).sin();
            let r = 0.25 * (2.0 * PI * 440.0 * (i as f32) / 48_000.0 + 0.4).sin();
            buf[i * 2] = l;
            buf[i * 2 + 1] = r;
        }
        let orig_side: f32 = buf
            .as_chunks::<2>()
            .0
            .iter()
            .map(|lr| (lr[0] - lr[1]).abs())
            .sum();
        engine.process_interleaved(&mut buf);
        let wide_side: f32 = buf
            .as_chunks::<2>()
            .0
            .iter()
            .map(|lr| (lr[0] - lr[1]).abs())
            .sum();
        assert!(
            wide_side > orig_side * 1.5,
            "3D widening should boost side energy: orig={orig_side}, wide={wide_side}"
        );
    }

    #[test]
    fn mono_collapses_stereo_difference_to_zero() {
        let shared = SharedSpatialState::new();
        shared.set_config(false, 0, false, 0.16, 85, false, 0, 50, 50, true);
        let mut engine = SpatialEngine::new(48_000, 2);
        engine.sync_from(&shared);

        let mut buf = vec![0.0f32; 1024 * 2];
        for i in 0..1024 {
            buf[i * 2] = 0.5;
            buf[i * 2 + 1] = -0.2;
        }
        engine.process_interleaved(&mut buf);
        let diff: f32 = buf
            .as_chunks::<2>()
            .0
            .iter()
            .map(|lr| (lr[0] - lr[1]).abs())
            .sum();
        assert!(diff < 1e-5, "mono should collapse L-R to zero, diff={diff}");
    }

    #[test]
    fn eq_bypass_passes_audio_unchanged_when_disabled() {
        let shared = SharedEqState::new();
        let mut gains = [0.0f32; 14];
        gains[1] = 10.0;
        shared.set_bands(&gains, 0.0);
        shared.set_enabled(false);

        let mut eq = Equalizer14::new(48_000, 2);
        eq.sync_from(&shared);

        let orig = [0.25f32, -0.4, 0.5, -0.15];
        let mut buf = orig;
        eq.process_interleaved(&mut buf);
        assert_eq!(buf, orig, "disabled EQ must pass audio unchanged");
    }
}
