//! Streaming analog SSTV receiver.
//!
//! Threading model:
//!
//! * The capture thread calls [`Receiver::feed`] with 20 ms PCM chunks. `feed`
//!   updates the telemetry from the raw samples and pushes them into a bounded
//!   queue (back-pressure waits if the decoder falls far behind), then wakes
//!   the decoder thread.
//! * One decoder thread pulls samples through a blocking iterator and drives
//!   `sstv::Decoder`'s event stream. It owns the image assembly and all
//!   `phase`/sequence counters, and re-acquires after every image.
//! * `setMode` bumps a generation counter and clears the queue: the blocking
//!   iterator ends, the decoder thread restarts with the new mode, and any
//!   in-flight events from the old generation are dropped.
//! * Status and image reads only take short mutexes; they never wait on the
//!   decoder.
//!
//! The image stays readable after completion until the next ImageStart,
//! `setMode`, or shutdown.

use std::collections::VecDeque;
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

use serde_json::json;
use sstv::{Decoder, Event, Mode as SstvMode};

use crate::mode::{id_from_mode, mode_from_id, name_from_id};
use crate::telemetry::{sample_rate_supported, Telemetry, SPECTRUM_BINS, WAVEFORM_POINTS};

/// Audio queued ahead of the decoder before `feed` starts waiting.
const MAX_QUEUE_SECONDS: usize = 8;
/// How long `feed` may wait for queue space before dropping a chunk.
const FEED_BACKPRESSURE_TIMEOUT: Duration = Duration::from_secs(10);
/// Longest slice a single `feed` call processes at once (telemetry FFT and
/// queue accounting work on chunks of this size).
const MAX_FEED_CHUNK: usize = 4_800;
/// An image whose signal disappears for this long is closed as incomplete and
/// the decoder re-acquires.
const SIGNAL_LOSS_ABORT_MILLIS: u64 = 1_500;

/// Opaque white in `0xAARRGGBB`, as a signed ARGB int.
const WHITE_ARGB: i32 = 0xFFFF_FFFFu32 as i32;

/// Receiver phase as serialized in the status JSON.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Phase {
    /// Waiting for a VIS header (auto) or line syncs (manual); no image yet.
    Idle,
    /// An image is being decoded; rows are arriving.
    Image,
    /// The last image finished with every scanline.
    Complete,
    /// The last image ended early (signal lost or stream cut).
    Incomplete,
    /// The decoder stopped unexpectedly.
    Error,
}

impl Phase {
    /// The lowercase string used in the status JSON.
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Idle => "idle",
            Self::Image => "image",
            Self::Complete => "complete",
            Self::Incomplete => "incomplete",
            Self::Error => "error",
        }
    }
}

/// Result of copying the current image into a caller-owned buffer.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ImageCopy {
    /// No image has started, or the image was cleared by `setMode`.
    None,
    /// The buffer is smaller than `width * height`; nothing was written.
    TooSmall,
    /// The image was copied; `seq` is the image sequence number of the
    /// snapshot that was copied.
    Copied {
        seq: u64,
        width: usize,
        height: usize,
    },
}

/// All mutable receiver state shared between the capture thread, the decoder
/// thread and status readers. One lock guards the queue and the image so that
/// every `(rows, image, phase, seq)` combination a reader sees is consistent.
struct Core {
    /// PCM samples waiting for the decoder.
    samples: VecDeque<i16>,
    /// Incremented by `setMode` and by a squelch abort; the current decoder
    /// stream stops when it sees a different generation.
    generation: u64,
    /// Set by shutdown; everything stops.
    stopped: bool,
    /// Set if the decoder thread panicked; the receiver stops decoding.
    decoder_dead: bool,
    /// Auto or the selected manual mode.
    requested_mode: SstvMode,
    /// Samples consumed by the current decoder stream (the audio clock that
    /// `elapsedMs` is derived from).
    consumed: u64,
    /// Consecutive samples of "no signal" seen while an image is in flight.
    low_signal_samples: u64,
    /// Image/counter state exposed through `status` and `image`.
    rx: RxState,
}

