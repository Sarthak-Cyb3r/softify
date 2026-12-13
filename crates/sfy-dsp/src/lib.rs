//! Modular real-time-safe DSP effects: 14-band peaking biquad equalizer + preamp.

use std::f32::consts::PI;
use std::sync::atomic::{AtomicI32, AtomicU64, Ordering};

pub const EQ_BAND_FREQS_HZ: [f32; 14] = [
    32.0, 64.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 3000.0, 4000.0, 6000.0, 8000.0, 10000.0,
    12000.0, 16000.0,
];

/// Lock-free atomic EQ parameters shared between UI/app and the audio thread.
pub struct SharedEqState {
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
            gains_mdb: std::array::from_fn(|_| AtomicI32::new(0)),
            preamp_mdb: AtomicI32::new(0),
            version: AtomicU64::new(1),
        }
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
        let (gains_db, preamp_db) = shared.snapshot_db();
        self.preamp_lin = 10.0f32.powf(preamp_db / 20.0);
        for (i, &freq) in EQ_BAND_FREQS_HZ.iter().enumerate() {
            self.coeffs[i] = BiquadCoeffs::peaking(freq, self.sample_rate_hz, gains_db[i], 1.41);
        }
        self.last_version = v;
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
}
