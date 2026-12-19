//! Host end-to-end tests for the receiver.
//!
//! These drive the same public API the JNI bridge calls: encode an image with
//! [`Encoder`], feed the PCM in 20 ms chunks to a [`Receiver`], poll the
//! status JSON and copy the decoded image back out. Robot 36 and PD-120 are
//! exercised in Auto (VIS) mode, plus manual mode, mode changes, signal-loss
//! handling and telemetry.

use std::time::{Duration, Instant};

use serde_json::Value;
use sstv::{ms, Decoder, Event, Hz, Mode as SstvMode, Synthesizer, Tone};

use sstvpoem_core::{Encoder, ImageCopy, Receiver};

const RATE: u32 = 48_000;
/// 20 ms at 48 kHz: the chunk size the Android capture thread feeds.
const CHUNK: usize = 960;

fn status(receiver: &Receiver) -> Value {
    serde_json::from_str(&receiver.status_json()).expect("status is valid JSON")
}

/// Poll the status until `predicate` holds; panic with the last status on
/// timeout, which keeps CI failures diagnosable.
fn wait_for(
    receiver: &Receiver,
    timeout: Duration,
    what: &str,
    predicate: impl Fn(&Value) -> bool,
) -> Value {
    let start = Instant::now();
    loop {
        let value = status(receiver);
        if predicate(&value) {
            return value;
        }
        if start.elapsed() > timeout {
            panic!("timed out waiting for {what}; last status: {value}");
        }
        std::thread::sleep(Duration::from_millis(2));
    }
}

fn feed_all(receiver: &Receiver, samples: &[i16]) {
    for chunk in samples.chunks(CHUNK) {
        receiver.feed(chunk);
    }
}

/// One second of silence, i.e. audio after the last image line. A live
/// receiver never stops sampling exactly at the end of the last sync; the
/// `sstv` decoder needs those trailing samples to emit the final rows and
/// the ImageEnd event. The Android demo player feeds the same kind of tail.
fn feed_tail(receiver: &Receiver) {
    feed_all(receiver, &vec![0i16; RATE as usize]);
}

fn argb(red: u8, green: u8, blue: u8) -> i32 {
    (0xFF00_0000u32 | (u32::from(red) << 16) | (u32::from(green) << 8) | u32::from(blue)) as i32
}

/// A test card with smooth RGB ramps and large flat bands (white, red, black)
/// so both luminance and chroma have something to reproduce.
fn test_image(width: usize, height: usize) -> Vec<i32> {
    let mut pixels = vec![0i32; width * height];
    for y in 0..height {
        for x in 0..width {
            let (red, green, blue) = if y < height / 10 {
                (250u8, 250u8, 250u8)
            } else if (height / 2..height / 2 + height / 10).contains(&y) {
                (230u8, 30u8, 30u8)
            } else if y >= height * 9 / 10 {
                (8u8, 8u8, 8u8)
            } else {
                (
                    (x * 255 / (width - 1)) as u8,
                    (y * 255 / (height - 1)) as u8,
                    (((x + y) * 255) / (width + height - 2)) as u8,
                )
            };
            pixels[y * width + x] = argb(red, green, blue);
        }
    }
    pixels
}

/// Encode `pixels` for `mode_id` and return the complete PCM stream plus the
/// parsed `encoderInfo` JSON.
fn encode_image(mode_id: i32, width: usize, height: usize, pixels: &[i32]) -> (Vec<i16>, Value) {
    let encoder = Encoder::new(mode_id, width as i32, height as i32, pixels, RATE)
        .expect("encoder should accept a mode-sized image");
    let info: Value =
        serde_json::from_str(&encoder.info_json()).expect("encoderInfo is valid JSON");
    let total = info["totalSamples"].as_u64().expect("totalSamples") as usize;
    let mut samples = Vec::with_capacity(total);
    let mut buffer = vec![0i16; 1920];
    loop {
        let written = encoder.read(&mut buffer).expect("encoder read");
        if written == 0 {
            break;
        }
        samples.extend_from_slice(&buffer[..written]);
    }
    (samples, info)
}

