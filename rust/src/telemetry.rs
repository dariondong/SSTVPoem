//! Live input telemetry: level, peak, SNR, FFT spectrum and scope waveform.
//!
//! Everything here is computed from the raw PCM samples in `feed`, on the
//! capture thread, so the status JSON stays live even when the decoder is
//! busy or the receiver is idle. The decoder thread never touches this module.
//!
//! The noise floor used by `snrDb`, the spectrum normalisation and the
//! receiver's "signal dropped" detection is a *spectral* estimate: the median
//! of the 128 in-band FFT buckets, corrected for the FFT processing gain that
//! turns time-domain noise into per-bin leakage. That estimate is insensitive
//! to a strong narrowband tone (which only moves a handful of buckets), so it
//! keeps working while a continuous SSTV carrier is present.

use std::collections::VecDeque;
use std::f64::consts::TAU;
use std::sync::Arc;

use rustfft::{num_complex::Complex, Fft, FftPlanner};

/// Number of spectrum buckets in the status JSON.
pub const SPECTRUM_BINS: usize = 128;
/// Number of waveform points in the status JSON.
pub const WAVEFORM_POINTS: usize = 96;

/// FFT length. At 48 kHz this is ~21 ms, about one `feed` chunk.
const FFT_SIZE: usize = 1024;
const SPECTRUM_LOW_HZ: f64 = 600.0;
const SPECTRUM_HIGH_HZ: f64 = 2800.0;
/// Dynamic range above the estimated noise floor that maps to 1.0.
const SPECTRUM_RANGE_DB: f64 = 40.0;
const MIN_DB: f64 = -120.0;
const SNR_CAP_DB: f64 = 60.0;
/// A signal has to stand at least this far above the noise floor to count.
const PRESENCE_MARGIN_DB: f64 = 3.0;
/// Absolute floor below which audio is treated as silence even when the
/// estimated noise floor is lower still (so digital silence is never "signal").
const PRESENCE_ABS_FLOOR_DB: f64 = -75.0;

/// Lowest sample rate the receiver accepts.
pub const MIN_SAMPLE_RATE: u32 = 8_000;
/// Highest sample rate the receiver accepts.
pub const MAX_SAMPLE_RATE: u32 = 192_000;

/// Whether the receiver and encoder accept this sample rate.
pub fn sample_rate_supported(sample_rate: u32) -> bool {
    (MIN_SAMPLE_RATE..=MAX_SAMPLE_RATE).contains(&sample_rate)
}

/// Snapshot of the fields the status JSON exposes.
#[derive(Clone, Copy)]
pub struct TelemetrySnapshot {
    pub level_db: f64,
    pub peak_db: f64,
    pub snr_db: f64,
    pub spectrum: [f32; SPECTRUM_BINS],
    pub waveform: [f32; WAVEFORM_POINTS],
}

/// What the receiver needs from one telemetry update.
#[derive(Clone, Copy)]
pub struct FeedInfo {
    /// Whether the smoothed input level stands clearly above the noise floor.
    pub signal_present: bool,
    /// Noise floor estimate used for this decision, in dBFS.
    pub noise_floor_db: f64,
}

/// Running input telemetry. One instance per receiver, behind its own mutex.
pub struct Telemetry {
    sample_rate: u32,
    level_db: f64,
    peak_db: f64,
    snr_db: f64,
    noise_floor_db: f64,
    spectrum: [f32; SPECTRUM_BINS],
    waveform: [f32; WAVEFORM_POINTS],
    fft: Arc<dyn Fft<f32>>,
    scratch: Vec<Complex<f32>>,
    fft_buf: Vec<Complex<f32>>,
    bin_db: Vec<f64>,
    window: Vec<f32>,
    window_sum: f64,
    /// Newest samples for the FFT, oldest first, at most [`FFT_SIZE`].
    recent: Vec<f32>,
    /// Newest ~20 ms of samples for the idle scope.
    wave: VecDeque<f32>,
    wave_capacity: usize,
}