struct RxState {
    phase: Phase,
    mode_id: i32,
    mode_name: &'static str,
    rows: u32,
    total_rows: u32,
    width: u32,
    height: u32,
    progress: f64,
    image_seq: u64,
    completed_seq: u64,
    last_complete: bool,
    /// ARGB pixels, `width * height`, row-major. Unreceived rows are white.
    image: Vec<i32>,
    has_image: bool,
    image_started: bool,
    /// `core.consumed` at ImageStart; `elapsedMs` is the difference.
    start_consumed: u64,
    error: String,
}

impl RxState {
    fn idle(mode_id: i32, mode_name: &'static str) -> Self {
        Self {
            phase: Phase::Idle,
            mode_id,
            mode_name,
            rows: 0,
            total_rows: 0,
            width: 0,
            height: 0,
            progress: 0.0,
            image_seq: 0,
            completed_seq: 0,
            last_complete: false,
            image: Vec::new(),
            has_image: false,
            image_started: false,
            start_consumed: 0,
            error: String::new(),
        }
    }

    /// Clear the current image and counters for a new mode. Sequence counters
    /// survive (`imageSeq` is bumped by the caller; `completedSeq` never
    /// changes on a mode change).
    fn reset_for_mode(&mut self, mode_id: i32, mode_name: &'static str) {
        self.phase = Phase::Idle;
        self.mode_id = mode_id;
        self.mode_name = mode_name;
        self.rows = 0;
        self.total_rows = 0;
        self.width = 0;
        self.height = 0;
        self.progress = 0.0;
        self.last_complete = false;
        self.image.clear();
        self.has_image = false;
        self.image_started = false;
        self.start_consumed = 0;
        self.error.clear();
    }
}

struct Shared {
    core: Mutex<Core>,
    queue_cv: Condvar,
    telemetry: Mutex<Telemetry>,
}

/// A live SSTV receiver. Cheap to share behind an `Arc`; every method is
/// internally synchronized.
pub struct Receiver {
    shared: Arc<Shared>,
    sample_rate: u32,
    decoder: Mutex<Option<JoinHandle<()>>>,
}

impl Receiver {
    /// Create a receiver for `sample_rate` and mode id `0..=18` (0 = Auto/VIS).
    ///
    /// The decoder thread is started immediately; `feed` may be called before
    /// the first status poll.
    pub fn new(sample_rate: u32, mode_id: i32) -> Result<Self, String> {
        if !sample_rate_supported(sample_rate) {
            return Err(format!("unsupported sample rate {sample_rate}"));
        }
        let requested_mode =
            mode_from_id(mode_id).ok_or_else(|| format!("invalid receiver mode id {mode_id}"))?;
        let auto = requested_mode == SstvMode::Auto;
        let rx = RxState::idle(if auto { 0 } else { mode_id }, name_from_id(mode_id));

        let shared = Arc::new(Shared {
            core: Mutex::new(Core {
                samples: VecDeque::new(),
                generation: 0,
                stopped: false,
                decoder_dead: false,
                requested_mode,
                consumed: 0,
                low_signal_samples: 0,
                rx,
            }),
            queue_cv: Condvar::new(),
            telemetry: Mutex::new(Telemetry::new(sample_rate)),
        });

        let thread_shared = Arc::clone(&shared);
        let handle = thread::Builder::new()
            .name(String::from("sstv-decoder"))
            .spawn(move || decoder_thread(thread_shared, sample_rate))
            .map_err(|error| format!("cannot start decoder thread: {error}"))?;

        Ok(Self {
            shared,
            sample_rate,
            decoder: Mutex::new(Some(handle)),
        })
    }

    /// Feed mono i16 PCM. Safe to call with any chunk size; large chunks are
    /// split internally and back-pressured so memory stays bounded.
    pub fn feed(&self, samples: &[i16]) {
        if samples.is_empty() {
            return;
        }
        for chunk in samples.chunks(MAX_FEED_CHUNK) {
            self.feed_chunk(chunk);
        }
    }