fn mean_abs_error(expected: &[i32], actual: &[i32]) -> f64 {
    assert_eq!(expected.len(), actual.len());
    let mut total = 0.0f64;
    for (&expected_pixel, &actual_pixel) in expected.iter().zip(actual.iter()) {
        let expected_pixel = expected_pixel as u32;
        let actual_pixel = actual_pixel as u32;
        for shift in [16u32, 8, 0] {
            let expected_channel = ((expected_pixel >> shift) & 0xff) as i32;
            let actual_channel = ((actual_pixel >> shift) & 0xff) as i32;
            total += f64::from((expected_channel - actual_channel).abs());
        }
    }
    total / (expected.len() * 3) as f64
}

fn copied_image(receiver: &Receiver, width: usize, height: usize) -> Vec<i32> {
    let mut pixels = vec![0i32; width * height];
    match receiver.image(&mut pixels) {
        ImageCopy::Copied {
            width: got_width,
            height: got_height,
            ..
        } => {
            assert_eq!(got_width, width);
            assert_eq!(got_height, height);
        }
        other => panic!("expected a full image, got {other:?}"),
    }
    pixels
}

fn assert_similar(expected: &[i32], actual: &[i32], limit: f64) {
    let error = mean_abs_error(expected, actual);
    assert!(
        error < limit,
        "decoded image differs too much: mean abs error {error:.2} (limit {limit})"
    );
}

#[test]
fn martin_m3_and_m4_auto_round_trip() {
    for (mode_id, mode_name) in [(19, "Martin M3"), (20, "Martin M4")] {
        let (width, height) = (320, 128);
        let pixels = test_image(width, height);
        let (samples, info) = encode_image(mode_id, width, height, &pixels);
        assert_eq!(info["modeId"], mode_id);
        assert_eq!(info["width"], 320);
        assert_eq!(info["height"], 128);
        let receiver = Receiver::new(RATE, 0).expect("auto receiver");
        feed_all(&receiver, &samples);
        feed_tail(&receiver);
        let done = wait_for(&receiver, Duration::from_secs(40), mode_name, |value| {
            matches!(
                value["phase"].as_str(),
                Some("complete") | Some("incomplete")
            )
        });
        assert_eq!(done["phase"].as_str(), Some("complete"), "status: {done}");
        assert_eq!(done["auto"], true);
        assert_eq!(done["modeId"], mode_id);
        assert_eq!(done["modeName"], mode_name);
        assert_eq!(done["width"], 320);
        assert_eq!(done["height"], 128);
        assert_eq!(done["rows"], 128);
        assert_eq!(done["totalRows"], 128);
        assert_eq!(done["lastComplete"], true);
        assert_eq!(done["error"], "");
        receiver.shutdown();
    }
}

#[test]
fn robot36_auto_round_trip() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (samples, info) = encode_image(6, width, height, &pixels);

    // Exact known length of Robot 36 at 48 kHz: 1.71 s header + 36 s image.
    assert_eq!(info["modeId"], 6);
    assert_eq!(info["width"], 320);
    assert_eq!(info["height"], 240);
    assert_eq!(info["totalSamples"], 1_810_080u64);
    assert_eq!(info["durationMs"], 37_710u64);
    assert_eq!(samples.len(), 1_810_080);

    let receiver = Receiver::new(RATE, 0).expect("auto receiver");
    feed_all(&receiver, &samples);

    // Live level/SNR are measured while the audio is still on the air. After the
    // silence tail (needed to flush the last rows) the input really is quiet.
    let live = status(&receiver);
    let level = live["levelDb"].as_f64().expect("levelDb");
    let peak = live["peakDb"].as_f64().expect("peakDb");
    let snr = live["snrDb"].as_f64().expect("snrDb");
    assert!((-15.0..=0.0).contains(&level), "levelDb {level} ({live})");
    assert!(peak >= level - 0.5, "peakDb {peak} vs levelDb {level}");
    assert!(snr > 10.0, "snrDb {snr} ({live})");
    assert!(live["spectrum"].as_array().map(Vec::len) == Some(128));
    assert!(live["waveform"].as_array().map(Vec::len) == Some(96));

    feed_tail(&receiver);

    let done = wait_for(
        &receiver,
        Duration::from_secs(30),
        "Robot 36 auto image",
        |value| {
            matches!(
                value["phase"].as_str(),
                Some("complete") | Some("incomplete")
            )
        },
    );
    assert_eq!(done["phase"].as_str(), Some("complete"), "status: {done}");
    assert_eq!(done["auto"], true);
    assert_eq!(done["modeId"], 6);
    assert_eq!(done["modeName"], "Robot 36");
    assert_eq!(done["width"], 320);
    assert_eq!(done["height"], 240);
    assert_eq!(done["rows"], 240);
    assert_eq!(done["totalRows"], 240);
    assert_eq!(done["progress"], 1.0);
    assert_eq!(done["lastComplete"], true);
    assert_eq!(done["completedSeq"], 1);
    assert_eq!(done["error"], "");
    let elapsed = done["elapsedMs"].as_i64().expect("elapsedMs");
    assert!(
        (34_000..=38_000).contains(&elapsed),
        "elapsedMs should track the 36 s of audio, got {elapsed} ({done})"
    );
    // The status schema keeps both arrays even after the tail went quiet.
    assert!(done["spectrum"].as_array().map(Vec::len) == Some(128));
    assert!(done["waveform"].as_array().map(Vec::len) == Some(96));

    let received = copied_image(&receiver, width, height);
    assert_similar(&pixels, &received, 16.0);

    let receiver_seq = done["imageSeq"].as_u64().expect("imageSeq");
    let mut probe = vec![0i32; width * height];
    match receiver.image(&mut probe) {
        ImageCopy::Copied { seq, .. } => assert_eq!(seq, receiver_seq),
        other => panic!("image should still be readable after completion, got {other:?}"),
    }
    receiver.shutdown();
}

