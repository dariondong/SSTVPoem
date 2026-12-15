//! Host-side demo encoder: PNG test card -> SSTV WAV.
//!
//! ```text
//! cargo run --release --features host-tools --example demo_wav -- \
//!     <input.png> <output.wav> [mode] [sample_rate] [--stretch]
//! ```
//!
//! `mode` is a transmit mode id (1..=18) or a name such as `robot36`,
//! `pd120`, `martinm1`; the default is Robot 36. The image is fitted to the
//! mode's dimensions with black bars (aspect preserved) unless `--stretch` is
//! given. Output is mono 16-bit PCM WAV at 48 kHz by default, exactly what
//! the Android receiver/demo path expects (and what a transmitter's line-in
//! wants).
//!
//! This target is gated behind the `host-tools` feature so the Android
//! cdylib build does not pull in the PNG decoder.

use std::env;
use std::fs::File;
use std::io::{BufWriter, Write};
use std::process::ExitCode;

use image::imageops::FilterType;
use image::{DynamicImage, RgbImage};
use sstvpoem_core::mode::{name_from_id, transmit_mode_from_id, TRANSMIT_MODES};
use sstvpoem_core::Encoder;

const DEFAULT_RATE: u32 = 48_000;
const DEFAULT_MODE: i32 = 6; // Robot 36

fn usage() -> &'static str {
    "usage: demo_wav <input.png> <output.wav> [mode] [sample_rate] [--stretch]\n\
     \x20 mode: transmit mode id 1..=18 or a name like robot36, pd120, martinm1 (default robot36)\n\
     \x20 sample_rate: 8000..=192000 (default 48000)\n\
     \x20 --stretch: resize to the mode's aspect instead of adding black bars"
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(message) => {
            eprintln!("error: {message}");
            ExitCode::FAILURE
        }
    }
}

fn run() -> Result<(), String> {
    let mut positional: Vec<String> = Vec::new();
    let mut stretch = false;
    for arg in env::args().skip(1) {
        match arg.as_str() {
            "--help" | "-h" => {
                println!("{}", usage());
                return Ok(());
            }
            "--stretch" => stretch = true,
            other if other.starts_with("--") => {
                return Err(format!("unknown option {other}\n{}", usage()));
            }
            other => positional.push(other.to_string()),
        }
    }
    if positional.len() < 2 {
        return Err(format!(
            "expected an input PNG and an output WAV\n{}",
            usage()
        ));
    }
    if positional.len() > 4 {
        return Err(format!(
            "too many arguments (are you missing quotes around a path?)\n{}",
            usage()
        ));
    }
    let input = &positional[0];
    let output = &positional[1];
    let mode_id = match positional.get(2) {
        Some(token) => parse_mode(token).ok_or_else(|| {
            format!("unknown mode '{token}'; use 1..=18 or a name like robot36 / pd120 / martinm1")
        })?,
        None => DEFAULT_MODE,
    };
    let sample_rate: u32 = match positional.get(3) {
        Some(token) => token
            .parse()
            .map_err(|_| format!("invalid sample rate '{token}'"))?,
        None => DEFAULT_RATE,
    };
    let mode = transmit_mode_from_id(mode_id)
        .ok_or_else(|| format!("mode {mode_id} is not a transmit mode (1..=18)"))?;
    let target_width = mode.image_width();
    let target_height = mode.image_height();

    let source =
        image::open(input.as_str()).map_err(|error| format!("cannot open {input}: {error}"))?;
    if source.width() == 0 || source.height() == 0 {
        return Err(format!("{input} has no pixels"));
    }
    let fitted: RgbImage = if stretch {
        source
            .resize_exact(target_width, target_height, FilterType::Triangle)
            .to_rgb8()
    } else {
        fit_with_bars(&source, target_width, target_height)
    };

    let mut pixels = Vec::with_capacity((target_width * target_height) as usize);
    for pixel in fitted.pixels() {
        let [red, green, blue] = pixel.0;
        pixels.push(
            0xFF00_0000u32 as i32
                | (i32::from(red) << 16)
                | (i32::from(green) << 8)
                | i32::from(blue),
        );
    }

    let encoder = Encoder::new(
        mode_id,
        target_width as i32,
        target_height as i32,
        &pixels,
        sample_rate,
    )
    .map_err(|error| format!("cannot start encoder: {error}"))?;
    let total_samples = encoder.total_samples();
    let data_bytes = total_samples
        .checked_mul(2)
        .filter(|bytes| *bytes <= u64::from(u32::MAX) - 36)
        .ok_or_else(|| String::from("transmission is too long for a WAV file"))?;

    let file = File::create(output).map_err(|error| format!("cannot create {output}: {error}"))?;
    let mut writer = BufWriter::new(file);
    write_wav_header(&mut writer, sample_rate, data_bytes)
        .map_err(|error| format!("cannot write {output}: {error}"))?;

    let mut buffer = vec![0i16; 1920];
    let mut written_samples = 0u64;
    loop {
        let written = encoder
            .read(&mut buffer)
            .map_err(|error| format!("encoder failed: {error}"))?;
        if written == 0 {
            break;
        }
        let mut bytes = Vec::with_capacity(written * 2);
        for &sample in &buffer[..written] {
            bytes.extend_from_slice(&sample.to_le_bytes());
        }
        writer
            .write_all(&bytes)
            .map_err(|error| format!("cannot write {output}: {error}"))?;
        written_samples += written as u64;
    }
    writer
        .flush()
        .map_err(|error| format!("cannot finish {output}: {error}"))?;
    if written_samples != total_samples {
        return Err(format!(
            "internal error: wrote {written_samples} samples, expected {total_samples}"
        ));
    }

    let duration_ms = (total_samples * 1000 + u64::from(sample_rate) / 2) / u64::from(sample_rate);
    let source_note = if stretch {
        String::from("stretched")
    } else {
        String::from("fitted with black bars")
    };
    println!(
        "wrote {output}: {} ({}x{}) at {sample_rate} Hz, {} samples, {:.2} s, image {source_note}",
        name_from_id(mode_id),
        target_width,
        target_height,
        total_samples,
        duration_ms as f64 / 1000.0
    );
    Ok(())
}