impl Telemetry {
    /// Build telemetry for a sample rate (clamped into the supported range;
    /// the receiver validates before calling this).
    pub fn new(sample_rate: u32) -> Self {
        let sample_rate = sample_rate.clamp(MIN_SAMPLE_RATE, MAX_SAMPLE_RATE);
        let mut planner = FftPlanner::<f32>::new();
        let fft = planner.plan_fft_forward(FFT_SIZE);
        let scratch_len = fft.get_inplace_scratch_len();

        let window: Vec<f32> = (0..FFT_SIZE)
            .map(|index| {
                let phase = TAU * index as f64 / FFT_SIZE as f64;
                (0.5 - 0.5 * phase.cos()) as f32
            })
            .collect();
        let window_sum = window.iter().map(|&value| f64::from(value)).sum();
        let wave_capacity = ((sample_rate / 50) as usize).max(WAVEFORM_POINTS);

        Self {
            sample_rate,
            level_db: MIN_DB,
            peak_db: MIN_DB,
            snr_db: 0.0,
            noise_floor_db: MIN_DB,
            spectrum: [0.0; SPECTRUM_BINS],
            waveform: [0.0; WAVEFORM_POINTS],
            fft,
            scratch: vec![Complex::new(0.0, 0.0); scratch_len],
            fft_buf: vec![Complex::new(0.0, 0.0); FFT_SIZE],
            bin_db: vec![MIN_DB; FFT_SIZE / 2 + 1],
            window,
            window_sum,
            recent: Vec::with_capacity(FFT_SIZE),
            wave: VecDeque::with_capacity(wave_capacity),
            wave_capacity,
        }
    }

    /// The current snapshot. Cheap: two small fixed-size arrays.
    pub fn snapshot(&self) -> TelemetrySnapshot {
        TelemetrySnapshot {
            level_db: self.level_db,
            peak_db: self.peak_db,
            snr_db: self.snr_db,
            spectrum: self.spectrum,
            waveform: self.waveform,
        }
    }

    /// Whether the current level would be treated as signal.
    fn signal_present(&self) -> bool {
        let threshold = (self.noise_floor_db + PRESENCE_MARGIN_DB).max(PRESENCE_ABS_FLOOR_DB);
        self.level_db > threshold
    }