    fn feed_chunk(&self, chunk: &[i16]) {
        if chunk.is_empty() {
            return;
        }
        let generation = {
            let core = lock(&self.shared.core);
            if core.stopped || core.decoder_dead {
                return;
            }
            core.generation
        };
        let max_queue = self.sample_rate as usize * MAX_QUEUE_SECONDS;
        let deadline = Instant::now() + FEED_BACKPRESSURE_TIMEOUT;

        // Back-pressure: wait while the queue is full. The decoder thread is
        // the only consumer and pops one sample at a time, so the lock is
        // never held for long.
        loop {
            let mut core = lock(&self.shared.core);
            if core.stopped || core.decoder_dead || core.generation != generation {
                return;
            }
            if core.samples.len().saturating_add(chunk.len()) <= max_queue {
                break;
            }
            if Instant::now() >= deadline {
                core.rx.error = String::from("decoder is not keeping up; audio chunk dropped");
                return;
            }
            let outcome = self
                .shared
                .queue_cv
                .wait_timeout(core, Duration::from_millis(5));
            drop(outcome);
        }

        // Telemetry is computed from the raw samples, independent of decode.
        let signal_present = {
            let mut telemetry = lock(&self.shared.telemetry);
            telemetry.process(chunk).signal_present
        };

        let mut core = lock(&self.shared.core);
        if core.stopped || core.decoder_dead || core.generation != generation {
            return;
        }
        if core.samples.len().saturating_add(chunk.len()) > max_queue {
            // Another feeder filled the queue while telemetry ran.
            core.rx.error = String::from("decoder is not keeping up; audio chunk dropped");
            return;
        }
        core.samples.extend(chunk.iter().copied());

        // Squelch: if the signal disappears mid-image, close the image as
        // incomplete and restart the decoder so the next VIS is found quickly.
        // (The sstv decoder only reports a truncated stream when its input
        // ends; live audio never ends, but it can go quiet.)
        if core.rx.phase == Phase::Image && core.rx.has_image && !signal_present {
            core.low_signal_samples = core.low_signal_samples.saturating_add(chunk.len() as u64);
            let abort_at = u64::from(self.sample_rate) * SIGNAL_LOSS_ABORT_MILLIS / 1_000;
            if core.low_signal_samples >= abort_at {
                let rows = core.rx.rows;
                let height = core.rx.height;
                core.rx.phase = Phase::Incomplete;
                core.rx.last_complete = false;
                core.rx.progress = if height == 0 {
                    0.0
                } else {
                    (f64::from(rows) / f64::from(height)).clamp(0.0, 1.0)
                };
                core.rx.completed_seq = core.rx.completed_seq.wrapping_add(1);
                core.rx.image_seq = core.rx.image_seq.wrapping_add(1);
                core.low_signal_samples = 0;
                core.generation = core.generation.wrapping_add(1);
                core.samples.clear();
            }
        } else {
            core.low_signal_samples = 0;
        }
        self.shared.queue_cv.notify_all();
    }

    /// Change the receiver mode (`0` = Auto/VIS, `1..=18` manual) while
    /// keeping the receiver listening.
    ///
    /// Clears the image, drops queued audio, clears the error and restarts the
    /// decoder. Bumps `imageSeq` so pollers notice that the image is gone.
    /// Invalid ids are ignored and recorded in `status.error`; returns whether
    /// the mode was applied.
    pub fn set_mode(&self, mode_id: i32) -> bool {
        let Some(mode) = mode_from_id(mode_id) else {
            let mut core = lock(&self.shared.core);
            core.rx.error = format!("invalid receiver mode id {mode_id}");
            return false;
        };
        let auto = mode == SstvMode::Auto;
        let mut core = lock(&self.shared.core);
        core.generation = core.generation.wrapping_add(1);
        core.samples.clear();
        core.requested_mode = mode;
        core.consumed = 0;
        core.low_signal_samples = 0;
        core.rx
            .reset_for_mode(if auto { 0 } else { mode_id }, name_from_id(mode_id));
        core.rx.image_seq = core.rx.image_seq.wrapping_add(1);
        self.shared.queue_cv.notify_all();
        true
    }

