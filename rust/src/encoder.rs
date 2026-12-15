//! Streaming SSTV encoder.
//!
//! An [`Encoder`] owns an image already resampled to the mode's dimensions and
//! a chunk of `sstv`'s tone encoder + synthesizer. Samples are synthesized
//! on demand by [`Encoder::read`]: nothing is buffered for the whole
//! transmission, so PD-290 (a 289 s mode) needs no multi-megabyte PCM buffer
//! and `encoderRead` stays responsive.
//!
//! `totalSamples` in the info JSON is still exact: `sstv`'s synthesizer has
//! no total length, so at creation we make a second, tone-only pass over the
//! same image to replay the synthesizer's sample-count arithmetic (the
//! per-tone nanosecond carry) without generating any audio. That is the same
//! number the synthesizer will really yield.
//!
//! # Threading
//!
//! `sstv::Synthesizer` boxes a bare `dyn Iterator`, so an [`Encoder`] is
//! neither `Send` nor `Sync`; it cannot live in a global registry. The JNI
//! layer therefore registers an [`EncoderHandle`] instead: each handle owns a
//! dedicated encoder thread that constructs and owns the `Encoder` (the
//! non-`Send` value never crosses a thread boundary) and answers `read`
//! requests over a channel. Handles can be used and destroyed from any
//! thread, in any order, without `unsafe impl Send`.

use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::{Mutex, MutexGuard};
use std::thread::{self, JoinHandle};

use sstv::{Encoder as CoreEncoder, RgbPixel, Synthesizer, Tone};

use crate::mode::transmit_mode_from_id;
use crate::telemetry::sample_rate_supported;

/// A streaming encoder for one image and one transmit mode (ids 1..=18).
pub struct Encoder {
    mode_id: i32,
    width: u32,
    height: u32,
    sample_rate: u32,
    total_samples: u64,
    state: Mutex<SynthState>,
}

struct SynthState {
    synth: Synthesizer<CoreEncoder>,
}

impl Encoder {
    /// Create an encoder from an ARGB image at the mode's native dimensions.
    ///
    /// `argb` is row-major `0xAARRGGBB`; alpha is ignored. `width` and
    /// `height` must equal the mode's dimensions; Auto (0) is rejected.
    pub fn new(
        mode_id: i32,
        width: i32,
        height: i32,
        argb: &[i32],
        sample_rate: u32,
    ) -> Result<Self, String> {
        let mode = transmit_mode_from_id(mode_id)
            .ok_or_else(|| format!("invalid transmit mode id {mode_id}"))?;
        if width <= 0 || height <= 0 {
            return Err(format!("invalid image dimensions {width}x{height}"));
        }
        let mode_width = mode.image_width();
        let mode_height = mode.image_height();
        if width as u32 != mode_width || height as u32 != mode_height {
            return Err(format!(
                "image is {width}x{height}, mode {mode_id} needs {mode_width}x{mode_height}"
            ));
        }
        if !sample_rate_supported(sample_rate) {
            return Err(format!("unsupported sample rate {sample_rate}"));
        }
        let needed = (mode_width as usize).saturating_mul(mode_height as usize);
        if argb.len() < needed {
            return Err(format!(
                "pixel buffer has {} pixels, mode {mode_id} needs {needed}",
                argb.len()
            ));
        }

        let pixels: Vec<RgbPixel> = argb[..needed]
            .iter()
            .map(|&pixel| {
                let value = pixel as u32;
                RgbPixel::new(
                    ((value >> 16) & 0xff) as u8,
                    ((value >> 8) & 0xff) as u8,
                    (value & 0xff) as u8,
                )
            })
            .collect();

        // Tone-only pass that reproduces the synthesizer's sample accounting.
        // `sstv` needs an owned `'static` pixel iterator, so the counting pass
        // gets its own copy of the pixels.
        let count_pixels = pixels.clone();
        let counting = CoreEncoder::new(mode, count_pixels.into_iter())
            .map_err(|error| format!("cannot start encoder: {error}"))?;
        let total_samples = count_samples(counting, sample_rate);

        let core = CoreEncoder::new(mode, pixels.into_iter())
            .map_err(|error| format!("cannot start encoder: {error}"))?;
        let synth = Synthesizer::new(core, sample_rate);

        Ok(Self {
            mode_id,
            width: mode_width,
            height: mode_height,
            sample_rate,
            total_samples,
            state: Mutex::new(SynthState { synth }),
        })
    }