/// Scale the source to fit inside the target, preserving its aspect ratio,
/// and centre it on a black canvas.
fn fit_with_bars(source: &DynamicImage, target_width: u32, target_height: u32) -> RgbImage {
    let scale = f64::min(
        f64::from(target_width) / f64::from(source.width()),
        f64::from(target_height) / f64::from(source.height()),
    );
    let width = ((f64::from(source.width()) * scale).round() as u32).clamp(1, target_width);
    let height = ((f64::from(source.height()) * scale).round() as u32).clamp(1, target_height);
    let scaled = source
        .resize_exact(width, height, FilterType::Triangle)
        .to_rgb8();
    let mut canvas = RgbImage::new(target_width, target_height);
    let offset_x = (target_width - width) / 2;
    let offset_y = (target_height - height) / 2;
    for (x, y, pixel) in scaled.enumerate_pixels() {
        canvas.put_pixel(offset_x + x, offset_y + y, *pixel);
    }
    canvas
}

fn parse_mode(token: &str) -> Option<i32> {
    if let Ok(id) = token.parse::<i32>() {
        if transmit_mode_from_id(id).is_some() {
            return Some(id);
        }
    }
    let wanted = normalize(token);
    for id in 1..=TRANSMIT_MODES {
        if normalize(name_from_id(id)) == wanted || normalize(&format!("mode{id}")) == wanted {
            return Some(id);
        }
    }
    // Shorthands people actually type.
    let aliases: [(&str, i32); 8] = [
        ("robot36", 6),
        ("robot72", 7),
        ("pd50", 12),
        ("pd90", 13),
        ("pd120", 14),
        ("martin1", 4),
        ("martin2", 5),
        ("scottie1", 1),
    ];
    if wanted == "auto" {
        return None;
    }
    aliases
        .iter()
        .find(|(name, _)| *name == wanted)
        .map(|(_, id)| *id)
}

fn normalize(token: &str) -> String {
    token
        .chars()
        .filter(char::is_ascii_alphanumeric)
        .map(|character| character.to_ascii_lowercase())
        .collect()
}

/// Mono 16-bit PCM RIFF/WAVE header.
fn write_wav_header(
    writer: &mut impl Write,
    sample_rate: u32,
    data_bytes: u64,
) -> std::io::Result<()> {
    writer.write_all(b"RIFF")?;
    writer.write_all(&((data_bytes + 36) as u32).to_le_bytes())?;
    writer.write_all(b"WAVE")?;
    writer.write_all(b"fmt ")?;
    writer.write_all(&16u32.to_le_bytes())?;
    writer.write_all(&1u16.to_le_bytes())?; // format: PCM
    writer.write_all(&1u16.to_le_bytes())?; // channels: mono
    writer.write_all(&sample_rate.to_le_bytes())?;
    writer.write_all(&(sample_rate * 2).to_le_bytes())?; // byte rate
    writer.write_all(&2u16.to_le_bytes())?; // block align
    writer.write_all(&16u16.to_le_bytes())?; // bits per sample
    writer.write_all(b"data")?;
    writer.write_all(&(data_bytes as u32).to_le_bytes())?;
    Ok(())
}