    /// The full status JSON object. All fields are always present.
    pub fn status_json(&self) -> String {
        let snapshot = {
            let telemetry = lock(&self.shared.telemetry);
            telemetry.snapshot()
        };
        let core = lock(&self.shared.core);
        let rx = &core.rx;
        let auto = core.requested_mode == SstvMode::Auto;
        let elapsed_ms = if rx.image_started {
            let samples = core.consumed.saturating_sub(rx.start_consumed);
            (samples as f64 * 1000.0 / f64::from(self.sample_rate)).round() as i64
        } else {
            0
        };
        let spectrum: Vec<f64> = snapshot
            .spectrum
            .iter()
            .map(|&value| round_to(f64::from(value), 3))
            .collect();
        let waveform: Vec<f64> = snapshot
            .waveform
            .iter()
            .map(|&value| round_to(f64::from(value), 3))
            .collect();
        let status = json!({
            "phase": rx.phase.as_str(),
            "auto": auto,
            "modeId": rx.mode_id,
            "modeName": rx.mode_name,
            "progress": round_to(rx.progress, 4),
            "rows": rx.rows,
            "totalRows": rx.total_rows,
            "width": rx.width,
            "height": rx.height,
            "imageSeq": rx.image_seq,
            "completedSeq": rx.completed_seq,
            "lastComplete": rx.last_complete,
            "elapsedMs": elapsed_ms,
            "levelDb": round_to(snapshot.level_db, 1),
            "peakDb": round_to(snapshot.peak_db, 1),
            "snrDb": round_to(snapshot.snr_db, 1),
            "spectrum": spectrum,
            "waveform": waveform,
            "error": rx.error.as_str(),
        });
        status.to_string()
    }

    /// Copy the current image (row-major ARGB) into `out`.
    ///
    /// See [`ImageCopy`] for the result mapping; the JNI `image` method maps
    /// `Copied` to its sequence number, `None` to -1 and `TooSmall` to -2.
    pub fn image(&self, out: &mut [i32]) -> ImageCopy {
        let core = lock(&self.shared.core);
        let rx = &core.rx;
        if !rx.has_image {
            return ImageCopy::None;
        }
        let width = rx.width as usize;
        let height = rx.height as usize;
        let needed = width.saturating_mul(height);
        if needed == 0 {
            return ImageCopy::None;
        }
        if out.len() < needed {
            return ImageCopy::TooSmall;
        }
        let copy_len = needed.min(rx.image.len());
        out[..copy_len].copy_from_slice(&rx.image[..copy_len]);
        ImageCopy::Copied {
            seq: rx.image_seq,
            width,
            height,
        }
    }

    /// Stop the decoder thread and release its resources. Idempotent; called
    /// by `destroyReceiver` and `Drop`.
    pub fn shutdown(&self) {
        {
            let mut core = lock(&self.shared.core);
            core.stopped = true;
            core.samples.clear();
            self.shared.queue_cv.notify_all();
        }
        let handle = {
            let mut slot = lock(&self.decoder);
            slot.take()
        };
        if let Some(handle) = handle {
            let _ = handle.join();
        }
    }
}

impl Drop for Receiver {
    fn drop(&mut self) {
        self.shutdown();
    }
}

/// Status JSON for a receiver that does not exist (invalid handle) or whose
/// status could not be built. Still has every field, with `phase: "error"`.
pub fn error_status_json(message: &str) -> String {
    let status = json!({
        "phase": Phase::Error.as_str(),
        "auto": false,
        "modeId": 0,
        "modeName": "",
        "progress": 0.0,
        "rows": 0,
        "totalRows": 0,
        "width": 0,
        "height": 0,
        "imageSeq": 0,
        "completedSeq": 0,
        "lastComplete": false,
        "elapsedMs": 0,
        "levelDb": -120.0,
        "peakDb": -120.0,
        "snrDb": 0.0,
        "spectrum": vec![0.0f64; SPECTRUM_BINS],
        "waveform": vec![0.0f64; WAVEFORM_POINTS],
        "error": message,
    });
    status.to_string()
}

fn round_to(value: f64, decimals: i32) -> f64 {
    if !value.is_finite() {
        return 0.0;
    }
    let factor = 10f64.powi(decimals);
    (value * factor).round() / factor
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn wait<'a, T>(condvar: &Condvar, guard: MutexGuard<'a, T>) -> MutexGuard<'a, T> {
    condvar
        .wait(guard)
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn argb(red: u8, green: u8, blue: u8) -> i32 {
    (0xFF00_0000u32 | (u32::from(red) << 16) | (u32::from(green) << 8) | u32::from(blue)) as i32
}