#[test]
fn pd120_auto_round_trip() {
    let (width, height) = (640, 496);
    let pixels = test_image(width, height);
    let (samples, info) = encode_image(14, width, height, &pixels);

    // PD-120 at 48 kHz: 1.71 s header + 248 pairs * 508.48 ms.
    assert_eq!(info["modeId"], 14);
    assert_eq!(info["width"], 640);
    assert_eq!(info["height"], 496);
    assert_eq!(info["totalSamples"], 6_135_025u64);
    assert_eq!(info["durationMs"], 127_813u64);
    assert_eq!(samples.len(), 6_135_025);

    let receiver = Receiver::new(RATE, 0).expect("auto receiver");
    feed_all(&receiver, &samples);
    feed_tail(&receiver);

    let done = wait_for(
        &receiver,
        Duration::from_secs(60),
        "PD-120 auto image",
        |value| {
            matches!(
                value["phase"].as_str(),
                Some("complete") | Some("incomplete")
            )
        },
    );
    assert_eq!(done["phase"].as_str(), Some("complete"), "status: {done}");
    assert_eq!(done["auto"], true);
    assert_eq!(done["modeId"], 14);
    assert_eq!(done["modeName"], "PD-120");
    assert_eq!(done["width"], 640);
    assert_eq!(done["height"], 496);
    assert_eq!(done["rows"], 496);
    assert_eq!(done["totalRows"], 496);
    assert_eq!(done["progress"], 1.0);
    assert_eq!(done["lastComplete"], true);
    assert_eq!(done["completedSeq"], 1);
    assert_eq!(done["error"], "");
    let elapsed = done["elapsedMs"].as_i64().expect("elapsedMs");
    assert!(
        (122_000..=129_000).contains(&elapsed),
        "elapsedMs should track the 126 s of audio, got {elapsed}"
    );
    // Full-resolution status must survive the JSON round trip.
    assert_eq!(done["spectrum"].as_array().map(Vec::len), Some(128));
    assert_eq!(done["waveform"].as_array().map(Vec::len), Some(96));

    let received = copied_image(&receiver, width, height);
    assert_similar(&pixels, &received, 16.0);
    receiver.shutdown();
}