    /// Fold one chunk of PCM samples into the running telemetry.
    pub fn process(&mut self, samples: &[i16]) -> FeedInfo {
        let count = samples.len();
        if count == 0 {
            return FeedInfo {
                signal_present: self.signal_present(),
                noise_floor_db: self.noise_floor_db,
            };
        }
        let dt = count as f64 / f64::from(self.sample_rate);

        // Time-domain level and peak.
        let mut sum_squares = 0.0f64;
        let mut peak = 0.0f64;
        for &sample in samples {
            let value = f64::from(sample);
            sum_squares += value * value;
            let magnitude = value.abs();
            if magnitude > peak {
                peak = magnitude;
            }
        }
        let rms = (sum_squares / count as f64).sqrt();
        let chunk_level = db_from_amplitude(rms / f64::from(i16::MAX));
        let chunk_peak = db_from_amplitude(peak / f64::from(i16::MAX));

        // ~50 ms level smoothing, 12 dB/s peak decay, ~120 ms SNR smoothing.
        let level_alpha = 1.0 - (-dt / 0.05).exp();
        self.level_db =
            (self.level_db + level_alpha * (chunk_level - self.level_db)).clamp(MIN_DB, 0.0);
        let decayed_peak = (self.peak_db - 12.0 * dt).max(MIN_DB);
        self.peak_db = chunk_peak.max(decayed_peak).clamp(MIN_DB, 0.0);

        // Keep the newest FFT_SIZE samples (plus enough for this chunk).
        let keep = count.min(FFT_SIZE);
        self.recent.extend(
            samples[count - keep..]
                .iter()
                .map(|&sample| f32::from(sample) / 32768.0),
        );
        if self.recent.len() > FFT_SIZE {
            let excess = self.recent.len() - FFT_SIZE;
            self.recent.drain(..excess);
        }

        // Hann-windowed FFT over the newest samples, zero padded until full.
        let recent_len = self.recent.len();
        let recent_start = FFT_SIZE.saturating_sub(recent_len);
        for (index, slot) in self.fft_buf.iter_mut().enumerate() {
            let value = if index >= recent_start {
                self.recent[index - recent_start]
            } else {
                0.0
            };
            *slot = Complex::new(value * self.window[index], 0.0);
        }
        let fft = Arc::clone(&self.fft);
        fft.process_with_scratch(&mut self.fft_buf, &mut self.scratch);

        // Per-bin amplitude in dBFS. A full-scale sine reads 0 dB in its bin.
        let scale = 2.0 / self.window_sum;
        for (bin, slot) in self.bin_db.iter_mut().enumerate() {
            let amplitude = f64::from(self.fft_buf[bin].norm()) * scale;
            *slot = db_from_amplitude(amplitude);
        }

        // 128 linear buckets from 600 Hz to 2800 Hz, linearly interpolated
        // between the two nearest FFT bins.
        let nyquist_bin = FFT_SIZE / 2;
        let mut band_db = [MIN_DB; SPECTRUM_BINS];
        let bucket_span = (SPECTRUM_HIGH_HZ - SPECTRUM_LOW_HZ) / (SPECTRUM_BINS - 1) as f64;
        for (index, slot) in band_db.iter_mut().enumerate() {
            let hz = SPECTRUM_LOW_HZ + bucket_span * index as f64;
            let bin = hz * FFT_SIZE as f64 / f64::from(self.sample_rate);
            let low = (bin.floor() as usize).min(nyquist_bin);
            let high = (low + 1).min(nyquist_bin);
            let fraction = (bin - low as f64).clamp(0.0, 1.0);
            *slot = self.bin_db[low] * (1.0 - fraction) + self.bin_db[high] * fraction;
        }

        // Spectral noise floor: median bucket, corrected for the processing
        // gain of a Hann-windowed FFT over white noise (a_rms = sigma*sqrt(6/N)).
        let mut sorted = band_db;
        sorted.sort_by(f64::total_cmp);
        let median = f64::midpoint(sorted[SPECTRUM_BINS / 2 - 1], sorted[SPECTRUM_BINS / 2]);
        let processing_gain = 10.0 * (FFT_SIZE as f64 / 6.0).log10();
        let noise_floor = (median + processing_gain).clamp(MIN_DB, 0.0);
        self.noise_floor_db = noise_floor;

        let snr_raw = (self.level_db - noise_floor).clamp(0.0, SNR_CAP_DB);
        let snr_alpha = 1.0 - (-dt / 0.12).exp();
        self.snr_db = (self.snr_db + snr_alpha * (snr_raw - self.snr_db)).clamp(0.0, SNR_CAP_DB);

        // 0 = at the noise floor, 1 = 40 dB above it.
        for (slot, db) in self.spectrum.iter_mut().zip(band_db.iter()) {
            *slot = ((db - noise_floor) / SPECTRUM_RANGE_DB).clamp(0.0, 1.0) as f32;
        }

        // Waveform: newest ~20 ms, averaged down to WAVEFORM_POINTS buckets.
        let wave_keep = count.min(self.wave_capacity);
        for &sample in &samples[count - wave_keep..] {
            if self.wave.len() == self.wave_capacity {
                self.wave.pop_front();
            }
            self.wave.push_back(f32::from(sample) / 32768.0);
        }
        let available = self.wave.len();
        if available == 0 {
            self.waveform = [0.0; WAVEFORM_POINTS];
        } else {
            for (index, slot) in self.waveform.iter_mut().enumerate() {
                let start = index * available / WAVEFORM_POINTS;
                let end = ((index + 1) * available / WAVEFORM_POINTS)
                    .max(start + 1)
                    .min(available);
                let sum: f32 = self.wave.iter().skip(start).take(end - start).sum();
                *slot = (sum / (end - start) as f32).clamp(-1.0, 1.0);
            }
        }

        FeedInfo {
            signal_present: self.signal_present(),
            noise_floor_db: noise_floor,
        }
    }
}

impl Default for Telemetry {
    fn default() -> Self {
        Self::new(48_000)
    }
}