/// The blocking sample iterator handed to `sstv::Decoder`.
///
/// It yields queued samples and blocks on the condition variable when the
/// queue is empty. It ends (`None`) when the receiver is stopped or when the
/// generation it was created for is no longer current. Blocks are counted as
/// consumed when popped, which gives the audio clock for `elapsedMs`.
struct SampleStream {
    shared: Arc<Shared>,
    generation: u64,
}

impl Iterator for SampleStream {
    type Item = i16;

    fn next(&mut self) -> Option<i16> {
        let mut core = lock(&self.shared.core);
        loop {
            if core.stopped || core.generation != self.generation {
                return None;
            }
            if let Some(sample) = core.samples.pop_front() {
                core.consumed = core.consumed.saturating_add(1);
                return Some(sample);
            }
            core = wait(&self.shared.queue_cv, core);
        }
    }
}

fn decoder_thread(shared: Arc<Shared>, sample_rate: u32) {
    let outcome = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        decoder_loop(&shared, sample_rate);
    }));
    if outcome.is_err() {
        let mut core = lock(&shared.core);
        core.decoder_dead = true;
        if !core.stopped {
            core.rx.phase = Phase::Error;
            core.rx.error = String::from("decoder thread failed unexpectedly");
        }
        drop(core);
        shared.queue_cv.notify_all();
    }
}

fn decoder_loop(shared: &Arc<Shared>, sample_rate: u32) {
    loop {
        let (generation, requested_mode) = {
            let core = lock(&shared.core);
            if core.stopped {
                return;
            }
            (core.generation, core.requested_mode)
        };

        let stream = SampleStream {
            shared: Arc::clone(shared),
            generation,
        };
        let mut events = Decoder::from_samples(requested_mode, stream, sample_rate).events();
        loop {
            {
                let core = lock(&shared.core);
                if core.stopped {
                    return;
                }
                if core.generation != generation {
                    break;
                }
            }
            let event = events.next();
            let mut core = lock(&shared.core);
            if core.stopped {
                return;
            }
            if core.generation != generation {
                break;
            }
            match event {
                Some(event) => apply_event(&mut core, event),
                // The sample stream only ends when stopped or superseded; a
                // fresh decoder is created by the outer loop.
                None => break,
            }
        }
    }
}