#[test]
fn two_images_back_to_back_keep_listening() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (samples, _) = encode_image(6, width, height, &pixels);

    let receiver = Receiver::new(RATE, 0).expect("auto receiver");
    // Feed the first transmission plus a short silence tail so the decoder can
    // emit the final rows and ImageEnd, then feed the second transmission with
    // no gap of its own: the decoder must go back to searching after ImageEnd
    // and find the second VIS.
    feed_all(&receiver, &samples);
    feed_tail(&receiver);
    let first = wait_for(
        &receiver,
        Duration::from_secs(40),
        "first of two images",
        |value| value["completedSeq"].as_u64() == Some(1),
    );
    assert_eq!(first["phase"].as_str(), Some("complete"), "status: {first}");
    assert_eq!(first["rows"], 240);

    feed_all(&receiver, &samples);
    feed_tail(&receiver);
    let second = wait_for(
        &receiver,
        Duration::from_secs(40),
        "second of two images",
        |value| value["completedSeq"].as_u64() == Some(2),
    );
    assert_eq!(
        second["phase"].as_str(),
        Some("complete"),
        "status: {second}"
    );
    assert_eq!(second["modeId"], 6);
    assert_eq!(second["rows"], 240);
    assert_eq!(second["lastComplete"], true);
    // completedSeq increments exactly once per ImageEnd; the receiver held
    // exactly two images.
    std::thread::sleep(Duration::from_millis(100));
    let after = status(&receiver);
    assert_eq!(after["completedSeq"], 2);
    assert_eq!(after["phase"].as_str(), Some("complete"));

    let received = copied_image(&receiver, width, height);
    assert_similar(&pixels, &received, 16.0);
    receiver.shutdown();
}

#[test]
fn manual_mode_acquires_without_vis() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (samples, _) = encode_image(6, width, height, &pixels);

    // Manual Robot 36 from the start: the decoder locks onto line syncs
    // rather than reading a VIS header.
    let receiver = Receiver::new(RATE, 6).expect("manual receiver");
    let before = status(&receiver);
    assert_eq!(before["phase"].as_str(), Some("idle"));
    assert_eq!(before["auto"], false);
    assert_eq!(before["modeId"], 6);
    assert_eq!(before["modeName"], "Robot 36");
    assert_eq!(before["width"], 0);
    assert_eq!(before["height"], 0);

    feed_all(&receiver, &samples);
    feed_tail(&receiver);
    let done = wait_for(
        &receiver,
        Duration::from_secs(30),
        "manual Robot 36 image",
        |value| {
            matches!(
                value["phase"].as_str(),
                Some("complete") | Some("incomplete")
            )
        },
    );
    assert_eq!(done["phase"].as_str(), Some("complete"), "status: {done}");
    assert_eq!(done["auto"], false);
    assert_eq!(done["modeId"], 6);
    assert_eq!(done["modeName"], "Robot 36");
    assert_eq!(done["rows"], 240);
    assert_eq!(done["completedSeq"], 1);
    let received = copied_image(&receiver, width, height);
    assert_similar(&pixels, &received, 16.0);
    receiver.shutdown();
}

#[test]
fn set_mode_clears_image_and_restarts_decoder() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (samples, _) = encode_image(6, width, height, &pixels);

    let receiver = Receiver::new(RATE, 0).expect("auto receiver");
    // Feed the header plus a few seconds of image audio and wait for a
    // partial image.
    let prefix = &samples[..(RATE as usize * 6)];
    feed_all(&receiver, prefix);
    let partial = wait_for(
        &receiver,
        Duration::from_secs(10),
        "partial image",
        |value| value["phase"].as_str() == Some("image") && value["rows"].as_u64().unwrap_or(0) > 0,
    );
    let partial_rows = partial["rows"].as_u64().expect("rows");
    assert!(partial_rows < 240);

    // An invalid mode is rejected, records an error and leaves the image.
    assert!(!receiver.set_mode(21));
    let after_invalid = status(&receiver);
    assert!(
        !after_invalid["error"].as_str().unwrap_or("").is_empty(),
        "invalid setMode should set an error: {after_invalid}"
    );
    let mut probe = vec![0i32; width * height];
    assert!(matches!(
        receiver.image(&mut probe),
        ImageCopy::Copied { .. }
    ));

    // A valid setMode drops queued audio, clears the image and bumps imageSeq.
    assert!(receiver.set_mode(6));
    let cleared = status(&receiver);
    assert_eq!(cleared["phase"].as_str(), Some("idle"));
    assert_eq!(cleared["auto"], false);
    assert_eq!(cleared["modeId"], 6);
    assert_eq!(cleared["modeName"], "Robot 36");
    assert_eq!(cleared["rows"], 0);
    assert_eq!(cleared["width"], 0);
    assert_eq!(cleared["height"], 0);
    assert_eq!(cleared["completedSeq"], 0);
    assert_eq!(cleared["error"], "");
    assert!(
        cleared["imageSeq"].as_u64().unwrap() > partial["imageSeq"].as_u64().unwrap(),
        "setMode should bump imageSeq so pollers notice the cleared image"
    );
    assert_eq!(receiver.image(&mut probe), ImageCopy::None);

    // The restarted decoder reads the whole transmission in the new manual
    // mode and reassembles it.
    feed_all(&receiver, &samples);
    feed_tail(&receiver);
    let done = wait_for(
        &receiver,
        Duration::from_secs(30),
        "image after setMode",
        |value| {
            matches!(
                value["phase"].as_str(),
                Some("complete") | Some("incomplete")
            )
        },
    );
    assert_eq!(done["phase"].as_str(), Some("complete"), "status: {done}");
    assert_eq!(done["auto"], false);
    assert_eq!(done["modeId"], 6);
    assert_eq!(done["rows"], 240);
    assert_eq!(done["completedSeq"], 1);
    let received = copied_image(&receiver, width, height);
    assert_similar(&pixels, &received, 16.0);
    receiver.shutdown();
}

