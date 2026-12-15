//! Host tests for the streaming encoder: exact `encoderInfo`, streaming
//! reads that match `sstv`'s own synthesizer, VIS/header interop, and
//! rejection of invalid input without panicking.

use serde_json::Value;
use sstv::{Encoder as SstvEncoder, Mode, RgbPixel, Synthesizer};
use sstvpoem_core::{Encoder, EncoderHandle};

const RATE: u32 = 48_000;

fn argb(red: u8, green: u8, blue: u8) -> i32 {
    (0xFF00_0000u32 | (u32::from(red) << 16) | (u32::from(green) << 8) | u32::from(blue)) as i32
}

/// A deterministic, colourful pattern (not meant to look nice).
fn pattern(width: usize, height: usize) -> Vec<i32> {
    let mut pixels = Vec::with_capacity(width * height);
    for y in 0..height {
        for x in 0..width {
            let red = ((x * 3 + y * 5) % 256) as u8;
            let green = ((x * 7 + y * 11) % 256) as u8;
            let blue = ((x ^ y) % 256) as u8;
            pixels.push(argb(red, green, blue));
        }
    }
    pixels
}

fn rgb_pixels(pixels: &[i32]) -> Vec<RgbPixel> {
    pixels
        .iter()
        .map(|&pixel| {
            let value = pixel as u32;
            RgbPixel::new(
                ((value >> 16) & 0xff) as u8,
                ((value >> 8) & 0xff) as u8,
                (value & 0xff) as u8,
            )
        })
        .collect()
}

fn info(encoder: &Encoder) -> Value {
    serde_json::from_str(&encoder.info_json()).expect("encoderInfo is valid JSON")
}

/// Drain an encoder in `chunk`-sized reads and return every sample.
fn read_all(encoder: &Encoder, chunk: usize) -> Vec<i16> {
    let mut samples = Vec::new();
    let mut buffer = vec![0i16; chunk];
    loop {
        let written = encoder.read(&mut buffer).expect("encoder read");
        if written == 0 {
            break;
        }
        assert!(written <= chunk);
        samples.extend_from_slice(&buffer[..written]);
    }
    samples
}

#[test]
fn robot36_info_is_exact_and_streaming_matches_sstv() {
    let (width, height) = (320, 240);
    let pixels = pattern(width, height);
    let encoder =
        Encoder::new(6, width as i32, height as i32, &pixels, RATE).expect("Robot 36 encoder");
    let value = info(&encoder);
    assert_eq!(value["modeId"], 6);
    assert_eq!(value["width"], 320);
    assert_eq!(value["height"], 240);
    // 1.71 s header + 240 * 150 ms image at 48 kHz.
    assert_eq!(value["totalSamples"], 1_810_080u64);
    assert_eq!(value["durationMs"], 37_710u64);
    assert_eq!(encoder.total_samples(), 1_810_080);
    assert_eq!(encoder.sample_rate(), RATE);

    // 37.71 s * 48 kHz is an exact integer number of samples.
    let streamed = read_all(&encoder, 1920);
    assert_eq!(streamed.len(), 1_810_080);

    // Byte-for-byte identical to feeding sstv's own encoder + synthesizer
    // directly, so our streaming wrapper adds no artefacts.
    let direct_encoder =
        SstvEncoder::new(Mode::Robot36, rgb_pixels(&pixels).into_iter()).expect("sstv encoder");
    let direct: Vec<i16> = Synthesizer::new(direct_encoder, RATE).collect();
    assert_eq!(direct.len(), streamed.len());
    assert_eq!(direct, streamed);

    // Once drained, further reads keep returning 0.
    let mut tail = [7i16; 64];
    assert_eq!(encoder.read(&mut tail).expect("read at end"), 0);
    assert_eq!(encoder.read(&mut tail).expect("read at end"), 0);
    assert!(tail.iter().all(|&sample| sample == 7));
}

#[test]
fn pd120_info_is_exact_and_streams_exactly_total_samples() {
    let (width, height) = (640, 496);
    let pixels = pattern(width, height);
    let encoder =
        Encoder::new(14, width as i32, height as i32, &pixels, RATE).expect("PD-120 encoder");
    let value = info(&encoder);
    assert_eq!(value["modeId"], 14);
    assert_eq!(value["width"], 640);
    assert_eq!(value["height"], 496);
    // 1.71 s header + 248 pairs * 508.48 ms at 48 kHz, floored by the
    // synthesizer's per-tone sample accounting.
    assert_eq!(value["totalSamples"], 6_135_025u64);
    assert_eq!(value["durationMs"], 127_813u64);

    // Drain in 1920-sample chunks and count; keeping the whole 12 MB stream is
    // unnecessary for this check.
    let mut buffer = vec![0i16; 1920];
    let mut total = 0u64;
    let mut reads = 0u32;
    loop {
        let written = encoder.read(&mut buffer).expect("encoder read");
        if written == 0 {
            break;
        }
        assert!(written <= buffer.len());
        total += written as u64;
        reads += 1;
        assert!(reads < 10_000, "encoder never finished");
    }
    assert_eq!(total, 6_135_025);
    assert_eq!(total, encoder.total_samples());
    assert_eq!(encoder.read(&mut buffer).expect("read at end"), 0);
}

