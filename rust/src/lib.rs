//! # SSTVPoem DSP core
//!
//! Streaming analog SSTV receiver and encoder for Android, built around the
//! MIT-licensed [`sstv`] 0.1.1 crate (VIS detection, streaming decode and
//! synthesis) with our own receiver engine around it:
//!
//! * [`Receiver`]: a blocking sample iterator fed by a bounded, thread-safe
//!   queue, a dedicated decoder thread, live telemetry (level/peak/SNR, FFT
//!   spectrum, scope waveform), incremental image assembly, mode changes and a
//!   clean shutdown.
//! * [`Encoder`]: streaming PCM synthesis with exact `totalSamples`;
//!   [`EncoderHandle`] runs it on its own thread so the JNI handles are
//!   `Send + Sync` even though `sstv`'s synthesizer is not.
//! * [`jni_bridge`]: the JNI symbols used by
//!   `dev.dariondong.sstvpoem.core.SstvNative`. No panic crosses FFI.
//!
//! The JNI/JSON contract lives in `docs/ARCHITECTURE.md`; mode ids are the
//! table there (0 = Auto, 1..=20 = `sstv::Mode::ALL`).
//!
//! Only the standard library, `jni`, `rustfft`, `serde_json` and `sstv` are
//! compiled for Android. The `host-tools` feature (the `demo_wav` example)
//! adds `image` for PNG loading and is never enabled by the cdylib build.

// No unsafe blocks anywhere in this crate. `#[no_mangle]` on the JNI exports
// is classified as unsafe code by rustc, so the lint is denied crate-wide but
// allowed for the JNI export module, which contains no `unsafe` blocks.
#![deny(unsafe_code)]

pub mod encoder;
pub mod mode;
pub mod receiver;
#[allow(unsafe_code)]
pub mod ssdv;
pub mod telemetry;

#[allow(unsafe_code)]
mod jni_bridge;
mod registry;

pub use encoder::{Encoder, EncoderHandle};
pub use receiver::{ImageCopy, Phase, Receiver};