fn apply_event(core: &mut Core, event: Event) {
    match event {
        Event::ImageStart(mode) => {
            let consumed = core.consumed;
            let width = mode.image_width();
            let height = mode.image_height();
            let mode_id = id_from_mode(mode);
            let pixel_count = (width as usize).saturating_mul(height as usize);
            let rx = &mut core.rx;
            rx.phase = Phase::Image;
            rx.mode_id = mode_id;
            rx.mode_name = name_from_id(mode_id);
            rx.width = width;
            rx.height = height;
            rx.total_rows = height;
            rx.rows = 0;
            rx.progress = 0.0;
            rx.image = vec![WHITE_ARGB; pixel_count];
            rx.has_image = true;
            rx.image_started = true;
            rx.start_consumed = consumed;
            rx.last_complete = false;
            rx.image_seq = rx.image_seq.wrapping_add(1);
            rx.error.clear();
        }
        Event::Row(row) => {
            let rx = &mut core.rx;
            let width = rx.width as usize;
            let height = rx.height as usize;
            if !rx.has_image || width == 0 || height == 0 {
                return;
            }
            let row_index = row.index();
            let pixels = row.pixels();
            if pixels.len() != width || row_index >= height {
                return;
            }
            let start = row_index.saturating_mul(width);
            let end = start.saturating_add(width);
            let Some(destination) = rx.image.get_mut(start..end) else {
                return;
            };
            for (slot, pixel) in destination.iter_mut().zip(pixels.iter()) {
                *slot = argb(pixel.red(), pixel.green(), pixel.blue());
            }
            rx.rows = rx.rows.saturating_add(1).min(rx.height);
            rx.progress = (f64::from(rx.rows) / height as f64).clamp(0.0, 1.0);
            rx.image_seq = rx.image_seq.wrapping_add(1);
        }
        Event::ImageEnd { complete } => {
            let rx = &mut core.rx;
            rx.phase = if complete {
                Phase::Complete
            } else {
                Phase::Incomplete
            };
            rx.last_complete = complete;
            rx.progress = if complete {
                1.0
            } else if rx.height == 0 {
                0.0
            } else {
                (f64::from(rx.rows) / f64::from(rx.height)).clamp(0.0, 1.0)
            };
            rx.completed_seq = rx.completed_seq.wrapping_add(1);
            rx.image_seq = rx.image_seq.wrapping_add(1);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn idle_receiver() -> Receiver {
        Receiver::new(48_000, 0).expect("receiver")
    }

    #[test]
    fn status_schema_is_complete_before_the_first_feed() {
        let receiver = idle_receiver();
        let value: serde_json::Value =
            serde_json::from_str(&receiver.status_json()).expect("status is JSON");
        let object = value.as_object().expect("status is an object");
        let expected = [
            "phase",
            "auto",
            "modeId",
            "modeName",
            "progress",
            "rows",
            "totalRows",
            "width",
            "height",
            "imageSeq",
            "completedSeq",
            "lastComplete",
            "elapsedMs",
            "levelDb",
            "peakDb",
            "snrDb",
            "spectrum",
            "waveform",
            "error",
        ];
        assert_eq!(object.len(), expected.len());
        for key in expected {
            assert!(object.contains_key(key), "missing status key {key}");
        }
        assert_eq!(value["phase"], "idle");
        assert_eq!(value["auto"], true);
        assert_eq!(value["modeId"], 0);
        assert_eq!(value["modeName"], "");
        assert_eq!(value["progress"], 0.0);
        assert_eq!(value["rows"], 0);
        assert_eq!(value["totalRows"], 0);
        assert_eq!(value["width"], 0);
        assert_eq!(value["height"], 0);
        assert_eq!(value["imageSeq"], 0);
        assert_eq!(value["completedSeq"], 0);
        assert_eq!(value["lastComplete"], false);
        assert_eq!(value["elapsedMs"], 0);
        assert_eq!(value["error"], "");
        assert_eq!(value["levelDb"], -120.0);
        assert_eq!(value["peakDb"], -120.0);
        assert_eq!(value["snrDb"], 0.0);
        let spectrum = value["spectrum"].as_array().expect("spectrum array");
        assert_eq!(spectrum.len(), SPECTRUM_BINS);
        let waveform = value["waveform"].as_array().expect("waveform array");
        assert_eq!(waveform.len(), WAVEFORM_POINTS);
        let mut out = [0i32; 1];
        assert_eq!(receiver.image(&mut out), ImageCopy::None);
    }

    #[test]
    fn image_end_incomplete_updates_counters_once() {
        let receiver = idle_receiver();
        // Feed events into the receiver's own state directly: this is the
        // contract the JNI/receiver layer must honour when the decoder reports
        // a truncated image, independent of the sstv demodulator.
        let mut core = lock(&receiver.shared.core);
        apply_event(&mut core, Event::ImageStart(SstvMode::Robot36));
        assert_eq!(core.rx.phase, Phase::Image);
        assert_eq!(core.rx.mode_id, 6);
        assert_eq!(core.rx.mode_name, "Robot 36");
        assert_eq!(core.rx.width, 320);
        assert_eq!(core.rx.height, 240);
        assert_eq!(core.rx.total_rows, 240);
        assert_eq!(core.rx.image_seq, 1);
        assert_eq!(core.rx.image.len(), 320 * 240);
        assert!(core.rx.image.iter().all(|&pixel| pixel == WHITE_ARGB));
        let seq_before_end = core.rx.image_seq;
        apply_event(&mut core, Event::ImageEnd { complete: false });
        assert_eq!(core.rx.phase, Phase::Incomplete);
        assert!(!core.rx.last_complete);
        assert_eq!(core.rx.completed_seq, 1);
        assert_eq!(core.rx.image_seq, seq_before_end + 1);
        assert_eq!(core.rx.progress, 0.0);
        drop(core);
        let value: serde_json::Value =
            serde_json::from_str(&receiver.status_json()).expect("status is JSON");
        assert_eq!(value["phase"], "incomplete");
        assert_eq!(value["completedSeq"], 1);
        assert_eq!(value["modeId"], 6);
        assert_eq!(value["modeName"], "Robot 36");
    }

    #[test]
    fn complete_image_end_sets_progress_and_keeps_image() {
        let receiver = idle_receiver();
        let mut core = lock(&receiver.shared.core);
        apply_event(&mut core, Event::ImageStart(SstvMode::Pd120));
        apply_event(&mut core, Event::ImageEnd { complete: true });
        assert_eq!(core.rx.phase, Phase::Complete);
        assert!(core.rx.last_complete);
        assert_eq!(core.rx.progress, 1.0);
        assert_eq!(core.rx.completed_seq, 1);
        assert_eq!(core.rx.image_seq, 2);
        assert_eq!(core.rx.width, 640);
        assert_eq!(core.rx.height, 496);
        drop(core);
        // The image stays readable after ImageEnd.
        let mut out = vec![0i32; 640 * 496];
        match receiver.image(&mut out) {
            ImageCopy::Copied { seq, width, height } => {
                assert_eq!(seq, 2);
                assert_eq!(width, 640);
                assert_eq!(height, 496);
            }
            other => panic!("expected a copied image, got {other:?}"),
        }
        // Too small buffers are rejected without being written.
        let mut tiny = [7i32; 4];
        assert_eq!(receiver.image(&mut tiny), ImageCopy::TooSmall);
        assert!(tiny.iter().all(|&value| value == 7));
    }

    #[test]
    fn set_mode_clears_the_image_and_validates_ids() {
        let receiver = idle_receiver();
        let mut core = lock(&receiver.shared.core);
        apply_event(&mut core, Event::ImageStart(SstvMode::Robot36));
        apply_event(&mut core, Event::ImageEnd { complete: true });
        drop(core);
        assert!(receiver.set_mode(14));
        let value: serde_json::Value =
            serde_json::from_str(&receiver.status_json()).expect("status is JSON");
        assert_eq!(value["phase"], "idle");
        assert_eq!(value["auto"], false);
        assert_eq!(value["modeId"], 14);
        assert_eq!(value["modeName"], "PD-120");
        assert_eq!(value["completedSeq"], 1);
        assert_eq!(value["imageSeq"], 3);
        assert_eq!(value["width"], 0);
        assert_eq!(value["error"], "");
        let mut out = vec![0i32; 16];
        assert_eq!(receiver.image(&mut out), ImageCopy::None);
        assert!(!receiver.set_mode(19));
        let value: serde_json::Value =
            serde_json::from_str(&receiver.status_json()).expect("status is JSON");
        assert_eq!(value["modeName"], "PD-120");
        assert!(!value["error"].as_str().unwrap_or("").is_empty());
        assert_eq!(value["imageSeq"], 3);
    }

    #[test]
    fn new_rejects_bad_modes_and_rates() {
        assert!(Receiver::new(48_000, 19).is_err());
        assert!(Receiver::new(48_000, -1).is_err());
        assert!(Receiver::new(0, 0).is_err());
        assert!(Receiver::new(1_000, 0).is_err());
        assert!(Receiver::new(1_000_000, 0).is_err());
        assert!(Receiver::new(48_000, 0).is_ok());
        assert!(Receiver::new(44_100, 6).is_ok());
    }

    #[test]
    fn shutdown_is_idempotent_and_feed_after_shutdown_is_harmless() {
        let receiver = idle_receiver();
        receiver.shutdown();
        receiver.shutdown();
        receiver.feed(&[123i16; 960]);
        receiver.feed(&[]);
        let value: serde_json::Value =
            serde_json::from_str(&receiver.status_json()).expect("status is JSON");
        assert_eq!(value["phase"], "idle");
        let mut out = vec![0i32; 4];
        assert_eq!(receiver.image(&mut out), ImageCopy::None);
    }

    #[test]
    fn error_status_has_every_field() {
        let value: serde_json::Value =
            serde_json::from_str(&error_status_json("boom")).expect("error status is JSON");
        assert_eq!(value["phase"], "error");
        assert_eq!(value["error"], "boom");
        assert_eq!(
            value["spectrum"].as_array().map(Vec::len),
            Some(SPECTRUM_BINS)
        );
        assert_eq!(
            value["waveform"].as_array().map(Vec::len),
            Some(WAVEFORM_POINTS)
        );
        for key in ["auto", "modeId", "rows", "imageSeq", "snrDb", "peakDb"] {
            assert!(value.get(key).is_some(), "missing {key}");
        }
    }
}