#[test]
fn signal_loss_marks_incomplete_and_recovers() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (samples, _) = encode_image(6, width, height, &pixels);
    let receiver = Receiver::new(RATE, 0).expect("auto receiver");

    // Header plus ~6 s of image audio: not enough to finish the image.
    let prefix = &samples[..RATE as usize * 8];
    feed_all(&receiver, prefix);
    let partial = wait_for(
        &receiver,
        Duration::from_secs(10),
        "partial image",
        |value| value["phase"].as_str() == Some("image") && value["rows"].as_u64().unwrap_or(0) > 0,
    );
    let rows_before = partial["rows"].as_u64().expect("rows");
    assert!(rows_before < 240);

    // The signal drops: 3 s of digital silence. The receiver should close the
    // image as incomplete after ~1.5 s, exactly once.
    let silence = vec![0i16; RATE as usize * 3];
    feed_all(&receiver, &silence);
    let ended = wait_for(
        &receiver,
        Duration::from_secs(10),
        "incomplete image after signal loss",
        |value| value["phase"].as_str() == Some("incomplete"),
    );
    assert_eq!(ended["lastComplete"], false);
    assert_eq!(ended["completedSeq"], 1);
    assert_eq!(ended["modeId"], 6);
    let rows_ended = ended["rows"].as_u64().expect("rows");
    assert!(rows_ended < 240, "incomplete image rows {rows_ended}");
    let progress = ended["progress"].as_f64().expect("progress");
    assert!((0.0..1.0).contains(&progress), "progress {progress}");
    // The partial image remains readable.
    let mut partial_image = vec![0i32; width * height];
    assert!(matches!(
        receiver.image(&mut partial_image),
        ImageCopy::Copied { .. }
    ));
    let non_white = partial_image.iter().filter(|&&pixel| pixel != -1).count();
    assert!(non_white > 0, "partial image should contain decoded rows");

    // Keep listening: a fresh, complete transmission decodes after the drop.
    feed_all(&receiver, &samples);
    feed_tail(&receiver);
    let done = wait_for(
        &receiver,
        Duration::from_secs(30),
        "complete image after recovery",
        |value| value["completedSeq"].as_u64() == Some(2),
    );
    assert_eq!(done["phase"].as_str(), Some("complete"), "status: {done}");
    assert_eq!(done["modeId"], 6);
    assert_eq!(done["rows"], 240);
    assert_eq!(done["lastComplete"], true);
    let received = copied_image(&receiver, width, height);
    assert_similar(&pixels, &received, 16.0);
    receiver.shutdown();
}

