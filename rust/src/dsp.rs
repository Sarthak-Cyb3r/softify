use crate::models::LoudnessProfile;
use serde::{Deserialize, Serialize};
use std::collections::VecDeque;
use std::f32::consts::PI;

/// True-peak ceiling in linear amplitude (-0.2 dBFS = 0.97723722).
pub const TRUE_PEAK_CEILING_LINEAR: f64 = 0.977_237_220_955_810_7;

/// Computes magnitude spectrum across N frequency bins using a Hann windowed DFT.
pub fn compute_spectrum_magnitudes(samples: &[f32], bin_count: usize) -> Vec<f32> {
    if samples.is_empty() || bin_count == 0 {
        return vec![0.0; bin_count];
    }

    let n = samples.len();
    let denom = (n.saturating_sub(1)).max(1) as f32;
    let mut magnitudes = Vec::with_capacity(bin_count);

    for k in 0..bin_count {
        let mut real = 0.0f32;
        let mut imag = 0.0f32;

        for (i, &sample) in samples.iter().enumerate() {
            let window = 0.5 * (1.0 - (2.0 * PI * (i as f32) / denom).cos());
            let windowed = sample * window;
            let angle = -2.0 * PI * (k as f32) * (i as f32) / (n as f32);
            real += windowed * angle.cos();
            imag += windowed * angle.sin();
        }

        let mag = (real * real + imag * imag).sqrt() / (n as f32);
        magnitudes.push(mag);
    }

    magnitudes
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum BiquadFilterType {
    Peaking,
    LowShelf,
    HighShelf,
    LowPass,
    HighPass,
    BandPass,
    Notch,
    AllPass,
}

#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
pub struct BiquadCoefficients {
    pub b0: f64,
    pub b1: f64,
    pub b2: f64,
    pub a1: f64,
    pub a2: f64,
}

impl Default for BiquadCoefficients {
    fn default() -> Self {
        Self::IDENTITY
    }
}

impl BiquadCoefficients {
    pub const IDENTITY: Self = Self {
        b0: 1.0,
        b1: 0.0,
        b2: 0.0,
        a1: 0.0,
        a2: 0.0,
    };
}

/// Robert Bristow-Johnson Audio EQ Cookbook Biquad IIR Filter (Direct Form I).
#[derive(Clone, Debug)]
pub struct BiquadFilter {
    filter_type: BiquadFilterType,
    frequency: f64,
    gain_db: f64,
    q: f64,
    sample_rate: f64,
    pub enabled: bool,
    coeffs: BiquadCoefficients,
    channels: usize,
    x1: Vec<f64>,
    x2: Vec<f64>,
    y1: Vec<f64>,
    y2: Vec<f64>,
}

impl BiquadFilter {
    pub fn new(
        filter_type: BiquadFilterType,
        frequency: f64,
        gain_db: f64,
        q: f64,
        sample_rate: f64,
        channels: usize,
    ) -> Self {
        let ch = channels.clamp(1, 8);
        let mut filter = Self {
            filter_type,
            frequency,
            gain_db,
            q,
            sample_rate,
            enabled: true,
            coeffs: BiquadCoefficients::IDENTITY,
            channels: ch,
            x1: vec![0.0; ch],
            x2: vec![0.0; ch],
            y1: vec![0.0; ch],
            y2: vec![0.0; ch],
        };
        filter.compute_coefficients();
        filter
    }

    pub fn coefficients(&self) -> BiquadCoefficients {
        self.coeffs
    }

    pub fn update(
        &mut self,
        frequency: Option<f64>,
        gain_db: Option<f64>,
        q: Option<f64>,
        sample_rate: Option<f64>,
        enabled: Option<bool>,
    ) {
        let mut dirty = false;
        if let Some(f) = frequency {
            if (f - self.frequency).abs() > f64::EPSILON {
                self.frequency = f;
                dirty = true;
            }
        }
        if let Some(g) = gain_db {
            if (g - self.gain_db).abs() > f64::EPSILON {
                self.gain_db = g;
                dirty = true;
            }
        }
        if let Some(qv) = q {
            if (qv - self.q).abs() > f64::EPSILON {
                self.q = qv;
                dirty = true;
            }
        }
        if let Some(sr) = sample_rate {
            if (sr - self.sample_rate).abs() > f64::EPSILON {
                self.sample_rate = sr;
                dirty = true;
            }
        }
        if let Some(en) = enabled {
            self.enabled = en;
        }
        if dirty {
            self.compute_coefficients();
        }
    }

    pub fn reset(&mut self) {
        self.x1.fill(0.0);
        self.x2.fill(0.0);
        self.y1.fill(0.0);
        self.y2.fill(0.0);
    }

    pub fn process_sample(&mut self, input: f64, channel: usize) -> f64 {
        if !self.enabled {
            return input;
        }
        let ch = channel % self.channels;
        let c = self.coeffs;
        let mut y = c.b0 * input + c.b1 * self.x1[ch] + c.b2 * self.x2[ch]
            - c.a1 * self.y1[ch]
            - c.a2 * self.y2[ch];
        if y.abs() < 1e-15 {
            y = 0.0;
        }
        self.x2[ch] = self.x1[ch];
        self.x1[ch] = input;
        self.y2[ch] = self.y1[ch];
        self.y1[ch] = y;
        y
    }

    pub fn process_interleaved(&mut self, buffer: &mut [f32], channels: usize) {
        if !self.enabled || channels == 0 {
            return;
        }
        let ch_count = channels.min(self.channels);
        for frame in buffer.chunks_mut(channels) {
            for (c, sample) in frame.iter_mut().take(ch_count).enumerate() {
                *sample = self.process_sample(f64::from(*sample), c) as f32;
            }
        }
    }

    pub fn evaluate_gain_db(&self, freq_hz: f64) -> f64 {
        let w = 2.0 * std::f64::consts::PI * freq_hz / self.sample_rate;
        let (sin_w, cos_w) = w.sin_cos();
        let (sin_2w, cos_2w) = (2.0 * w).sin_cos();
        let c = self.coeffs;

        let num_real = c.b0 + c.b1 * cos_w + c.b2 * cos_2w;
        let num_imag = -(c.b1 * sin_w + c.b2 * sin_2w);
        let num_mag_sq = num_real * num_real + num_imag * num_imag;

        let den_real = 1.0 + c.a1 * cos_w + c.a2 * cos_2w;
        let den_imag = -(c.a1 * sin_w + c.a2 * sin_2w);
        let den_mag_sq = den_real * den_real + den_imag * den_imag;

        if den_mag_sq < 1e-12 {
            return 0.0;
        }
        let ratio = num_mag_sq / den_mag_sq;
        if ratio <= 0.0 {
            return -100.0;
        }
        10.0 * ratio.log10()
    }

    fn compute_coefficients(&mut self) {
        let fs = self.sample_rate.clamp(8000.0, 192_000.0);
        let nyquist = fs * 0.499;
        let f0 = self.frequency.clamp(10.0, nyquist);
        let q = self.q.clamp(0.01, 100.0);

        if self.gain_db.abs() < 1e-9
            && matches!(
                self.filter_type,
                BiquadFilterType::Peaking
                    | BiquadFilterType::LowShelf
                    | BiquadFilterType::HighShelf
            )
        {
            self.coeffs = BiquadCoefficients::IDENTITY;
            return;
        }

        let a = 10.0_f64.powf(self.gain_db / 40.0);
        let w0 = 2.0 * std::f64::consts::PI * f0 / fs;
        let (sin_w0, cos_w0) = w0.sin_cos();
        let alpha = sin_w0 / (2.0 * q);

        let (b0, b1, b2, a0, a1, a2) = match self.filter_type {
            BiquadFilterType::Peaking => (
                1.0 + alpha * a,
                -2.0 * cos_w0,
                1.0 - alpha * a,
                1.0 + alpha / a,
                -2.0 * cos_w0,
                1.0 - alpha / a,
            ),
            BiquadFilterType::LowShelf => {
                let two_sqrt_a_alpha = (a.sqrt() * sin_w0) / q;
                (
                    a * ((a + 1.0) - (a - 1.0) * cos_w0 + two_sqrt_a_alpha),
                    2.0 * a * ((a - 1.0) - (a + 1.0) * cos_w0),
                    a * ((a + 1.0) - (a - 1.0) * cos_w0 - two_sqrt_a_alpha),
                    (a + 1.0) + (a - 1.0) * cos_w0 + two_sqrt_a_alpha,
                    -2.0 * ((a - 1.0) + (a + 1.0) * cos_w0),
                    (a + 1.0) + (a - 1.0) * cos_w0 - two_sqrt_a_alpha,
                )
            }
            BiquadFilterType::HighShelf => {
                let two_sqrt_a_alpha = (a.sqrt() * sin_w0) / q;
                (
                    a * ((a + 1.0) + (a - 1.0) * cos_w0 + two_sqrt_a_alpha),
                    -2.0 * a * ((a - 1.0) + (a + 1.0) * cos_w0),
                    a * ((a + 1.0) + (a - 1.0) * cos_w0 - two_sqrt_a_alpha),
                    (a + 1.0) - (a - 1.0) * cos_w0 + two_sqrt_a_alpha,
                    2.0 * ((a - 1.0) - (a + 1.0) * cos_w0),
                    (a + 1.0) - (a - 1.0) * cos_w0 - two_sqrt_a_alpha,
                )
            }
            BiquadFilterType::LowPass => (
                (1.0 - cos_w0) / 2.0,
                1.0 - cos_w0,
                (1.0 - cos_w0) / 2.0,
                1.0 + alpha,
                -2.0 * cos_w0,
                1.0 - alpha,
            ),
            BiquadFilterType::HighPass => (
                (1.0 + cos_w0) / 2.0,
                -(1.0 + cos_w0),
                (1.0 + cos_w0) / 2.0,
                1.0 + alpha,
                -2.0 * cos_w0,
                1.0 - alpha,
            ),
            BiquadFilterType::BandPass => {
                (alpha, 0.0, -alpha, 1.0 + alpha, -2.0 * cos_w0, 1.0 - alpha)
            }
            BiquadFilterType::Notch => (
                1.0,
                -2.0 * cos_w0,
                1.0,
                1.0 + alpha,
                -2.0 * cos_w0,
                1.0 - alpha,
            ),
            BiquadFilterType::AllPass => (
                1.0 - alpha,
                -2.0 * cos_w0,
                1.0 + alpha,
                1.0 + alpha,
                -2.0 * cos_w0,
                1.0 - alpha,
            ),
        };

        let inv_a0 = 1.0 / a0;
        self.coeffs = BiquadCoefficients {
            b0: b0 * inv_a0,
            b1: b1 * inv_a0,
            b2: b2 * inv_a0,
            a1: a1 * inv_a0,
            a2: a2 * inv_a0,
        };
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct EqualizerPreset {
    pub name: String,
    pub gains: Vec<f64>,
}

pub const DEFAULT_BAND_FREQUENCIES: [f64; 10] = [
    31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0,
];

pub fn default_eq_presets() -> Vec<EqualizerPreset> {
    const SPECS: &[(&str, [f64; 10])] = &[
        ("Flat", [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]),
        (
            "Bass Booster",
            [6.0, 5.0, 4.0, 2.5, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        ),
        (
            "Bass Reducer",
            [-6.0, -5.0, -4.0, -2.5, -1.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        ),
        (
            "Treble Booster",
            [0.0, 0.0, 0.0, 0.0, 1.0, 2.0, 3.5, 4.5, 5.5, 6.0],
        ),
        (
            "Treble Reducer",
            [0.0, 0.0, 0.0, 0.0, -1.0, -2.0, -3.5, -4.5, -5.5, -6.0],
        ),
        (
            "Vocal Booster",
            [-2.0, -1.0, 0.0, 1.5, 4.0, 4.5, 3.5, 2.0, 0.5, 0.0],
        ),
        ("Rock", [4.5, 3.5, 2.5, 0.5, -1.0, 0.0, 2.0, 3.5, 4.5, 5.0]),
        ("Pop", [-1.0, 0.5, 2.0, 3.5, 4.0, 3.5, 2.5, 1.0, -0.5, -1.0]),
        (
            "Hip Hop",
            [6.0, 5.5, 4.0, 2.5, 0.0, 1.0, 2.0, 2.5, 3.0, 3.5],
        ),
        (
            "Electronic",
            [5.0, 4.5, 3.5, 1.0, -0.5, 0.5, 2.5, 4.0, 4.5, 5.0],
        ),
        ("Jazz", [3.0, 2.5, 1.5, 1.0, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5]),
        (
            "Classical",
            [4.0, 3.5, 2.5, 0.5, -1.0, 0.0, 1.5, 2.5, 3.5, 4.0],
        ),
        (
            "Acoustic",
            [3.0, 2.5, 2.0, 1.5, 1.0, 1.0, 2.0, 2.5, 3.0, 3.5],
        ),
        (
            "Deep",
            [5.5, 4.5, 3.0, 1.5, 0.5, -0.5, -1.0, -1.5, -2.5, -3.0],
        ),
    ];
    SPECS
        .iter()
        .map(|(name, gains)| EqualizerPreset {
            name: (*name).to_string(),
            gains: gains.to_vec(),
        })
        .collect()
}

/// Computes EBU R128 loudness gain multiplier with true-peak ceiling limiter.
pub fn compute_loudness_gain(
    profile: LoudnessProfile,
    track_lufs: f64,
    track_peak_linear: f64,
    extra_eq_boost_db: f64,
) -> f64 {
    let total_eq_linear = 10.0_f64.powf(extra_eq_boost_db / 20.0);
    if profile == LoudnessProfile::Off {
        if track_peak_linear * total_eq_linear > TRUE_PEAK_CEILING_LINEAR {
            return TRUE_PEAK_CEILING_LINEAR / (track_peak_linear * total_eq_linear);
        }
        return 1.0;
    }

    let target_lufs = match profile {
        LoudnessProfile::Normal => -14.0,
        LoudnessProfile::Loud => -11.0,
        LoudnessProfile::Quiet => -19.0,
        LoudnessProfile::Off => 0.0,
    };

    let delta_db = target_lufs - track_lufs;
    let raw_multiplier = 10.0_f64.powf(delta_db / 20.0);
    let projected_peak = track_peak_linear * raw_multiplier * total_eq_linear;

    if projected_peak > TRUE_PEAK_CEILING_LINEAR {
        let limited = TRUE_PEAK_CEILING_LINEAR / (track_peak_linear * total_eq_linear);
        return limited.clamp(0.05, 4.0);
    }

    raw_multiplier.clamp(0.05, 2.0)
}

// ---------------------------------------------------------------------------
// 1. Parametric EQ (RBJ Biquads + 10-Band EQ + ResponseCurve)
// ---------------------------------------------------------------------------

/// Parametric EQ filter types matching Mochy Music's RBJ cookbook modes.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum ParametricFilterType {
    /// Peaking EQ bell filter.
    PK,
    /// Low-shelf filter.
    LSC,
    /// High-shelf filter.
    HSC,
    /// Low-pass filter with Q.
    LPQ,
    /// High-pass filter with Q.
    HPQ,
}

impl From<ParametricFilterType> for BiquadFilterType {
    fn from(value: ParametricFilterType) -> Self {
        match value {
            ParametricFilterType::PK => BiquadFilterType::Peaking,
            ParametricFilterType::LSC => BiquadFilterType::LowShelf,
            ParametricFilterType::HSC => BiquadFilterType::HighShelf,
            ParametricFilterType::LPQ => BiquadFilterType::LowPass,
            ParametricFilterType::HPQ => BiquadFilterType::HighPass,
        }
    }
}

/// Single band in a parametric equalizer chain.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ParametricEqBand {
    pub frequency: f64,
    pub gain: f64,
    pub q: f64,
    pub filter_type: ParametricFilterType,
    pub enabled: bool,
}

impl ParametricEqBand {
    pub fn new(
        frequency: f64,
        gain: f64,
        q: f64,
        filter_type: ParametricFilterType,
        enabled: bool,
    ) -> Self {
        Self {
            frequency,
            gain,
            q,
            filter_type,
            enabled,
        }
    }

    /// Returns true if the band alters the audio signal (0 dB peaks/shelves are transparent).
    pub fn is_audible(&self) -> bool {
        self.enabled
            && match self.filter_type {
                ParametricFilterType::LPQ | ParametricFilterType::HPQ => true,
                _ => self.gain.abs() >= 0.05,
            }
    }
}

/// Parametric EQ profile with global preamp and up to 20 bands (or 10-band graphic preset).
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ParametricEq {
    pub preamp: f64,
    pub bands: Vec<ParametricEqBand>,
}

impl Default for ParametricEq {
    fn default() -> Self {
        Self::from_10_band_gains(&[0.0; 10], 0.0)
    }
}

impl ParametricEq {
    pub const MAX_BANDS: usize = 20;
    pub const MAX_GAIN_DB: f64 = 12.0;

    /// Builds a 10-band peaking EQ using `DEFAULT_BAND_FREQUENCIES` (31..16000 Hz).
    pub fn from_10_band_gains(gains: &[f64], preamp_db: f64) -> Self {
        let bands = DEFAULT_BAND_FREQUENCIES
            .iter()
            .enumerate()
            .map(|(i, &freq)| {
                let gain = gains.get(i).copied().unwrap_or(0.0);
                ParametricEqBand::new(freq, gain, 1.41, ParametricFilterType::PK, true)
            })
            .collect();
        Self {
            preamp: preamp_db,
            bands,
        }
    }
}

/// Precomputed trigonometric tables for fast multi-band EQ frequency response evaluation.
#[derive(Clone, Debug)]
pub struct ResponseCurve {
    frequencies: Vec<f64>,
    sample_rate: f64,
    cos1: Vec<f64>,
    cos2: Vec<f64>,
}

impl ResponseCurve {
    pub fn new(frequencies: Vec<f64>, sample_rate: f64) -> Self {
        let sr = sample_rate.max(1.0);
        let mut cos1 = Vec::with_capacity(frequencies.len());
        let mut cos2 = Vec::with_capacity(frequencies.len());
        for &f in &frequencies {
            let w = 2.0 * std::f64::consts::PI * f / sr;
            cos1.push(w.cos());
            cos2.push((2.0 * w).cos());
        }
        Self {
            frequencies,
            sample_rate: sr,
            cos1,
            cos2,
        }
    }

    /// Generates `count` frequencies spaced evenly on a logarithmic scale between `from` and `to` Hz.
    pub fn log_spaced(count: usize, from: f64, to: f64) -> Vec<f64> {
        if count == 0 {
            return Vec::new();
        }
        if count == 1 {
            return vec![from];
        }
        let lo = from.max(1.0).log10();
        let hi = to.max(from + 1.0).log10();
        (0..count)
            .map(|i| 10.0_f64.powf(lo + (hi - lo) * (i as f64) / ((count - 1) as f64)))
            .collect()
    }

    pub fn frequencies(&self) -> &[f64] {
        &self.frequencies
    }

    /// Accumulates a single band's dB magnitude response into `into`.
    pub fn accumulate(&self, band: &ParametricEqBand, into: &mut [f64]) {
        if !band.is_audible() {
            return;
        }
        let filter = BiquadFilter::new(
            band.filter_type.into(),
            band.frequency,
            band.gain,
            band.q.clamp(0.05, 30.0),
            self.sample_rate,
            1,
        );
        let c = filter.coefficients();
        let len = self.frequencies.len().min(into.len());
        for i in 0..len {
            let cos1 = self.cos1[i];
            let cos2 = self.cos2[i];
            let num = c.b0 * c.b0
                + c.b1 * c.b1
                + c.b2 * c.b2
                + 2.0 * (c.b0 * c.b1 + c.b1 * c.b2) * cos1
                + 2.0 * c.b0 * c.b2 * cos2;
            let den = 1.0
                + c.a1 * c.a1
                + c.a2 * c.a2
                + 2.0 * (c.a1 + c.a1 * c.a2) * cos1
                + 2.0 * c.a2 * cos2;
            into[i] += 10.0 * (num.max(1e-20) / den.max(1e-20)).log10();
        }
    }

    /// Computes the combined dB frequency response across all audible bands.
    pub fn response(&self, bands: &[ParametricEqBand]) -> Vec<f64> {
        let mut out = vec![0.0; self.frequencies.len()];
        for band in bands {
            self.accumulate(band, &mut out);
        }
        out
    }
}

/// Real-time parametric EQ cascade with preamp and lookahead peak limiter.
#[derive(Clone, Debug)]
pub struct ParametricEqProcessor {
    filters: Vec<BiquadFilter>,
    preamp_gain: f64,
    limiter: PeakLimiter,
    channels: usize,
    sample_rate: f64,
    work: Vec<f64>,
}

impl ParametricEqProcessor {
    pub fn new(eq: &ParametricEq, sample_rate: f64, channels: usize) -> Self {
        let ch = channels.clamp(1, 8);
        let sr = sample_rate.clamp(8000.0, 192_000.0);
        let mut proc = Self {
            filters: Vec::new(),
            preamp_gain: 1.0,
            limiter: PeakLimiter::new(sr, ch),
            channels: ch,
            sample_rate: sr,
            work: Vec::new(),
        };
        proc.apply_profile(eq);
        proc
    }

    pub fn apply_profile(&mut self, eq: &ParametricEq) {
        let nyquist = self.sample_rate * 0.5;
        self.preamp_gain = 10.0_f64.powf(eq.preamp / 20.0);
        self.filters = eq
            .bands
            .iter()
            .filter(|b| b.is_audible() && b.frequency < nyquist)
            .take(ParametricEq::MAX_BANDS)
            .map(|b| {
                BiquadFilter::new(
                    b.filter_type.into(),
                    b.frequency,
                    b.gain,
                    b.q.clamp(0.05, 30.0),
                    self.sample_rate,
                    self.channels,
                )
            })
            .collect();
    }

    pub fn reset(&mut self) {
        for f in &mut self.filters {
            f.reset();
        }
        self.limiter.reset();
    }

    pub fn latency_frames(&self) -> usize {
        self.limiter.latency_frames()
    }

    pub fn process_interleaved(&mut self, buffer: &mut [f32]) {
        let frames = buffer.len() / self.channels;
        if frames == 0 {
            return;
        }
        let count = frames * self.channels;
        if self.work.len() < count {
            self.work.resize(count, 0.0);
        }
        for i in 0..count {
            self.work[i] = f64::from(buffer[i]);
        }
        for f in &mut self.filters {
            for frame in 0..frames {
                let base = frame * self.channels;
                for c in 0..self.channels {
                    let s = self.work[base + c];
                    self.work[base + c] = f.process_sample(s, c);
                }
            }
        }
        if (self.preamp_gain - 1.0).abs() > f64::EPSILON {
            for s in &mut self.work[..count] {
                *s *= self.preamp_gain;
            }
        }
        self.limiter.process_f64(&mut self.work[..count], frames);
        for i in 0..count {
            buffer[i] = soft_knee_saturate(self.work[i], SOFT_KNEE_SPATIAL) as f32;
        }
    }
}

// ---------------------------------------------------------------------------
// 2. Lookahead Peak Limiter + tanh Soft-Knee Safety
// ---------------------------------------------------------------------------

pub const SOFT_KNEE_REVERB: f64 = 0.89;
pub const SOFT_KNEE_SPATIAL: f64 = 0.90;

/// Soft-knee hyperbolic-tangent saturation above `knee` (0..1) to prevent hard digital clipping.
#[inline]
pub fn soft_knee_saturate(sample: f64, knee: f64) -> f64 {
    let a = sample.abs();
    if a <= knee || knee >= 1.0 {
        sample.clamp(-1.0, 1.0)
    } else {
        let over = (a - knee) / (1.0 - knee);
        let shaped = knee + (1.0 - knee) * over.tanh();
        if sample < 0.0 {
            -shaped
        } else {
            shaped
        }
    }
}

/// Lookahead Peak Limiter (5 ms lookahead, 25 ms hold, 150 ms release, monotonic deque + moving average ramp).
#[derive(Clone, Debug)]
pub struct PeakLimiter {
    channels: usize,
    latency_frames: usize,
    window: usize,
    hold_frames: usize,
    release_step: f64,
    ceiling: f64,
    delay: Vec<f64>,
    delay_pos: usize,
    // Monotonic deque storing (frame_index, gain)
    min_deque: VecDeque<(u64, f64)>,
    // Moving-average smoothing buffer over `window` frames
    held: Vec<f64>,
    held_pos: usize,
    held_sum: f64,
    held_ones: usize,
    envelope: f64,
    hold_left: usize,
    frame: u64,
}

impl PeakLimiter {
    pub const LOOKAHEAD_SECONDS: f64 = 0.005;
    pub const HOLD_SECONDS: f64 = 0.025;
    pub const RELEASE_SECONDS: f64 = 0.150;
    pub const DEFAULT_CEILING: f64 = 1.0;
    const SETTLED: f64 = 1e-6;

    pub fn new(sample_rate: f64, channels: usize) -> Self {
        let sr = sample_rate.clamp(8000.0, 192_000.0);
        let ch = channels.clamp(1, 8);
        let latency_frames = (sr * Self::LOOKAHEAD_SECONDS).floor().max(1.0) as usize;
        let window = latency_frames + 1;
        let hold_frames = (sr * Self::HOLD_SECONDS).floor() as usize;
        let release_step = 1.0 - (-1.0 / (Self::RELEASE_SECONDS * sr)).exp();

        Self {
            channels: ch,
            latency_frames,
            window,
            hold_frames,
            release_step,
            ceiling: Self::DEFAULT_CEILING,
            delay: vec![0.0; latency_frames * ch],
            delay_pos: 0,
            min_deque: VecDeque::with_capacity(window),
            held: vec![1.0; window],
            held_pos: 0,
            held_sum: window as f64,
            held_ones: window,
            envelope: 1.0,
            hold_left: 0,
            frame: 0,
        }
    }

    pub fn latency_frames(&self) -> usize {
        self.latency_frames
    }

    pub fn is_resting(&self) -> bool {
        (self.envelope - 1.0).abs() < f64::EPSILON && self.held_ones == self.window
    }

    pub fn reset(&mut self) {
        self.delay.fill(0.0);
        self.delay_pos = 0;
        self.min_deque.clear();
        self.held.fill(1.0);
        self.held_pos = 0;
        self.held_sum = self.window as f64;
        self.held_ones = self.window;
        self.envelope = 1.0;
        self.hold_left = 0;
        self.frame = 0;
    }

    /// Headroom (dB) a boost at `frequency` can use before the limiter engages.
    pub fn boost_room_db(frequency: f64) -> f64 {
        4.0 + 3.0 * (frequency / 1000.0).log2().max(0.0)
    }

    /// Limits `buffer` (interleaved `f32`) in place; output is delayed by `latency_frames()`.
    pub fn process_interleaved(&mut self, buffer: &mut [f32]) {
        let frames = buffer.len() / self.channels;
        if frames == 0 {
            return;
        }
        let mut work: Vec<f64> = buffer[..frames * self.channels]
            .iter()
            .map(|&s| f64::from(s))
            .collect();
        self.process_f64(&mut work, frames);
        for (dst, src) in buffer[..frames * self.channels].iter_mut().zip(work) {
            *dst = src as f32;
        }
    }

    /// Limits `buffer` (interleaved `f64`) in place; output is delayed by `latency_frames()`.
    pub fn process_f64(&mut self, buffer: &mut [f64], frames: usize) {
        if self.channels == 0 || frames == 0 {
            return;
        }
        let count = frames * self.channels;
        if self.is_resting() && buffer[..count].iter().all(|s| s.abs() <= self.ceiling) {
            self.delay_only(&mut buffer[..count], frames);
            return;
        }

        let mut i = 0;
        for _ in 0..frames {
            let mut peak = 0.0_f64;
            for c in 0..self.channels {
                peak = peak.max(buffer[i + c].abs());
            }
            let needed = if peak > self.ceiling {
                self.ceiling / peak
            } else {
                1.0
            };
            if needed < 1.0 {
                self.hold_left = self.hold_frames;
            } else if self.hold_left > 0 {
                self.hold_left -= 1;
            }

            let recovered = self.envelope + (1.0 - self.envelope) * self.release_step;
            let resting = if self.hold_left > 0 {
                self.envelope
            } else if recovered > 1.0 - Self::SETTLED {
                1.0
            } else {
                recovered
            };
            self.envelope = needed.min(resting);

            let lowest = self.lowest_in_window(self.envelope);
            let gain = self.smooth(lowest);
            for c in 0..self.channels {
                let d = self.delay_pos + c;
                let late = self.delay[d];
                self.delay[d] = buffer[i + c];
                buffer[i + c] = late * gain;
            }
            self.delay_pos += self.channels;
            if self.delay_pos == self.delay.len() {
                self.delay_pos = 0;
            }
            i += self.channels;
            self.frame += 1;
        }
    }

    fn delay_only(&mut self, buffer: &mut [f64], frames: usize) {
        let mut i = 0;
        for _ in 0..frames {
            for c in 0..self.channels {
                let d = self.delay_pos + c;
                std::mem::swap(&mut self.delay[d], &mut buffer[i]);
                i += 1;
            }
            self.delay_pos += self.channels;
            if self.delay_pos == self.delay.len() {
                self.delay_pos = 0;
            }
        }
        self.frame += frames as u64;
        self.min_deque.clear();
    }

    fn lowest_in_window(&mut self, value: f64) -> f64 {
        let window_u64 = self.window as u64;
        while let Some(&(f, _)) = self.min_deque.front() {
            if self.frame >= window_u64 && f <= self.frame - window_u64 {
                self.min_deque.pop_front();
            } else {
                break;
            }
        }
        while let Some(&(_, g)) = self.min_deque.back() {
            if g < value {
                break;
            }
            self.min_deque.pop_back();
        }
        self.min_deque.push_back((self.frame, value));
        self.min_deque.front().map(|&(_, g)| g).unwrap_or(value)
    }

    fn smooth(&mut self, gain: f64) -> f64 {
        let oldest = self.held[self.held_pos];
        if (oldest - 1.0).abs() < f64::EPSILON {
            self.held_ones -= 1;
        }
        if (gain - 1.0).abs() < f64::EPSILON {
            self.held_ones += 1;
        }
        self.held_sum += gain - oldest;
        self.held[self.held_pos] = gain;
        self.held_pos += 1;
        if self.held_pos == self.window {
            self.held_pos = 0;
        }
        if self.held_ones == self.window {
            self.held_sum = self.window as f64;
            return 1.0;
        }
        self.held_sum / (self.window as f64)
    }
}

// ---------------------------------------------------------------------------
// 3. Freeverb / SpaceReverb
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum ReverbPreset {
    Room,
    Studio,
    Bathroom,
    Plate,
    Hall,
    Cathedral,
    Stadium,
    Dreamy,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ReverbParams {
    pub enabled: bool,
    pub mix: f32,
    pub room_size: f32,
    pub damping: f32,
    pub wet: f32,
    pub dry: f32,
    pub width: f32,
    pub pre_delay_ms: f32,
    pub low_cut_hz: f32,
}

impl Default for ReverbParams {
    fn default() -> Self {
        Self::from_preset(ReverbPreset::Room)
    }
}

impl ReverbParams {
    pub fn from_preset(preset: ReverbPreset) -> Self {
        let (mix, room_size, damping, wet, width, pre_delay_ms, low_cut_hz) = match preset {
            ReverbPreset::Room => (0.50, 0.55, 0.45, 0.60, 1.0, 12.0, 180.0),
            ReverbPreset::Studio => (0.40, 0.30, 0.65, 0.45, 0.8, 5.0, 250.0),
            ReverbPreset::Bathroom => (0.50, 0.42, 0.05, 0.70, 0.6, 2.0, 120.0),
            ReverbPreset::Plate => (0.45, 0.65, 0.10, 0.55, 1.0, 0.0, 300.0),
            ReverbPreset::Hall => (0.50, 0.78, 0.35, 0.60, 1.0, 25.0, 150.0),
            ReverbPreset::Cathedral => (0.55, 0.95, 0.20, 0.70, 1.0, 40.0, 120.0),
            ReverbPreset::Stadium => (0.60, 0.90, 0.50, 0.65, 1.0, 60.0, 200.0),
            ReverbPreset::Dreamy => (0.70, 0.93, 0.60, 0.85, 1.0, 30.0, 300.0),
        };
        Self {
            enabled: false,
            mix,
            room_size,
            damping,
            wet,
            dry: 1.0,
            width,
            pre_delay_ms,
            low_cut_hz,
        }
    }
}

#[derive(Clone, Debug)]
struct FreeverbComb {
    line: Vec<f32>,
    index: usize,
    store: f32,
    feedback: f32,
    damp1: f32,
    damp2: f32,
}

impl FreeverbComb {
    fn new(size: usize) -> Self {
        Self {
            line: vec![0.0; size.max(1)],
            index: 0,
            store: 0.0,
            feedback: 0.84,
            damp1: 0.2,
            damp2: 0.8,
        }
    }

    fn set(&mut self, feedback: f32, damp: f32) {
        self.feedback = feedback;
        self.damp1 = damp;
        self.damp2 = 1.0 - damp;
    }

    #[inline]
    fn process(&mut self, input: f32) -> f32 {
        let output = self.line[self.index];
        self.store = output * self.damp2 + self.store * self.damp1;
        self.line[self.index] = input + self.store * self.feedback;
        self.index += 1;
        if self.index == self.line.len() {
            self.index = 0;
        }
        output
    }

    fn clear(&mut self) {
        self.line.fill(0.0);
        self.store = 0.0;
    }
}

#[derive(Clone, Debug)]
struct FreeverbAllpass {
    line: Vec<f32>,
    index: usize,
}

impl FreeverbAllpass {
    fn new(size: usize) -> Self {
        Self {
            line: vec![0.0; size.max(1)],
            index: 0,
        }
    }

    #[inline]
    fn process(&mut self, input: f32) -> f32 {
        let buffered = self.line[self.index];
        self.line[self.index] = input + buffered * 0.5;
        self.index += 1;
        if self.index == self.line.len() {
            self.index = 0;
        }
        buffered - input
    }

    fn clear(&mut self) {
        self.line.fill(0.0);
    }
}

/// Jezar's Freeverb-based SpaceReverb with pre-delay, low-cut HPF, parameter gliding, and tanh soft-knee safety.
#[derive(Clone, Debug)]
pub struct SpaceReverb {
    sample_rate: f32,
    channels: usize,
    combs_l: Vec<FreeverbComb>,
    combs_r: Vec<FreeverbComb>,
    allpass_l: Vec<FreeverbAllpass>,
    allpass_r: Vec<FreeverbAllpass>,
    pre_delay: Vec<f32>,
    pre_delay_index: usize,
    low_cut_state: f32,
    low_cut_input: f32,
    amount: f32,
    wet1: f32,
    wet2: f32,
    dry_gain: f32,
    mix: f32,
    room_empty: bool,
    pub params: ReverbParams,
}

impl SpaceReverb {
    const COMB_TUNING: [usize; 8] = [1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617];
    const ALLPASS_TUNING: [usize; 4] = [556, 441, 341, 225];
    const STEREO_SPREAD: usize = 23;
    const FIXED_GAIN: f32 = 0.015;
    const SCALE_WET: f32 = 3.0;
    const SCALE_DAMP: f32 = 0.4;
    const SCALE_ROOM: f32 = 0.28;
    const OFFSET_ROOM: f32 = 0.7;
    const MAX_PRE_DELAY_MS: f32 = 150.0;
    const TOGGLE_SECONDS: f32 = 0.15;
    const ANTI_DENORMAL: f32 = 1e-18;

    pub fn new(sample_rate: f32, channels: usize, params: ReverbParams) -> Self {
        let sr = sample_rate.clamp(8000.0, 192_000.0);
        let ch = channels.clamp(1, 2);
        let k = sr / 44_100.0;
        let combs_l = Self::COMB_TUNING
            .iter()
            .map(|&t| FreeverbComb::new(((t as f32) * k).round() as usize))
            .collect();
        let combs_r = Self::COMB_TUNING
            .iter()
            .map(|&t| FreeverbComb::new((((t + Self::STEREO_SPREAD) as f32) * k).round() as usize))
            .collect();
        let allpass_l = Self::ALLPASS_TUNING
            .iter()
            .map(|&t| FreeverbAllpass::new(((t as f32) * k).round() as usize))
            .collect();
        let allpass_r = Self::ALLPASS_TUNING
            .iter()
            .map(|&t| {
                FreeverbAllpass::new((((t + Self::STEREO_SPREAD) as f32) * k).round() as usize)
            })
            .collect();
        let pre_delay_len = ((sr * Self::MAX_PRE_DELAY_MS / 1000.0).round() as usize) + 2;

        let mut rev = Self {
            sample_rate: sr,
            channels: ch,
            combs_l,
            combs_r,
            allpass_l,
            allpass_r,
            pre_delay: vec![0.0; pre_delay_len],
            pre_delay_index: 0,
            low_cut_state: 0.0,
            low_cut_input: 0.0,
            amount: if params.enabled { 1.0 } else { 0.0 },
            wet1: 0.0,
            wet2: 0.0,
            dry_gain: params.dry.clamp(0.0, 1.0),
            mix: params.mix.clamp(0.0, 1.0),
            room_empty: true,
            params,
        };
        rev.snap_gains();
        rev
    }

    pub fn snap_gains(&mut self) {
        self.amount = if self.params.enabled { 1.0 } else { 0.0 };
        let width = self.params.width.clamp(0.0, 1.0);
        let wet_level = self.params.wet.clamp(0.0, 1.0) * Self::SCALE_WET;
        self.wet1 = wet_level * (width / 2.0 + 0.5);
        self.wet2 = wet_level * ((1.0 - width) / 2.0);
        self.dry_gain = self.params.dry.clamp(0.0, 1.0);
        self.mix = self.params.mix.clamp(0.0, 1.0);
    }

    pub fn clear(&mut self) {
        for c in &mut self.combs_l {
            c.clear();
        }
        for c in &mut self.combs_r {
            c.clear();
        }
        for a in &mut self.allpass_l {
            a.clear();
        }
        for a in &mut self.allpass_r {
            a.clear();
        }
        self.pre_delay.fill(0.0);
        self.low_cut_state = 0.0;
        self.low_cut_input = 0.0;
        self.room_empty = true;
    }

    /// Processes interleaved mono or stereo `f32` audio in place.
    pub fn process_interleaved(&mut self, buffer: &mut [f32]) {
        let frames = buffer.len() / self.channels;
        if frames == 0 {
            return;
        }
        let target = if self.params.enabled { 1.0 } else { 0.0 };
        if target == 0.0 && self.amount == 0.0 {
            if !self.room_empty {
                self.clear();
            }
            return;
        }
        self.room_empty = false;

        let feedback = self.params.room_size.clamp(0.0, 1.0) * Self::SCALE_ROOM + Self::OFFSET_ROOM;
        let damp = self.params.damping.clamp(0.0, 1.0) * Self::SCALE_DAMP;
        for c in &mut self.combs_l {
            c.set(feedback, damp);
        }
        for c in &mut self.combs_r {
            c.set(feedback, damp);
        }

        let delay_frames = ((self.params.pre_delay_ms.clamp(0.0, Self::MAX_PRE_DELAY_MS) / 1000.0
            * self.sample_rate)
            .round() as usize)
            .min(self.pre_delay.len().saturating_sub(1));
        let low_cut =
            (-2.0 * PI * self.params.low_cut_hz.clamp(10.0, 2000.0) / self.sample_rate).exp();

        let width = self.params.width.clamp(0.0, 1.0);
        let wet_level = self.params.wet.clamp(0.0, 1.0) * Self::SCALE_WET;
        let target_wet1 = wet_level * (width / 2.0 + 0.5);
        let target_wet2 = wet_level * ((1.0 - width) / 2.0);
        let target_dry = self.params.dry.clamp(0.0, 1.0);
        let target_mix = self.params.mix.clamp(0.0, 1.0);

        let step = 1.0 / (frames as f32);
        let toggle_step = 1.0 / (self.sample_rate * Self::TOGGLE_SECONDS);
        let d_wet1 = (target_wet1 - self.wet1) * step;
        let d_wet2 = (target_wet2 - self.wet2) * step;
        let d_dry = (target_dry - self.dry_gain) * step;
        let d_mix = (target_mix - self.mix) * step;

        let pd_len = self.pre_delay.len();
        let mut idx = 0;
        for _ in 0..frames {
            let in_l = buffer[idx];
            let in_r = if self.channels == 2 {
                buffer[idx + 1]
            } else {
                in_l
            };

            self.amount = if target > self.amount {
                target.min(self.amount + toggle_step)
            } else {
                target.max(self.amount - toggle_step)
            };
            self.wet1 += d_wet1;
            self.wet2 += d_wet2;
            self.dry_gain += d_dry;
            self.mix += d_mix;

            let send = (in_l + in_r) * Self::FIXED_GAIN;
            self.pre_delay[self.pre_delay_index] = send;
            let read = (self.pre_delay_index + pd_len - delay_frames) % pd_len;
            self.pre_delay_index = (self.pre_delay_index + 1) % pd_len;
            let delayed = self.pre_delay[read];

            self.low_cut_state = low_cut * (self.low_cut_state + delayed - self.low_cut_input);
            self.low_cut_input = delayed;
            let input = self.low_cut_state + Self::ANTI_DENORMAL;

            let mut acc_l = 0.0_f32;
            for c in &mut self.combs_l {
                acc_l += c.process(input);
            }
            for a in &mut self.allpass_l {
                acc_l = a.process(acc_l);
            }

            let g = self.amount * self.mix;
            if self.channels == 2 {
                let mut acc_r = 0.0_f32;
                for c in &mut self.combs_r {
                    acc_r += c.process(input);
                }
                for a in &mut self.allpass_r {
                    acc_r = a.process(acc_r);
                }
                let room_l = acc_l * self.wet1 + acc_r * self.wet2 + in_l * self.dry_gain;
                let room_r = acc_r * self.wet1 + acc_l * self.wet2 + in_r * self.dry_gain;
                buffer[idx] =
                    soft_knee_saturate(f64::from(in_l + (room_l - in_l) * g), SOFT_KNEE_REVERB)
                        as f32;
                buffer[idx + 1] =
                    soft_knee_saturate(f64::from(in_r + (room_r - in_r) * g), SOFT_KNEE_REVERB)
                        as f32;
                idx += 2;
            } else {
                let room = acc_l * (self.wet1 + self.wet2) + in_l * self.dry_gain;
                buffer[idx] =
                    soft_knee_saturate(f64::from(in_l + (room - in_l) * g), SOFT_KNEE_REVERB)
                        as f32;
                idx += 1;
            }
        }

        self.wet1 = target_wet1;
        self.wet2 = target_wet2;
        self.dry_gain = target_dry;
        self.mix = target_mix;
    }
}

// ---------------------------------------------------------------------------
// 4. 3D Sims Spatialization State & Stereo Processing
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum StageSource {
    Vocal,
    Center,
    Left,
    Right,
    Sub,
    Ambience,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct StageNode {
    pub id: u32,
    pub source: StageSource,
    /// Normalized lateral coordinate (-1..1, negative left, positive right).
    pub x: f32,
    /// Normalized vertical coordinate (0..1, floor to ceiling).
    pub y: f32,
    /// Normalized depth coordinate (-1..1, positive ahead).
    pub z: f32,
    /// Linear gain multiplier.
    pub gain: f32,
    pub mute: bool,
    pub solo: bool,
    /// Ambience stereo spread (0..1).
    pub width: f32,
}

impl StageNode {
    pub fn new(id: u32, source: StageSource, x: f32, y: f32, z: f32) -> Self {
        Self {
            id,
            source,
            x,
            y,
            z,
            gain: 1.0,
            mute: false,
            solo: false,
            width: 0.6,
        }
    }

    pub fn from_db(id: u32, source: StageSource, x: f32, y: f32, z: f32, level_db: f32) -> Self {
        let mut node = Self::new(id, source, x, y, z);
        node.gain = 10.0_f32.powf(level_db / 20.0);
        node
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
pub struct StageListener {
    pub x: f32,
    pub y: f32,
    pub z: f32,
    pub yaw_deg: f32,
}

impl Default for StageListener {
    fn default() -> Self {
        Self {
            x: 0.0,
            y: 0.4,
            z: 0.0,
            yaw_deg: 0.0,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum StageWalls {
    Soft,
    Wood,
    Concrete,
}

impl StageWalls {
    pub fn acoustic_properties(self) -> (f32, f32) {
        match self {
            StageWalls::Soft => (0.45, 0.70),
            StageWalls::Wood => (0.22, 0.45),
            StageWalls::Concrete => (0.08, 0.15),
        }
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct SpatialStageState {
    pub enabled: bool,
    pub room_size: f32,
    pub walls: StageWalls,
    pub room_amount: f32,
    pub master_gain: f32,
    pub listener: StageListener,
    pub nodes: Vec<StageNode>,
}

impl Default for SpatialStageState {
    fn default() -> Self {
        Self::studio_preset()
    }
}

impl SpatialStageState {
    /// Default Studio 3D Sims room layout matching Mochy Music's `StagePresets.Default`.
    pub fn studio_preset() -> Self {
        Self {
            enabled: false,
            room_size: 0.18,
            walls: StageWalls::Wood,
            room_amount: 0.35,
            master_gain: 1.0,
            listener: StageListener {
                x: 0.0,
                y: 0.39,
                z: -0.2,
                yaw_deg: 0.0,
            },
            nodes: vec![
                StageNode::new(0, StageSource::Vocal, 0.0, 0.42, 0.45),
                StageNode::new(1, StageSource::Center, 0.0, 0.40, 0.52),
                StageNode::new(2, StageSource::Left, -0.62, 0.40, 0.42),
                StageNode::new(3, StageSource::Right, 0.62, 0.40, 0.42),
                StageNode::new(4, StageSource::Ambience, 0.0, 0.75, -0.70),
                StageNode::new(5, StageSource::Sub, 0.0, 0.06, 0.55),
            ],
        }
    }

    /// Room dimensions `(width, depth, height)` in metres.
    pub fn room_dimensions(&self) -> (f32, f32, f32) {
        let rs = self.room_size.clamp(0.0, 1.0);
        let width = 3.5 * (22.0_f32 / 3.5).powf(rs);
        let depth = width * 1.3;
        let height = 2.6 + 6.4 * rs.powf(1.5);
        (width, depth, height)
    }

    /// Computes effective linear gain for `node`, enforcing `mute`, `solo`, and per-source copy division.
    pub fn effective_gain(&self, node: &StageNode) -> f32 {
        let soloing = self.nodes.iter().any(|n| n.solo && !n.mute);
        if node.mute || (soloing && !node.solo) {
            return 0.0;
        }
        let copies = self
            .nodes
            .iter()
            .filter(|n| n.source == node.source)
            .count()
            .max(1) as f32;
        node.gain.max(0.0) / copies
    }
}

#[derive(Clone, Debug)]
struct HeadShadowEar {
    b0: f32,
    b1: f32,
    a1: f32,
    x1: f32,
    y1: f32,
    delay_samples: f32,
}

impl Default for HeadShadowEar {
    fn default() -> Self {
        Self {
            b0: 1.0,
            b1: 0.0,
            a1: 0.0,
            x1: 0.0,
            y1: 0.0,
            delay_samples: 0.0,
        }
    }
}

impl HeadShadowEar {
    /// Brown & Duda spherical head ITD + 1-pole head-shadowing shelf for a source-ear angle `theta_rad`.
    fn configure(&mut self, azimuth_deg: f64, ear_az_deg: f64, sample_rate: f64) {
        const HEAD_RADIUS: f64 = 0.0875;
        const SPEED_OF_SOUND: f64 = 343.0;
        const ALPHA_MIN: f64 = 0.1;
        const THETA_MIN: f64 = 150.0 * std::f64::consts::PI / 180.0;

        let mut d = (azimuth_deg - ear_az_deg) % 360.0;
        if d > 180.0 {
            d -= 360.0;
        }
        if d < -180.0 {
            d += 360.0;
        }
        let theta = d.abs().to_radians();
        let alpha = (1.0 + ALPHA_MIN / 2.0)
            + (1.0 - ALPHA_MIN / 2.0) * (theta / THETA_MIN * std::f64::consts::PI).cos();
        let w0 = SPEED_OF_SOUND / HEAD_RADIUS;
        let k = 2.0 * sample_rate;
        let norm = 2.0 * w0 + k;

        self.b0 = ((2.0 * w0 + alpha * k) / norm) as f32;
        self.b1 = ((2.0 * w0 - alpha * k) / norm) as f32;
        self.a1 = ((2.0 * w0 - k) / norm) as f32;

        let itd_sec = if theta < std::f64::consts::PI / 2.0 {
            -HEAD_RADIUS / SPEED_OF_SOUND * theta.cos()
        } else {
            HEAD_RADIUS / SPEED_OF_SOUND * (theta - std::f64::consts::PI / 2.0)
        };
        // Shift by +HEAD_RADIUS/SPEED_OF_SOUND so causal delay >= 0
        let shifted = itd_sec + HEAD_RADIUS / SPEED_OF_SOUND;
        self.delay_samples = (shifted * sample_rate).max(0.0) as f32;
    }

    #[inline]
    fn process_filter(&mut self, x: f32) -> f32 {
        let y = self.b0 * x + self.b1 * self.x1 - self.a1 * self.y1;
        self.x1 = x;
        self.y1 = y;
        y
    }
}

#[derive(Clone, Debug)]
struct WallEcho {
    delay: [f32; 2],
    gain: [f32; 2],
    coef: [f32; 2],
    state: [f32; 2],
}

impl Default for WallEcho {
    fn default() -> Self {
        Self {
            delay: [0.0; 2],
            gain: [0.0; 2],
            coef: [1.0; 2],
            state: [0.0; 2],
        }
    }
}

#[derive(Clone, Debug)]
struct NodeRuntime {
    delay_line: Vec<f32>,
    write_pos: usize,
    ears: [HeadShadowEar; 2],
    direct_gain: [f32; 2],
    air_coef: f32,
    air_state: [f32; 2],
    echoes: [WallEcho; 6],
}

impl NodeRuntime {
    fn new(line_len: usize) -> Self {
        Self {
            delay_line: vec![0.0; line_len.max(64)],
            write_pos: 0,
            ears: [HeadShadowEar::default(), HeadShadowEar::default()],
            direct_gain: [0.0; 2],
            air_coef: 1.0,
            air_state: [0.0; 2],
            echoes: std::array::from_fn(|_| WallEcho::default()),
        }
    }

    #[inline]
    fn read_delay(&self, delay_samples: f32) -> f32 {
        let len = self.delay_line.len();
        let d = delay_samples.clamp(0.0, (len - 3) as f32);
        let whole = d as usize;
        let frac = d - (whole as f32);
        let p0 = (self.write_pos + len - 1 - whole) % len;
        let p1 = if p0 == 0 { len - 1 } else { p0 - 1 };
        self.delay_line[p0] + (self.delay_line[p1] - self.delay_line[p0]) * frac
    }

    #[inline]
    fn push(&mut self, sample: f32) {
        self.delay_line[self.write_pos] = sample;
        self.write_pos = (self.write_pos + 1) % self.delay_line.len();
    }

    fn clear(&mut self) {
        self.delay_line.fill(0.0);
        self.write_pos = 0;
        for ear in &mut self.ears {
            ear.x1 = 0.0;
            ear.y1 = 0.0;
        }
        self.air_state = [0.0; 2];
        for e in &mut self.echoes {
            e.state = [0.0; 2];
        }
    }
}

/// Stereo 3D Sims spatializer implementing ITD/ILD/head-shadow + 6-wall early reflections.
#[derive(Clone, Debug)]
pub struct SpatialStageProcessor {
    sample_rate: f32,
    state: SpatialStageState,
    runtimes: Vec<NodeRuntime>,
    sub_lpf: BiquadFilter,
    vocal_hpf: BiquadFilter,
}

impl SpatialStageProcessor {
    const SPEED_OF_SOUND: f32 = 343.0;
    const REF_DISTANCE: f32 = 2.0;
    const SUB_REF_DISTANCE: f32 = 3.0;
    const HEAD_RADIUS_SECONDS: f32 = 0.00066;
    const ECHO_LEVEL: f32 = 0.7;
    const ONE_SIDE_TRIM: f32 = std::f32::consts::FRAC_1_SQRT_2;

    pub fn new(sample_rate: f32, state: SpatialStageState) -> Self {
        let sr = sample_rate.clamp(8000.0, 192_000.0);
        let sub_lpf = BiquadFilter::new(
            BiquadFilterType::LowPass,
            120.0,
            0.0,
            0.707,
            f64::from(sr),
            1,
        );
        let vocal_hpf = BiquadFilter::new(
            BiquadFilterType::HighPass,
            220.0,
            0.0,
            0.707,
            f64::from(sr),
            1,
        );
        let mut proc = Self {
            sample_rate: sr,
            state,
            runtimes: Vec::new(),
            sub_lpf,
            vocal_hpf,
        };
        proc.rebuild_geometry();
        proc
    }

    pub fn state(&self) -> &SpatialStageState {
        &self.state
    }

    pub fn set_state(&mut self, state: SpatialStageState) {
        self.state = state;
        self.rebuild_geometry();
    }

    pub fn clear(&mut self) {
        for rt in &mut self.runtimes {
            rt.clear();
        }
        self.sub_lpf.reset();
        self.vocal_hpf.reset();
    }

    fn to_head(world: [f32; 3], listener: [f32; 3], yaw_deg: f32) -> ([f32; 3], f32) {
        let vx = world[0] - listener[0];
        let vy = world[1] - listener[1];
        let vz = world[2] - listener[2];
        let yaw = yaw_deg.to_radians();
        let (s, c) = yaw.sin_cos();
        let hx = vx * c - vz * s;
        let hz = vx * s + vz * c;
        let dist = (hx * hx + vy * vy + hz * hz).sqrt().max(0.2);
        ([hx / dist, vy / dist, hz / dist], dist)
    }

    fn one_pole(sample_rate: f32, cutoff_hz: f32) -> f32 {
        let wc = 2.0 * PI * cutoff_hz.clamp(20.0, sample_rate * 0.45);
        1.0 - (-wc / sample_rate).exp()
    }

    fn rebuild_geometry(&mut self) {
        let line_len = (0.35 * self.sample_rate).round() as usize + 64;
        if self.runtimes.len() != self.state.nodes.len() {
            self.runtimes = (0..self.state.nodes.len())
                .map(|_| NodeRuntime::new(line_len))
                .collect();
        }

        let (w, d, h) = self.state.room_dimensions();
        let listener_m = [
            self.state.listener.x * w * 0.5,
            self.state.listener.y * h,
            self.state.listener.z * d * 0.5,
        ];
        let yaw = self.state.listener.yaw_deg;
        let (absorb, damp) = self.state.walls.acoustic_properties();
        let reflect = (1.0 - absorb).max(0.0).sqrt();
        let wall_cut = 16000.0 - 12500.0 * damp;

        for (idx, node) in self.state.nodes.iter().enumerate() {
            let eff_gain = self.state.effective_gain(node);
            let rt = &mut self.runtimes[idx];
            if eff_gain <= 0.0 {
                rt.direct_gain = [0.0, 0.0];
                continue;
            }

            let pos = [node.x * w * 0.5, node.y * h, node.z * d * 0.5];
            let (head, dist) = Self::to_head(pos, listener_m, yaw);
            let az_deg = f64::from(head[0]).atan2(f64::from(head[2])).to_degrees();

            if node.source == StageSource::Sub {
                let near = (Self::SUB_REF_DISTANCE / dist).clamp(0.1, 2.0);
                let side = head[0].abs();
                let far_ear = if head[0] >= 0.0 { 0 } else { 1 };
                rt.direct_gain = [eff_gain * near, eff_gain * near];
                rt.direct_gain[far_ear] *= 1.0 - 0.25 * side;
                rt.ears[far_ear].delay_samples =
                    Self::HEAD_RADIUS_SECONDS * self.sample_rate * side;
                rt.ears[1 - far_ear].delay_samples = 0.0;
                rt.ears[0].b0 = 1.0;
                rt.ears[0].b1 = 0.0;
                rt.ears[0].a1 = 0.0;
                rt.ears[1].b0 = 1.0;
                rt.ears[1].b1 = 0.0;
                rt.ears[1].a1 = 0.0;
                rt.air_coef = 1.0;
                for e in &mut rt.echoes {
                    e.gain = [0.0, 0.0];
                }
                continue;
            }

            let one_side = !matches!(node.source, StageSource::Vocal | StageSource::Center);
            let near = (Self::REF_DISTANCE / dist).clamp(0.06, 2.5);
            let trim = if one_side { Self::ONE_SIDE_TRIM } else { 1.0 };
            let dg = eff_gain * near * trim;
            rt.direct_gain = [dg, dg];

            rt.ears[0].configure(az_deg, -90.0, f64::from(self.sample_rate));
            rt.ears[1].configure(az_deg, 90.0, f64::from(self.sample_rate));

            let air_cut = 22000.0 / (1.0 + (dist - Self::REF_DISTANCE).max(0.0) / 10.0);
            rt.air_coef = Self::one_pole(self.sample_rate, air_cut);

            let max_delay = (rt.delay_line.len().saturating_sub(8)) as f32;
            for (wall, echo) in rt.echoes.iter_mut().enumerate() {
                let mut image = pos;
                match wall {
                    0 => image[0] = w - image[0],
                    1 => image[0] = -w - image[0],
                    2 => image[1] = -image[1],
                    3 => image[1] = 2.0 * h - image[1],
                    4 => image[2] = d - image[2],
                    _ => image[2] = -d - image[2],
                }
                let (dir, far) = Self::to_head(image, listener_m, yaw);
                let base_delay =
                    ((far - dist) / Self::SPEED_OF_SOUND * self.sample_rate).clamp(0.0, max_delay);
                let echo_gain = reflect
                    * (Self::REF_DISTANCE / far).min(1.5)
                    * eff_gain
                    * self.state.room_amount.clamp(0.0, 1.0)
                    * Self::ECHO_LEVEL;

                let side = dir[0].abs();
                let far_ear = if dir[0] >= 0.0 { 0 } else { 1 };
                let mut delays = [base_delay, base_delay];
                let mut gains = [echo_gain, echo_gain];
                let mut cuts = [wall_cut, wall_cut];
                delays[far_ear] = (base_delay
                    + Self::HEAD_RADIUS_SECONDS * self.sample_rate * side)
                    .min(max_delay);
                gains[far_ear] *= 1.0 - 0.45 * side;
                cuts[far_ear] *= 1.0 - 0.60 * side;

                echo.delay = delays;
                echo.gain = gains;
                echo.coef = [
                    Self::one_pole(self.sample_rate, cuts[0]),
                    Self::one_pole(self.sample_rate, cuts[1]),
                ];
            }
        }
    }

    /// Processes interleaved stereo `f32` samples in place.
    pub fn process_interleaved_stereo(&mut self, buffer: &mut [f32]) {
        if !self.state.enabled {
            return;
        }
        let frames = buffer.len() / 2;
        for f in 0..frames {
            let in_l = buffer[f * 2];
            let in_r = buffer[f * 2 + 1];
            let mid = (in_l + in_r) * 0.5;
            let side = (in_l - in_r) * 0.5;
            let sub_sig = self.sub_lpf.process_sample(f64::from(mid), 0) as f32 * 1.4;
            let vocal_sig = self.vocal_hpf.process_sample(f64::from(mid), 0) as f32;

            let mut out_l = 0.0_f32;
            let mut out_r = 0.0_f32;

            for (idx, node) in self.state.nodes.iter().enumerate() {
                let rt = &mut self.runtimes[idx];
                if rt.direct_gain[0] <= 0.0 && rt.direct_gain[1] <= 0.0 {
                    continue;
                }
                let x = match node.source {
                    StageSource::Vocal => vocal_sig,
                    StageSource::Center => mid,
                    StageSource::Left => in_l,
                    StageSource::Right => in_r,
                    StageSource::Sub => sub_sig,
                    StageSource::Ambience => side,
                };
                rt.push(x);

                for ear in 0..2 {
                    let delayed = rt.read_delay(rt.ears[ear].delay_samples);
                    let shadowed = rt.ears[ear].process_filter(delayed);
                    rt.air_state[ear] +=
                        (shadowed * rt.direct_gain[ear] - rt.air_state[ear]) * rt.air_coef;
                    let mut ear_sum = rt.air_state[ear];

                    if node.source != StageSource::Sub {
                        for w in 0..6 {
                            let delay = rt.echoes[w].delay[ear];
                            let gain = rt.echoes[w].gain[ear];
                            let s = rt.read_delay(delay) * gain;
                            let e = &mut rt.echoes[w];
                            e.state[ear] += (s - e.state[ear]) * e.coef[ear];
                            ear_sum += e.state[ear];
                        }
                    }
                    if ear == 0 {
                        out_l += ear_sum;
                    } else {
                        out_r += ear_sum;
                    }
                }
            }

            let m = self.state.master_gain;
            buffer[f * 2] = soft_knee_saturate(f64::from(out_l * m), SOFT_KNEE_SPATIAL) as f32;
            buffer[f * 2 + 1] = soft_knee_saturate(f64::from(out_r * m), SOFT_KNEE_SPATIAL) as f32;
        }
    }
}

pub const SOFT_KNEE_ATMOS: f64 = 0.90;

/// Downmixes a stereo `(l, r)` sample pair to mono using `0.5 * (L + R)`.
#[inline]
pub fn mono_downmix(l: f32, r: f32) -> f32 {
    0.5 * (l + r)
}

/// Applies in-place mono downmix to an interleaved stereo `f32` buffer.
pub fn mono_downmix_interleaved_stereo(buffer: &mut [f32]) {
    let (frames, _) = buffer.as_chunks_mut::<2>();
    for frame in frames {
        let m = mono_downmix(frame[0], frame[1]);
        frame[0] = m;
        frame[1] = m;
    }
}

/// 8D Audio constant-power sinusoidal panner (`0.05..0.5 Hz`, depth `0..1`).
#[derive(Clone, Debug)]
pub struct EightDProcessor {
    sample_rate: f32,
    pub enabled: bool,
    rate_hz: f32,
    depth: f32,
    phase: f32,
}

impl EightDProcessor {
    pub fn new(sample_rate: f32) -> Self {
        Self {
            sample_rate: sample_rate.clamp(8000.0, 192_000.0),
            enabled: false,
            rate_hz: 0.15,
            depth: 1.0,
            phase: 0.0,
        }
    }

    pub fn set_params(&mut self, enabled: bool, rate_hz: f32, depth: f32) {
        self.enabled = enabled;
        self.rate_hz = rate_hz.clamp(0.05, 0.5);
        self.depth = depth.clamp(0.0, 1.0);
    }

    pub fn rate_hz(&self) -> f32 {
        self.rate_hz
    }

    pub fn depth(&self) -> f32 {
        self.depth
    }

    pub fn reset(&mut self) {
        self.phase = 0.0;
    }

    /// Processes interleaved stereo `f32` samples in place with constant-power panning.
    pub fn process_interleaved_stereo(&mut self, buffer: &mut [f32]) {
        if !self.enabled {
            return;
        }
        let phase_inc = 2.0 * PI * self.rate_hz / self.sample_rate;
        let side_scale = 1.0 - 0.5 * self.depth;
        let (frames, _) = buffer.as_chunks_mut::<2>();
        for frame in frames {
            let l = frame[0];
            let r = frame[1];
            let pan = self.phase.sin() * self.depth; // [-1, 1]
            let theta = (pan + 1.0) * 0.25 * PI; // [0, PI/2]
            let gain_l = theta.cos() * std::f32::consts::SQRT_2;
            let gain_r = theta.sin() * std::f32::consts::SQRT_2;

            let mid = mono_downmix(l, r);
            let side = 0.5 * (l - r) * side_scale;
            frame[0] = mid * gain_l + side;
            frame[1] = mid * gain_r - side;

            self.phase += phase_inc;
            if self.phase >= 2.0 * PI {
                self.phase -= 2.0 * PI;
            }
        }
    }
}

/// Virtualized Dolby Atmos-style processor: height/width crossfeed, subtle sub-bass shelf,
/// and soft-knee ceiling.
#[derive(Clone, Debug)]
pub struct DolbyAtmosProcessor {
    pub enabled: bool,
    sub_shelf: BiquadFilter,
    height_shelf: BiquadFilter,
    delay_l: Vec<f32>,
    delay_r: Vec<f32>,
    write_pos: usize,
    cross_delay: usize,
    height_delay: usize,
}

impl DolbyAtmosProcessor {
    const DELAY_CAPACITY: usize = 512;

    pub fn new(sample_rate: f32) -> Self {
        let sr = sample_rate.clamp(8000.0, 192_000.0);
        let sr_f64 = f64::from(sr);
        let cross_delay = ((0.00035 * sr).round() as usize).clamp(1, Self::DELAY_CAPACITY - 1);
        let height_delay = ((0.0018 * sr).round() as usize).clamp(2, Self::DELAY_CAPACITY - 1);
        Self {
            enabled: false,
            sub_shelf: BiquadFilter::new(BiquadFilterType::LowShelf, 85.0, 2.5, 0.707, sr_f64, 2),
            height_shelf: BiquadFilter::new(
                BiquadFilterType::HighShelf,
                6500.0,
                2.0,
                0.707,
                sr_f64,
                2,
            ),
            delay_l: vec![0.0; Self::DELAY_CAPACITY],
            delay_r: vec![0.0; Self::DELAY_CAPACITY],
            write_pos: 0,
            cross_delay,
            height_delay,
        }
    }

    pub fn set_enabled(&mut self, enabled: bool) {
        self.enabled = enabled;
    }

    pub fn reset(&mut self) {
        self.sub_shelf.reset();
        self.height_shelf.reset();
        self.delay_l.fill(0.0);
        self.delay_r.fill(0.0);
        self.write_pos = 0;
    }

    /// Processes interleaved stereo `f32` samples in place.
    pub fn process_interleaved_stereo(&mut self, buffer: &mut [f32]) {
        if !self.enabled {
            return;
        }
        let cap = Self::DELAY_CAPACITY;
        let (frames, _) = buffer.as_chunks_mut::<2>();
        for frame in frames {
            let l_sub = self.sub_shelf.process_sample(f64::from(frame[0]), 0);
            let r_sub = self.sub_shelf.process_sample(f64::from(frame[1]), 1);
            let l_eq = self.height_shelf.process_sample(l_sub, 0) as f32;
            let r_eq = self.height_shelf.process_sample(r_sub, 1) as f32;

            self.delay_l[self.write_pos] = l_eq;
            self.delay_r[self.write_pos] = r_eq;

            let cross_idx = (self.write_pos + cap - self.cross_delay) % cap;
            let height_idx = (self.write_pos + cap - self.height_delay) % cap;

            let cross_l = self.delay_l[cross_idx];
            let cross_r = self.delay_r[cross_idx];
            let height_l = self.delay_l[height_idx];
            let height_r = self.delay_r[height_idx];

            let mid = 0.5 * (l_eq + r_eq);
            let side = 0.5 * (l_eq - r_eq) * 1.35;

            let out_l = mid + side - 0.14 * cross_r + 0.12 * (height_l - 0.5 * height_r);
            let out_r = mid - side - 0.14 * cross_l + 0.12 * (height_r - 0.5 * height_l);

            frame[0] = soft_knee_saturate(f64::from(out_l), SOFT_KNEE_ATMOS) as f32;
            frame[1] = soft_knee_saturate(f64::from(out_r), SOFT_KNEE_ATMOS) as f32;

            self.write_pos = (self.write_pos + 1) % cap;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn biquad_peaking_boosts_center_frequency() {
        let filter = BiquadFilter::new(BiquadFilterType::Peaking, 1000.0, 6.0, 1.4, 44100.0, 2);
        let gain_at_1k = filter.evaluate_gain_db(1000.0);
        assert!((gain_at_1k - 6.0).abs() < 0.25);
        assert!(filter.evaluate_gain_db(50.0).abs() < 0.25);
    }

    #[test]
    fn loudness_normalizer_protects_true_peak() {
        let gain = compute_loudness_gain(LoudnessProfile::Normal, -20.0, 0.9, 3.0);
        assert!(gain * 0.9 * 10.0_f64.powf(3.0 / 20.0) <= TRUE_PEAK_CEILING_LINEAR + 1e-9);
    }

    #[test]
    fn parametric_eq_and_response_curve_match_bands() {
        let freqs = ResponseCurve::log_spaced(64, 20.0, 20_000.0);
        assert_eq!(freqs.len(), 64);
        assert!((freqs[0] - 20.0).abs() < 1e-6);
        assert!((freqs[63] - 20_000.0).abs() < 1e-3);

        let eq = ParametricEq::from_10_band_gains(
            &[6.0, 0.0, 0.0, 0.0, 0.0, -4.0, 0.0, 0.0, 0.0, 0.0],
            0.0,
        );
        assert_eq!(eq.bands.len(), 10);
        assert_eq!(eq.bands[0].frequency, 31.0);
        assert_eq!(eq.bands[5].frequency, 1000.0);

        let curve = ResponseCurve::new(vec![31.0, 1000.0], 48_000.0);
        let db = curve.response(&eq.bands);
        assert!((db[0] - 6.0).abs() < 0.25);
        assert!((db[1] + 4.0).abs() < 0.25);
    }

    #[test]
    fn parametric_filter_types_lsc_hsc_lpq_hpq_behave_as_expected() {
        let curve = ResponseCurve::new(vec![50.0, 1000.0, 15_000.0], 48_000.0);
        let lsc = ParametricEqBand::new(200.0, 6.0, 0.707, ParametricFilterType::LSC, true);
        let hsc = ParametricEqBand::new(5000.0, -6.0, 0.707, ParametricFilterType::HSC, true);
        let lpq = ParametricEqBand::new(1000.0, 0.0, 0.707, ParametricFilterType::LPQ, true);
        let hpq = ParametricEqBand::new(1000.0, 0.0, 0.707, ParametricFilterType::HPQ, true);

        let lsc_resp = curve.response(&[lsc]);
        assert!(lsc_resp[0] > 4.5 && lsc_resp[2].abs() < 0.2);

        let hsc_resp = curve.response(&[hsc]);
        assert!(hsc_resp[2] < -4.5 && hsc_resp[0].abs() < 0.2);

        let lpq_resp = curve.response(&[lpq]);
        assert!(lpq_resp[0].abs() < 0.2 && lpq_resp[2] < -20.0);

        let hpq_resp = curve.response(&[hpq]);
        assert!(hpq_resp[0] < -20.0 && hpq_resp[2].abs() < 0.2);
    }

    #[test]
    fn peak_limiter_enforces_ceiling_and_soft_knee_bounds() {
        let mut limiter = PeakLimiter::new(48_000.0, 2);
        assert_eq!(limiter.latency_frames(), 240); // 5 ms at 48 kHz
        assert!(limiter.is_resting());

        // 1000 frames of hot 2.0 amplitude stereo signal + 500 frames of silence to drain lookahead
        let mut buf = vec![2.0_f64; 1000 * 2];
        buf.extend(vec![0.0_f64; 500 * 2]);
        limiter.process_f64(&mut buf, 1500);

        let max_out = buf.iter().fold(0.0_f64, |acc, &x| acc.max(x.abs()));
        assert!(
            max_out <= 1.0 + 1e-6,
            "Peak limiter exceeded ceiling: {max_out}"
        );
        assert!(
            max_out > 0.5,
            "Peak limiter over-attenuated signal: {max_out}"
        );

        assert!((soft_knee_saturate(0.5, SOFT_KNEE_REVERB) - 0.5).abs() < 1e-9);
        assert!(soft_knee_saturate(5.0, SOFT_KNEE_REVERB) <= 1.0);
        assert!(soft_knee_saturate(-5.0, SOFT_KNEE_REVERB) >= -1.0);
    }

    #[test]
    fn space_reverb_presets_and_tail_generation() {
        for preset in [
            ReverbPreset::Room,
            ReverbPreset::Studio,
            ReverbPreset::Bathroom,
            ReverbPreset::Plate,
            ReverbPreset::Hall,
            ReverbPreset::Cathedral,
        ] {
            let mut params = ReverbParams::from_preset(preset);
            params.enabled = true;
            let mut rev = SpaceReverb::new(44_100.0, 2, params);

            // Impulse at frame 0, then 4096 frames of silence so pre-delay + comb lines ring out
            let mut buf = vec![0.0_f32; 4096 * 2];
            buf[0] = 0.8;
            buf[1] = 0.8;
            rev.process_interleaved(&mut buf);

            let tail_energy: f32 = buf[5600..].iter().map(|s| s * s).sum();
            assert!(
                tail_energy > 1e-6,
                "Expected non-zero reverb tail for preset {preset:?}"
            );
        }
    }

    #[test]
    fn spatial_stage_3d_sims_itd_ild_and_solo_mute() {
        let mut state = SpatialStageState::studio_preset();
        state.enabled = true;
        // Isolate Vocal node and pan it hard right (x = +1.0)
        for node in &mut state.nodes {
            if node.source == StageSource::Vocal {
                node.x = 1.0;
                node.z = 0.0;
                node.solo = true;
            }
        }
        let mut proc = SpatialStageProcessor::new(48_000.0, state);
        let mut buf = vec![0.0_f32; 512 * 2];
        for i in 0..512 {
            let s = (2.0 * std::f32::consts::PI * 1000.0 * (i as f32) / 48_000.0).sin() * 0.5;
            buf[i * 2] = s;
            buf[i * 2 + 1] = s;
        }
        proc.process_interleaved_stereo(&mut buf);

        let left_energy: f32 = buf.iter().step_by(2).map(|s| s * s).sum();
        let right_energy: f32 = buf.iter().skip(1).step_by(2).map(|s| s * s).sum();
        assert!(
            right_energy > left_energy * 1.2,
            "Expected right ear louder than left for hard-right node: L={left_energy}, R={right_energy}"
        );

        // Muting all nodes drops effective_gain to 0 and silences output
        let mut muted_state = proc.state().clone();
        for node in &mut muted_state.nodes {
            node.mute = true;
        }
        assert_eq!(muted_state.effective_gain(&muted_state.nodes[0]), 0.0);
        proc.set_state(muted_state);
        proc.clear();
        let mut silent_buf = vec![0.4_f32; 128 * 2];
        proc.process_interleaved_stereo(&mut silent_buf);
        let energy: f32 = silent_buf.iter().map(|s| s * s).sum();
        assert!(energy < 1e-9, "Expected silence when all nodes are muted");
    }

    #[test]
    fn eight_d_processor_clamps_params_and_preserves_constant_power() {
        let mut proc = EightDProcessor::new(48_000.0);
        proc.set_params(true, 2.0, 1.5);
        assert!((proc.rate_hz() - 0.5).abs() < 1e-6);
        assert!((proc.depth() - 1.0).abs() < 1e-6);

        proc.set_params(true, 0.01, -0.5);
        assert!((proc.rate_hz() - 0.05).abs() < 1e-6);
        assert!((proc.depth() - 0.0).abs() < 1e-6);

        // Constant-power check at 0.5 Hz over 2 seconds (1 full cycle) with centered mono-in-stereo signal
        proc.set_params(true, 0.5, 1.0);
        proc.reset();
        let frames = 96_000;
        let mut buf = vec![0.5_f32; frames * 2];
        proc.process_interleaved_stereo(&mut buf);

        for f in 0..frames {
            let l = buf[f * 2];
            let r = buf[f * 2 + 1];
            let power = l * l + r * r;
            assert!(
                (power - 0.5).abs() < 1e-4,
                "Constant power violated at frame {f}: L={l}, R={r}, power={power}"
            );
        }

        // Verify left/right panning actually oscillates across the cycle
        let quarter = frames / 4; // sin(PI/2) = +1 -> pan right
        let three_quarter = (3 * frames) / 4; // sin(3*PI/2) = -1 -> pan left
        assert!(buf[quarter * 2 + 1] > buf[quarter * 2] * 10.0);
        assert!(buf[three_quarter * 2] > buf[three_quarter * 2 + 1] * 10.0);
    }

    #[test]
    fn mono_downmix_averages_stereo_channels() {
        assert!((mono_downmix(0.8, -0.2) - 0.3).abs() < 1e-6);
        assert!((mono_downmix(1.0, -1.0)).abs() < 1e-6);

        let mut buf = vec![0.8_f32, 0.2, -0.6, 0.4];
        mono_downmix_interleaved_stereo(&mut buf);
        assert!((buf[0] - 0.5).abs() < 1e-6);
        assert!((buf[1] - 0.5).abs() < 1e-6);
        assert!((buf[2] + 0.1).abs() < 1e-6);
        assert!((buf[3] + 0.1).abs() < 1e-6);
    }

    #[test]
    fn dolby_atmos_processor_widens_boosts_sub_and_respects_ceiling() {
        let mut proc = DolbyAtmosProcessor::new(48_000.0);
        proc.set_enabled(true);

        // 1. Sub-bass 50 Hz sine should receive subtle positive shelf boost
        let frames = 4096;
        let mut sub_buf = vec![0.0_f32; frames * 2];
        for i in 0..frames {
            let s = (2.0 * PI * 50.0 * (i as f32) / 48_000.0).sin() * 0.25;
            sub_buf[i * 2] = s;
            sub_buf[i * 2 + 1] = s;
        }
        let in_energy: f32 = sub_buf[2048..].iter().map(|s| s * s).sum();
        proc.process_interleaved_stereo(&mut sub_buf);
        let out_energy: f32 = sub_buf[2048..].iter().map(|s| s * s).sum();
        assert!(
            out_energy > in_energy * 1.1,
            "Expected sub-bass shelf boost: in={in_energy}, out={out_energy}"
        );

        // 2. Soft-knee ceiling prevents clipping on hot stereo signal
        proc.reset();
        let mut hot_buf = vec![0.0_f32; 512 * 2];
        for i in 0..512 {
            let s = (2.0 * PI * 440.0 * (i as f32) / 48_000.0).sin() * 2.5;
            hot_buf[i * 2] = s;
            hot_buf[i * 2 + 1] = -s * 0.8;
        }
        proc.process_interleaved_stereo(&mut hot_buf);
        let max_abs = hot_buf.iter().fold(0.0_f32, |acc, &x| acc.max(x.abs()));
        assert!(
            max_abs <= 1.0 + 1e-6,
            "DolbyAtmosProcessor exceeded soft-knee ceiling: {max_abs}"
        );
    }
}