#[test]
fn sstv_decoder_recognises_our_robot36_vis_header() {
    let (width, height) = (320, 240);
    let pixels = pattern(width, height);
    let encoder =
        Encoder::new(6, width as i32, height as i32, &pixels, RATE).expect("Robot 36 encoder");
    let samples = read_all(&encoder, 1920);

    // sstv's own decoder, in Auto, must find the VIS header our encoder
    // emitted and decode the image completely.
    let image = sstv::Decoder::from_samples(Mode::Auto, samples.into_iter(), RATE)
        .images()
        .next()
        .expect("sstv's Vis detector should find the encoded Robot 36 header");
    assert_eq!(image.mode(), Mode::Robot36);
    assert!(image.complete());
    assert_eq!((image.width(), image.height()), (320, 240));
    assert_eq!(image.pixels().len(), 320 * 240);
}

#[test]
fn encoder_rejects_invalid_input_without_panicking() {
    let (width, height) = (320, 240);
    let pixels = pattern(width, height);

    // Auto (0) is receive-only; ids outside 1..=18 are invalid.
    assert!(Encoder::new(0, 320, 240, &pixels, RATE).is_err());
    assert!(Encoder::new(19, 320, 240, &pixels, RATE).is_err());
    assert!(Encoder::new(-1, 320, 240, &pixels, RATE).is_err());
    // Dimensions must match the mode exactly; 0/negative are invalid.
    assert!(Encoder::new(6, 320, 256, &pixels, RATE).is_err());
    assert!(Encoder::new(6, 640, 496, &pixels, RATE).is_err());
    assert!(Encoder::new(6, 0, 0, &pixels, RATE).is_err());
    assert!(Encoder::new(6, -320, 240, &pixels, RATE).is_err());
    assert!(Encoder::new(14, 320, 240, &pixels, RATE).is_err());
    // Sample rate must be in the supported range.
    assert!(Encoder::new(6, 320, 240, &pixels, 0).is_err());
    assert!(Encoder::new(6, 320, 240, &pixels, 1_000).is_err());
    assert!(Encoder::new(6, 320, 240, &pixels, 1_000_000).is_err());
    // The pixel buffer must hold at least width * height entries.
    assert!(Encoder::new(6, 320, 240, &pixels[..width * height - 1], RATE).is_err());
    assert!(Encoder::new(6, 320, 240, &[], RATE).is_err());

    // Extra pixels beyond width * height are ignored.
    let mut bigger = pixels.clone();
    bigger.extend_from_slice(&[0i32; 32]);
    let encoder = Encoder::new(6, 320, 240, &bigger, RATE).expect("extra pixels are ignored");
    assert_eq!(encoder.total_samples(), 1_810_080);

    // The unavailable-handle info JSON has every field, all zero.
    let value: Value =
        serde_json::from_str(&Encoder::unavailable_info_json()).expect("placeholder info JSON");
    for key in ["modeId", "width", "height", "totalSamples", "durationMs"] {
        assert_eq!(value[key], 0, "{key} should be zero");
    }
}

#[test]
fn encoder_handle_is_usable_and_destroyable_from_other_threads() {
    let (width, height) = (320, 240);
    let pixels = pattern(width, height);
    // `EncoderHandle` owns a dedicated encoder thread; the non-Send sstv
    // synthesizer never crosses a thread boundary.
    let handle = std::sync::Arc::new(
        EncoderHandle::spawn(6, width as i32, height as i32, pixels, RATE).expect("encoder handle"),
    );
    let info: Value = serde_json::from_str(handle.info_string()).expect("encoderInfo is JSON");
    assert_eq!(info["modeId"], 6);
    assert_eq!(info["totalSamples"], 1_810_080u64);
    assert_eq!(info["durationMs"], 37_710u64);

    // Drain the whole transmission from a thread that did not create the
    // handle, the way a playback/export worker might.
    let reader = std::sync::Arc::clone(&handle);
    let total = std::thread::spawn(move || {
        let mut buffer = vec![0i16; 1920];
        let mut total = 0u64;
        loop {
            let written = reader.read(&mut buffer).expect("read from another thread");
            if written == 0 {
                break;
            }
            total += written as u64;
        }
        total
    })
    .join()
    .expect("reader thread");
    assert_eq!(total, 1_810_080);

    // Destroy is idempotent, and reads after it fail cleanly.
    handle.shutdown();
    handle.shutdown();
    let mut after = [0i16; 8];
    assert!(handle.read(&mut after).is_err());
}

#[test]
fn encoder_accepts_44_1_khz() {
    let (width, height) = (320, 240);
    let pixels = pattern(width, height);
    let encoder =
        Encoder::new(6, width as i32, height as i32, &pixels, 44_100).expect("44.1 kHz encoder");
    let value = info(&encoder);
    let total = value["totalSamples"].as_u64().expect("totalSamples");
    let mut buffer = vec![0i16; 1920];
    let mut counted = 0u64;
    loop {
        let written = encoder.read(&mut buffer).expect("encoder read");
        if written == 0 {
            break;
        }
        counted += written as u64;
    }
    assert_eq!(counted, total);
    let duration = value["durationMs"].as_u64().expect("durationMs");
    // 37.71 s at 44.1 kHz rounds to 37,710 ms (the WAV is just as long).
    assert_eq!(duration, 37_710);
}
