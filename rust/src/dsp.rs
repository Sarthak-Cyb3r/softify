use crate::models::LoudnessProfile;
use serde::{Deserialize, Serialize};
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
}