#[test]
fn telemetry_is_live_before_any_image() {
    let receiver = Receiver::new(RATE, 0).expect("auto receiver");
    let before = status(&receiver);
    assert_eq!(before["phase"].as_str(), Some("idle"));
    assert_eq!(before["imageSeq"], 0);
    assert_eq!(before["levelDb"], -120.0);
    assert_eq!(before["peakDb"], -120.0);
    assert_eq!(before["snrDb"], 0.0);
    assert_eq!(before["spectrum"].as_array().map(Vec::len), Some(128));
    assert_eq!(before["waveform"].as_array().map(Vec::len), Some(96));

    // A 600 ms, 1900 Hz full-scale tone: no VIS, so still idle, but the
    // telemetry must track it live.
    let tone: Vec<i16> =
        Synthesizer::new([Tone::new(Hz!(1900), ms!(600))].into_iter(), RATE).collect();
    feed_all(&receiver, &tone);
    let value = status(&receiver);
    assert_eq!(value["phase"].as_str(), Some("idle"));
    assert_eq!(value["imageSeq"], 0);
    assert_eq!(value["elapsedMs"], 0);
    assert_eq!(value["error"], "");

    let level = value["levelDb"].as_f64().expect("levelDb");
    let peak = value["peakDb"].as_f64().expect("peakDb");
    let snr = value["snrDb"].as_f64().expect("snrDb");
    assert!(
        (-10.0..=0.0).contains(&level),
        "full-scale tone level should be near -3 dBFS, got {level}"
    );
    assert!(
        (-8.0..=0.0).contains(&peak),
        "full-scale tone peak should be near -3 dBFS, got {peak}"
    );
    assert!(snr > 20.0, "tone SNR should be high, got {snr}");

    let spectrum = value["spectrum"].as_array().expect("spectrum");
    assert_eq!(spectrum.len(), 128);
    let values: Vec<f64> = spectrum
        .iter()
        .map(|entry| entry.as_f64().expect("spectrum value"))
        .collect();
    let (peak_index, peak_value) = values
        .iter()
        .enumerate()
        .max_by(|left, right| left.1.total_cmp(right.1))
        .map(|(index, &value)| (index, value))
        .expect("non-empty spectrum");
    // 600 Hz + index * 2200/127 = 1900 Hz -> index ~75.
    assert!(
        (72..=78).contains(&peak_index),
        "1900 Hz tone should peak around bucket 75, got {peak_index} (value {peak_value})"
    );
    assert!(peak_value > 0.85, "tone bucket strength {peak_value}");
    assert!(values.iter().all(|&value| (0.0..=1.0).contains(&value)));

    let waveform = value["waveform"].as_array().expect("waveform");
    assert_eq!(waveform.len(), 96);
    let wave: Vec<f64> = waveform
        .iter()
        .map(|entry| entry.as_f64().expect("waveform value"))
        .collect();
    assert!(wave.iter().all(|&value| (-1.0..=1.0).contains(&value)));
    let wave_peak = wave.iter().fold(0.0f64, |acc, &value| acc.max(value.abs()));
    assert!(
        wave_peak > 0.3,
        "scope waveform should be alive, peak {wave_peak}"
    );
    receiver.shutdown();
}

/// Length of the VOX + VIS + leading-sync header for a mode at [RATE].
fn header_samples(mode: SstvMode) -> usize {
    mode.header_tones()
        .map(|tone| (tone.duration.ns() * u64::from(RATE) / 1_000_000_000) as usize)
        .sum()
}

fn decoder_events(samples: &[i16], mode: SstvMode) -> Vec<Event> {
    Decoder::from_samples(mode, samples.iter().copied(), RATE)
        .events()
        .collect()
}

/// Replace the eight VIS code/parity bit tones with silence while leaving the
/// VOX, leader, break, start and stop tones intact. Auto/VIS detection must now
/// fail, but a known-mode receiver can still use the preamble as a frame
/// boundary and lock the image itself by line sync.
fn corrupt_vis_code_bits(samples: &mut [i16], mode: SstvMode) {
    let mut offset = 0usize;
    for (index, tone) in mode.header_tones().enumerate() {
        let length = (tone.duration.ns() * u64::from(RATE) / 1_000_000_000) as usize;
        if (12..=19).contains(&index) {
            let end = (offset + length).min(samples.len());
            if offset < end {
                samples[offset..end].fill(0);
            }
        }
        offset += length;
    }
}

fn image_start_count(events: &[Event]) -> usize {
    events
        .iter()
        .filter(|event| matches!(event, Event::ImageStart(_)))
        .count()
}

fn image_end_flags(events: &[Event]) -> Vec<bool> {
    events
        .iter()
        .filter_map(|event| match event {
            Event::ImageEnd { complete } => Some(*complete),
            _ => None,
        })
        .collect()
}

#[test]
fn vis_boundary_cuts_a_truncated_image_in_auto_mode() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (a, _) = encode_image(6, width, height, &pixels);
    let (b, _) = encode_image(6, width, height, &pixels);
    let header = header_samples(SstvMode::Robot36);
    // Truncate A to about one third of its image data, then start B's full
    // VOX/VIS/image stream with no explicit clue that A was cut.
    let cut = header + (a.len() - header) / 3;
    let mut stream = a[..cut].to_vec();
    stream.extend_from_slice(&b);
    stream.extend(std::iter::repeat_n(0i16, RATE as usize));

    let events = decoder_events(&stream, SstvMode::Auto);
    assert_eq!(
        image_start_count(&events),
        2,
        "expected two acquired images"
    );
    assert_eq!(
        image_end_flags(&events),
        vec![false, true],
        "the truncated image must end incomplete and the next image complete"
    );
}

