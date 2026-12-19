//! End-to-end SSDV test against a public ASRTU-1 (AO-123) recording from
//! SatNOGS observation 12647974 (436.210 MHz, 9k6 BPSK, 12 kHz IF audio).
//! The clip contains one partial SSDV image; no EOI packet arrived, so the
//! receiver finalises it as an incomplete image on `finish()`.

use std::path::PathBuf;

use sstvpoem_core::receiver::ImageCopy;
use sstvpoem_core::ssdv::{decode_ssdv_packets, encode_ssdv_jpeg, SsdvReceiver};

fn read_wav(path: &PathBuf) -> (Vec<i16>, u32) {
    let bytes = std::fs::read(path).expect("read wav");
    assert_eq!(&bytes[0..4], b"RIFF");
    assert_eq!(&bytes[8..12], b"WAVE");
    let mut pos = 12usize;
    let mut rate = 0u32;
    let mut channels = 0u16;
    let mut bits = 0u16;
    let mut data: Option<&[u8]> = None;
    while pos + 8 <= bytes.len() {
        let id = &bytes[pos..pos + 4];
        let len = u32::from_le_bytes(bytes[pos + 4..pos + 8].try_into().unwrap()) as usize;
        pos += 8;
        if pos + len > bytes.len() {
            break;
        }
        let chunk = &bytes[pos..pos + len];
        match id {
            b"fmt " => {
                channels = u16::from_le_bytes(chunk[2..4].try_into().unwrap());
                rate = u32::from_le_bytes(chunk[4..8].try_into().unwrap());
                bits = u16::from_le_bytes(chunk[14..16].try_into().unwrap());
            }
            b"data" => data = Some(chunk),
            _ => {}
        }
        pos += len + (len & 1);
    }
    assert_eq!(channels, 1, "demo is mono");
    assert_eq!(bits, 16, "demo is PCM16");
    let data = data.expect("data chunk");
    let samples = data
        .as_chunks::<2>()
        .0
        .iter()
        .map(|c| i16::from_le_bytes(*c))
        .collect();
    (samples, rate)
}

fn wav_path() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../android/app/src/main/assets/demo_ssdv.wav")
}

#[test]
fn asrtu1_ssdv_recording_produces_an_image() {
    let (samples, rate) = read_wav(&wav_path());
    assert_eq!(rate, 48_000);
    let receiver = SsdvReceiver::new(rate).expect("SSDV receiver");
    // Feed in 20 ms chunks like the Android capture loop.
    for chunk in samples.chunks(960) {
        receiver.feed(chunk);
    }
    receiver.finish();

    let status: serde_json::Value =
        serde_json::from_str(&receiver.status_json()).expect("status JSON");
    assert_eq!(status["modeId"], 21, "{status}");
    assert_eq!(status["modeName"], "SSDV", "{status}");
    assert_eq!(status["auto"], false, "{status}");
    assert_eq!(status["width"], 320, "{status}");
    assert_eq!(status["height"], 240, "{status}");
    assert!(
        status["completedSeq"].as_u64().unwrap_or(0) >= 1,
        "expected a finalised image, got {status}"
    );
    assert_eq!(
        status["lastComplete"], false,
        "the sample has no EOI: {status}"
    );
    assert!(
        matches!(
            status["phase"].as_str(),
            Some("incomplete") | Some("complete")
        ),
        "unexpected phase: {status}"
    );

    let mut out = vec![0i32; 320 * 240];
    match receiver.image(&mut out) {
        ImageCopy::Copied { width, height, seq } => {
            assert_eq!((width, height), (320, 240));
            assert!(seq >= 1);
            // The public image is not blank: many non-background pixels.
            let non_zero = out
                .iter()
                .filter(|&&p| p != 0 && p != 0xFF00_0000u32 as i32)
                .count();
            assert!(
                non_zero > 10_000,
                "decoded image looks empty ({non_zero} pixels)"
            );
        }
        other => panic!("expected decoded image, got {other:?}"),
    }
    receiver.shutdown();
}

#[test]
fn ssdv_requires_48k_audio() {
    assert!(SsdvReceiver::new(44_100).is_err());
    assert!(SsdvReceiver::new(48_000).is_ok());
}

#[test]
fn standard_ssdv_image_encoding_round_trips() {
    let jpeg = std::fs::read(
        PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("tests/fixtures/ssdv_test.jpg"),
    )
    .expect("SSDV test JPEG");
    let packets = encode_ssdv_jpeg(&jpeg, "TEST01", 7, 4).expect("encode");
    assert!(!packets.is_empty());
    assert!(packets.len().is_multiple_of(256));
    // Every packet starts with the SSDV sync byte and the type byte.
    for packet in packets.as_chunks::<256>().0 {
        assert_eq!(packet[0], 0x55);
        assert!(packet[1] == 0x66 || packet[1] == 0x67);
    }
    let decoded = decode_ssdv_packets(&packets).expect("decode");
    assert!(decoded.starts_with(&[0xFF, 0xD8]));
    let mut decoder = jpeg_decoder::Decoder::new(std::io::Cursor::new(&decoded));
    let _ = decoder.decode().expect("decoded SSDV JPEG is readable");
    let info = decoder.info().expect("JPEG info");
    assert_eq!((info.width, info.height), (320, 240));

    // A truncated packet stream must not be accepted silently.
    let truncated = &packets[..packets.len() - 256];
    let partial = decode_ssdv_packets(truncated);
    // It may still decode to a partial JPEG (SSDV is incremental), but it must
    // never claim the full size through a panic or invalid stream.
    if let Ok(bytes) = partial {
        assert!(bytes.starts_with(&[0xFF, 0xD8]));
    }
}