    /// Exact number of PCM samples the transmission will yield.
    pub fn total_samples(&self) -> u64 {
        self.total_samples
    }

    /// Sample rate this encoder synthesizes at.
    pub fn sample_rate(&self) -> u32 {
        self.sample_rate
    }

    /// The `encoderInfo` JSON object:
    /// `{"modeId":..,"width":..,"height":..,"totalSamples":..,"durationMs":..}`.
    pub fn info_json(&self) -> String {
        let rate = u64::from(self.sample_rate);
        let duration_ms = (self.total_samples.saturating_mul(1000) + rate / 2)
            .checked_div(rate)
            .unwrap_or(0);
        format!(
            "{{\"modeId\":{},\"width\":{},\"height\":{},\"totalSamples\":{},\"durationMs\":{}}}",
            self.mode_id, self.width, self.height, self.total_samples, duration_ms
        )
    }

    /// The same object with zeroes, for when the handle is not valid.
    pub fn unavailable_info_json() -> String {
        String::from("{\"modeId\":0,\"width\":0,\"height\":0,\"totalSamples\":0,\"durationMs\":0}")
    }

    /// Synthesize up to `out.len()` samples.
    ///
    /// Returns the number written. `0` means the transmission is finished;
    /// callers keep calling until they see `0`. A short read means the end is
    /// near; the next call returns `0`.
    pub fn read(&self, out: &mut [i16]) -> Result<usize, String> {
        let mut state = self
            .state
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        let mut written = 0usize;
        while written < out.len() {
            match state.synth.next() {
                Some(sample) => {
                    out[written] = sample;
                    written += 1;
                }
                None => break,
            }
        }
        Ok(written)
    }
}

/// A thread-safe handle to an encoder running on its own thread.
///
/// `createEncoder` builds one of these; `encoderInfo` reads the cached info
/// string; `encoderRead` sends a buffer to the encoder thread and waits for
/// the synthesized samples; `destroyEncoder` shuts the thread down. Reads are
/// serialized by the encoder thread, so the handle is safe to call from any
/// number of threads, and destroy may race with an in-flight read.
pub struct EncoderHandle {
    info: String,
    commands: Mutex<Option<Sender<EncoderCommand>>>,
    worker: Mutex<Option<JoinHandle<()>>>,
}

/// Reply channel for a read command: the filled buffer plus the number of
/// samples written, or an error message.
type ReadReply = Sender<Result<(Vec<i16>, usize), String>>;

enum EncoderCommand {
    /// Fill `buffer` with the next samples; the reply carries the buffer back
    /// together with the number of samples written.
    Read { buffer: Vec<i16>, reply: ReadReply },
    /// Stop the encoder thread after the commands already queued.
    Shutdown,
}