#[test]
fn manual_midstream_acquisition_is_cut_at_the_next_vis() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (a, _) = encode_image(6, width, height, &pixels);
    let (b, _) = encode_image(6, width, height, &pixels);
    let header = header_samples(SstvMode::Robot36);
    // Tune in a quarter of the way through A's image data, with no VIS for A.
    let start = header + (a.len() - header) / 4;
    let mut stream = a[start..].to_vec();
    stream.extend_from_slice(&b);
    stream.extend(std::iter::repeat_n(0i16, RATE as usize));

    let events = decoder_events(&stream, SstvMode::Robot36);
    assert_eq!(
        image_start_count(&events),
        2,
        "expected partial A and full B"
    );
    assert_eq!(
        image_end_flags(&events),
        vec![false, true],
        "the midstream image must be cut before B's VIS, not absorb B's rows"
    );
}

#[test]
fn manual_mode_soft_preamble_cuts_when_next_vis_is_unreadable() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (a, _) = encode_image(6, width, height, &pixels);
    let (b, _) = encode_image(6, width, height, &pixels);
    let header = header_samples(SstvMode::Robot36);
    // Truncate A, then send B with an intact VOX/leader/break/leader/start
    // preamble but unreadable VIS code/parity bits. A full-VIS detector must
    // not be required for a known-mode receiver to separate the two frames.
    let cut = header + (a.len() - header) / 3;
    let mut stream = a[..cut].to_vec();
    let mut b_corrupt = b;
    corrupt_vis_code_bits(&mut b_corrupt, SstvMode::Robot36);
    stream.extend_from_slice(&b_corrupt);
    stream.extend(std::iter::repeat_n(0i16, RATE as usize));

    let events = decoder_events(&stream, SstvMode::Robot36);
    assert_eq!(
        image_start_count(&events),
        2,
        "expected truncated A and line-sync-acquired B"
    );
    assert_eq!(
        image_end_flags(&events),
        vec![false, true],
        "the soft preamble must cut A and let B decode despite its unreadable VIS"
    );
}

#[test]
fn auto_midstream_waits_for_the_next_vis() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (a, _) = encode_image(6, width, height, &pixels);
    let (b, _) = encode_image(6, width, height, &pixels);
    let header = header_samples(SstvMode::Robot36);
    // Auto mode has no mode information for a mid-image entry; it must skip A
    // and decode the next complete image at its VIS.
    let start = header + (a.len() - header) / 4;
    let mut stream = a[start..].to_vec();
    stream.extend_from_slice(&b);
    stream.extend(std::iter::repeat_n(0i16, RATE as usize));

    let events = decoder_events(&stream, SstvMode::Auto);
    assert_eq!(image_start_count(&events), 1);
    assert_eq!(image_end_flags(&events), vec![true]);
}

#[test]
fn receiver_keeps_both_images_when_a_truncated_image_is_followed_by_another() {
    let (width, height) = (320, 240);
    let pixels = test_image(width, height);
    let (a, _) = encode_image(6, width, height, &pixels);
    let (b, _) = encode_image(6, width, height, &pixels);
    let header = header_samples(SstvMode::Robot36);
    let cut = header + (a.len() - header) / 3;
    let mut stream = a[..cut].to_vec();
    stream.extend_from_slice(&b);

    let receiver = Receiver::new(RATE, 0).expect("auto receiver");
    feed_all(&receiver, &stream);
    feed_tail(&receiver);
    let done = wait_for(
        &receiver,
        Duration::from_secs(40),
        "both images after a truncated first image",
        |value| value["completedSeq"].as_u64() == Some(2),
    );
    assert_eq!(done["phase"].as_str(), Some("complete"), "status: {done}");
    assert_eq!(done["modeId"], 6);
    assert_eq!(done["rows"], 240);
    assert_eq!(done["lastComplete"], true);
    let received = copied_image(&receiver, width, height);
    assert_similar(&pixels, &received, 16.0);
    receiver.shutdown();
}