/// 20·log10 of a full-scale-relative amplitude, floored at -120 dB.
fn db_from_amplitude(amplitude: f64) -> f64 {
    if amplitude <= 1.0e-6 {
        MIN_DB
    } else {
        (20.0 * amplitude.log10()).clamp(MIN_DB, 0.0)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use sstv::{ms, Hz, Synthesizer, Tone};

    fn tone(frequency: u32, milliseconds: u64) -> Vec<i16> {
        Synthesizer::new(
            [Tone::new(Hz!(frequency), ms!(milliseconds))].into_iter(),
            48_000,
        )
        .collect()
    }

    #[test]
    fn silence_is_quiet_and_has_no_signal() {
        let mut telemetry = Telemetry::new(48_000);
        let info = telemetry.process(&vec![0i16; 4_800]);
        assert!(!info.signal_present);
        let snapshot = telemetry.snapshot();
        let level = snapshot.level_db;
        let peak = snapshot.peak_db;
        assert!(level <= -119.0, "level {level}");
        assert!(peak <= -119.0, "peak {peak}");
        assert!(snapshot.snr_db.abs() < 0.01);
        assert!(snapshot.spectrum.iter().all(|&value| value == 0.0));
        assert!(snapshot.waveform.iter().all(|&value| value == 0.0));
    }

    #[test]
    fn full_scale_tone_reads_level_peak_snr_and_spectrum() {
        let mut telemetry = Telemetry::new(48_000);
        let samples = tone(1900, 500);
        for chunk in samples.chunks(960) {
            telemetry.process(chunk);
        }
        let info = telemetry.process(&samples[..960]);
        assert!(info.signal_present, "tone should count as signal");
        let snapshot = telemetry.snapshot();
        let level = snapshot.level_db;
        let peak = snapshot.peak_db;
        let snr = snapshot.snr_db;
        assert!((-6.0..-1.0).contains(&level), "level {level}");
        assert!((-3.0..=0.0).contains(&peak), "peak {peak}");
        assert!(snr > 30.0, "snr {snr}");
        let peak_index = snapshot
            .spectrum
            .iter()
            .enumerate()
            .max_by(|a, b| a.1.total_cmp(b.1))
            .map(|(index, _)| index)
            .unwrap_or(0);
        assert!(
            (73..=77).contains(&peak_index),
            "peak at bucket {peak_index}"
        );
        assert!(snapshot.spectrum[peak_index] > 0.9);
        assert!(snapshot
            .spectrum
            .iter()
            .all(|&value| (0.0..=1.0).contains(&value)));
        assert!(snapshot
            .waveform
            .iter()
            .all(|&value| (-1.0..=1.0).contains(&value)));
        let waveform_peak = snapshot
            .waveform
            .iter()
            .fold(0.0f32, |peak, &value| peak.max(value.abs()));
        assert!(waveform_peak > 0.4, "waveform peak {waveform_peak}");
    }

    #[test]
    fn white_noise_has_low_snr() {
        let mut telemetry = Telemetry::new(48_000);
        // Deterministic pseudo-noise, roughly -30 dBFS.
        let mut state = 0x1234_5678u32;
        let mut samples = Vec::with_capacity(48_000);
        for _ in 0..48_000 {
            state = state.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            let value = ((state >> 16) as i32 - 32_768) / 32;
            samples.push(value.clamp(i32::from(i16::MIN), i32::from(i16::MAX)) as i16);
        }
        for chunk in samples.chunks(960) {
            telemetry.process(chunk);
        }
        let snapshot = telemetry.snapshot();
        let snr = snapshot.snr_db;
        assert!(
            snr < 8.0,
            "noise should not read as a strong signal, snr {snr}"
        );
        assert!(snr >= 0.0);
    }

    #[test]
    fn signal_returns_to_noise_after_the_tone_stops() {
        let mut telemetry = Telemetry::new(48_000);
        for chunk in tone(1900, 500).chunks(960) {
            telemetry.process(chunk);
        }
        let mut info = FeedInfo {
            signal_present: true,
            noise_floor_db: 0.0,
        };
        for _ in 0..40 {
            info = telemetry.process(&vec![0i16; 960]);
        }
        assert!(
            !info.signal_present,
            "silence after the tone must clear signal_present"
        );
        let snapshot = telemetry.snapshot();
        let snr = snapshot.snr_db;
        assert!(snr < 1.0, "snr {snr}");
        assert!(snapshot.level_db < -100.0);
    }
}