impl EncoderHandle {
    /// Spawn the encoder thread for an image. `pixels` is the owned ARGB
    /// buffer (row-major, `width * height` entries); it is moved to the
    /// encoder thread, which validates it and reports creation errors back.
    pub fn spawn(
        mode_id: i32,
        width: i32,
        height: i32,
        pixels: Vec<i32>,
        sample_rate: u32,
    ) -> Result<Self, String> {
        let (init_tx, init_rx) = mpsc::channel::<Result<String, String>>();
        let (command_tx, command_rx) = mpsc::channel::<EncoderCommand>();

        let worker = thread::Builder::new()
            .name(String::from("sstv-encoder"))
            .spawn(
                move || match Encoder::new(mode_id, width, height, &pixels, sample_rate) {
                    Ok(encoder) => {
                        let info = encoder.info_json();
                        if init_tx.send(Ok(info)).is_ok() {
                            encoder_worker(encoder, command_rx);
                        }
                    }
                    Err(error) => {
                        let _ = init_tx.send(Err(error));
                    }
                },
            )
            .map_err(|error| format!("cannot start encoder thread: {error}"))?;

        match init_rx.recv() {
            Ok(Ok(info)) => Ok(Self {
                info,
                commands: Mutex::new(Some(command_tx)),
                worker: Mutex::new(Some(worker)),
            }),
            Ok(Err(error)) => {
                let _ = worker.join();
                Err(error)
            }
            Err(_) => {
                let _ = worker.join();
                Err(String::from("encoder thread failed to start"))
            }
        }
    }

    /// The cached `encoderInfo` JSON.
    pub fn info_string(&self) -> &str {
        &self.info
    }

    /// Synthesize up to `out.len()` samples on the encoder thread.
    ///
    /// Returns the number written; `0` means the transmission is finished.
    pub fn read(&self, out: &mut [i16]) -> Result<usize, String> {
        if out.is_empty() {
            return Ok(0);
        }
        let (reply_tx, reply_rx) = mpsc::channel();
        let sender = {
            let guard = lock(&self.commands);
            match guard.as_ref() {
                Some(sender) => sender.clone(),
                None => return Err(String::from("encoder has been destroyed")),
            }
        };
        sender
            .send(EncoderCommand::Read {
                buffer: vec![0i16; out.len()],
                reply: reply_tx,
            })
            .map_err(|_| String::from("encoder thread is gone"))?;
        match reply_rx.recv() {
            Ok(Ok((buffer, written))) => {
                let count = written.min(out.len()).min(buffer.len());
                out[..count].copy_from_slice(&buffer[..count]);
                Ok(count)
            }
            Ok(Err(error)) => Err(error),
            Err(_) => Err(String::from("encoder thread ended unexpectedly")),
        }
    }

    /// Stop the encoder thread and wait for it. Idempotent. Any read that was
    /// already queued ahead of the shutdown still gets its reply; reads
    /// started afterwards fail cleanly.
    pub fn shutdown(&self) {
        let sender = {
            let mut guard = lock(&self.commands);
            guard.take()
        };
        if let Some(sender) = sender {
            let _ = sender.send(EncoderCommand::Shutdown);
        }
        let worker = {
            let mut guard = lock(&self.worker);
            guard.take()
        };
        if let Some(worker) = worker {
            let _ = worker.join();
        }
    }
}

fn encoder_worker(encoder: Encoder, commands: Receiver<EncoderCommand>) {
    while let Ok(command) = commands.recv() {
        match command {
            EncoderCommand::Read { mut buffer, reply } => match encoder.read(&mut buffer) {
                Ok(written) => {
                    let _ = reply.send(Ok((buffer, written)));
                }
                Err(error) => {
                    let _ = reply.send(Err(error));
                }
            },
            EncoderCommand::Shutdown => break,
        }
    }
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

/// Replay [`sstv::Synthesizer`]'s sample accounting over a tone stream without
/// synthesizing anything: each tone contributes
/// `(duration_ns * sample_rate + carry) / 1e9` samples, with the remainder
/// carried into the next tone.
fn count_samples<I: Iterator<Item = Tone>>(tones: I, sample_rate: u32) -> u64 {
    let rate = u64::from(sample_rate);
    let mut carry: u64 = 0;
    let mut total: u64 = 0;
    for tone in tones {
        let numerator = tone.duration.ns().saturating_mul(rate) + carry;
        total = total.saturating_add(numerator / 1_000_000_000);
        carry = numerator % 1_000_000_000;
    }
    total
}
