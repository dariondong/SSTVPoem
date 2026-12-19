//! Experimental receive-only SSDV mode for ASRTU-1 (AO-123).
//!
//! Input contract: 48 kHz mono int16 audio with the 9k6 BPSK signal on a
//! 12 kHz IF, exactly like the HIT/OpenHoshimi soundmodem. The C code vendored
//! under `vendor/openhoshimi_soundmodem` performs the BPSK demodulation,
//! differential Viterbi decoding and CCSDS/RS deframing. This module turns the
//! resulting 223-byte CCSDS frames into image updates via the vendored DSLWP
//! SSDV decoder.
//!
//! The public behaviour mirrors `Receiver` enough for the existing JNI/UI
//! pipeline: `status_json`, `image` and `ImageCopy`. It is intentionally
//! conservative: only packets that pass the SSDV CRC are used. Images with
//! missing packets still decode to a JPEG with grey blocks; a file/demo end
//! finalises the last image as incomplete.

use std::collections::BTreeMap;
use std::ffi::{c_void, CString};
use std::io::Cursor;
use std::sync::Mutex;

use crate::receiver::ImageCopy;

const SAMPLE_RATE: u32 = 48_000;
const FRAME_LEN: usize = 223;
const PACKET_LEN: usize = 218;
const CCSDS_HEADER_LEN: usize = 5;
const JPEG_BUFFER_LEN: usize = 8 * 1024 * 1024;

extern "C" {
    fn sm_decoder_new() -> *mut c_void;
    fn sm_decoder_free(dec: *mut c_void);
    fn sm_decoder_feed(dec: *mut c_void, samples: *const i16, n: usize);
    fn sm_decoder_flush(dec: *mut c_void);
    fn sm_decoder_poll(dec: *mut c_void, out: *mut u8, corrected: *mut i32) -> i32;

    fn sitv_ssdv_is_packet(packet: *const u8, errors: *mut i32) -> i32;
    fn sitv_ssdv_header(
        packet: *const u8,
        image_id: *mut i32,
        packet_id: *mut i32,
        width: *mut i32,
        height: *mut i32,
        quality: *mut i32,
        eoi: *mut i32,
        mcu_count: *mut u32,
    );
    fn sitv_ssdv_decode_packets(
        packets: *const u8,
        count: i32,
        out: *mut u8,
        out_cap: usize,
        out_len: *mut usize,
    ) -> i32;
    fn sitv_ssdv_encode_jpeg(
        jpeg: *const u8,
        jpeg_len: usize,
        callsign: *const std::os::raw::c_char,
        image_id: i32,
        quality: i32,
        packets: *mut u8,
        out_cap: usize,
        packets_len: *mut usize,
        packet_count: *mut i32,
    ) -> i32;
    fn sitv_ssdv_decode_normal(
        packets: *const u8,
        count: i32,
        out: *mut u8,
        out_cap: usize,
        out_len: *mut usize,
    ) -> i32;
}

/// Encode a baseline JPEG into standard 256-byte SSDV packets (normal mode).
/// Returns the packet stream (a multiple of 256 bytes).
pub fn encode_ssdv_jpeg(
    jpeg: &[u8],
    callsign: &str,
    image_id: u8,
    quality: u8,
) -> Result<Vec<u8>, String> {
    if jpeg.is_empty() {
        return Err(String::from("empty JPEG"));
    }
    let call = CString::new(callsign).map_err(|_| String::from("invalid callsign"))?;
    let mut length = 0usize;
    let mut count = 0i32;
    // First pass: ask the C encoder for the exact packet-stream size.
    let rc = unsafe {
        sitv_ssdv_encode_jpeg(
            jpeg.as_ptr(),
            jpeg.len(),
            call.as_ptr(),
            i32::from(image_id),
            i32::from(quality),
            std::ptr::null_mut(),
            0,
            &mut length,
            &mut count,
        )
    };
    if rc != 0 || length == 0 {
        return Err(format!("SSDV encode failed ({rc})"));
    }
    let mut packets = vec![0u8; length];
    let mut written = 0usize;
    let rc = unsafe {
        sitv_ssdv_encode_jpeg(
            jpeg.as_ptr(),
            jpeg.len(),
            call.as_ptr(),
            i32::from(image_id),
            i32::from(quality),
            packets.as_mut_ptr(),
            packets.len(),
            &mut written,
            if count > 0 {
                &mut count
            } else {
                std::ptr::null_mut()
            },
        )
    };
    if rc != 0 || written != length {
        return Err(format!("SSDV encode copy failed ({rc})"));
    }
    Ok(packets)
}

/// Decode a standard 256-byte SSDV packet stream into the embedded baseline
/// JPEG. Used by tests and by the packet-file import path.
pub fn decode_ssdv_packets(packets: &[u8]) -> Result<Vec<u8>, String> {
    if packets.is_empty() || !packets.len().is_multiple_of(256) {
        return Err(String::from("not a 256-byte SSDV packet stream"));
    }
    let count = (packets.len() / 256) as i32;
    let mut out = vec![0u8; 16 * 1024 * 1024];
    let mut out_len = 0usize;
    let rc = unsafe {
        sitv_ssdv_decode_normal(
            packets.as_ptr(),
            count,
            out.as_mut_ptr(),
            out.len(),
            &mut out_len,
        )
    };
    if rc != 0 || out_len == 0 {
        return Err(format!("SSDV decode failed ({rc})"));
    }
    out.truncate(out_len);
    Ok(out)
}

#[derive(Clone, Copy, PartialEq, Eq)]
struct Session {
    image_id: i32,
    width: i32,
    height: i32,
    quality: i32,
}

struct Inner {
    decoder: *mut c_void,
    /// Packets of the image currently being received, ordered by packet id.
    packets: BTreeMap<u16, [u8; PACKET_LEN]>,
    session: Option<Session>,
    eoi_seen: bool,
    completed_for_session: bool,
    /// Current decoded image (ARGB) and its metadata. Kept until a newer image
    /// decodes, so the UI never tears mid-update.
    argb: Vec<i32>,
    jpeg: Vec<u8>,
    width: usize,
    height: usize,
    image_seq: u64,
    completed_seq: u64,
    last_complete: bool,
    phase: &'static str,
    samples_fed: u64,
    level_db: f64,
    peak_db: f64,
    decode_buffer: Vec<u8>,
    stopped: bool,
}

impl Inner {
    fn drain_frames(&mut self) {
        let mut frame = [0u8; FRAME_LEN];
        let mut corrected = 0i32;
        loop {
            let ok = unsafe { sm_decoder_poll(self.decoder, frame.as_mut_ptr(), &mut corrected) };
            if ok == 0 {
                break;
            }
            self.process_frame(&frame);
        }
    }

    fn process_frame(&mut self, frame: &[u8; FRAME_LEN]) {
        let header = u16::from_be_bytes([frame[0], frame[1]]);
        let virtual_channel = (header >> 1) & 0x07;
        if virtual_channel != 1 {
            return;
        }
        let packet: [u8; PACKET_LEN] = match frame[CCSDS_HEADER_LEN..].try_into() {
            Ok(packet) => packet,
            Err(_) => return,
        };
        let mut errors = 0i32;
        if unsafe { sitv_ssdv_is_packet(packet.as_ptr(), &mut errors) } == 0 {
            return;
        }
        let mut image_id = 0i32;
        let mut packet_id = 0i32;
        let mut width = 0i32;
        let mut height = 0i32;
        let mut quality = 0i32;
        let mut eoi = 0i32;
        let mut mcu_count = 0u32;
        unsafe {
            sitv_ssdv_header(
                packet.as_ptr(),
                &mut image_id,
                &mut packet_id,
                &mut width,
                &mut height,
                &mut quality,
                &mut eoi,
                &mut mcu_count,
            );
        }
        if width <= 0
            || height <= 0
            || width > 8192
            || height > 8192
            || packet_id < 0
            || packet_id > u16::MAX as i32
            || mcu_count == 0
        {
            return;
        }
        let key = Session {
            image_id,
            width,
            height,
            quality,
        };
        let same_session = self.session == Some(key);
        let starts_new_pass = packet_id == 0 && (self.completed_for_session || self.eoi_seen);
        if !same_session || starts_new_pass {
            self.start_session(key);
        }
        let pid = packet_id as u16;
        if self.packets.insert(pid, packet).is_some() {
            return; // duplicate after repeated pass / retransmission
        }
        if eoi != 0 {
            self.eoi_seen = true;
        }
        let decoded = self.try_decode_current();
        if decoded {
            if self.eoi_seen {
                if !self.completed_for_session {
                    self.phase = "complete";
                    self.last_complete = true;
                    self.completed_seq = self.completed_seq.wrapping_add(1);
                    self.completed_for_session = true;
                }
            } else {
                self.phase = "image";
                self.last_complete = false;
            }
        } else if !self.completed_for_session {
            self.phase = "image";
        }
    }

    fn start_session(&mut self, key: Session) {
        if self.session.is_some() && !self.packets.is_empty() && !self.completed_for_session {
            // Finalise the previous image (typically a partial pass) before
            // replacing the packet set. The UI gets its imageSeq/completedSeq
            // pair and can keep it in the session gallery.
            let _ = self.try_decode_current();
            self.phase = "incomplete";
            self.last_complete = false;
            self.completed_seq = self.completed_seq.wrapping_add(1);
            self.completed_for_session = true;
        }
        self.session = Some(key);
        self.packets.clear();
        self.eoi_seen = false;
        self.completed_for_session = false;
    }

    fn try_decode_current(&mut self) -> bool {
        if self.packets.is_empty() {
            return false;
        }
        let mut packed = Vec::with_capacity(self.packets.len() * PACKET_LEN);
        for packet in self.packets.values() {
            packed.extend_from_slice(packet);
        }
        let mut out_len = 0usize;
        let rc = unsafe {
            sitv_ssdv_decode_packets(
                packed.as_ptr(),
                self.packets.len() as i32,
                self.decode_buffer.as_mut_ptr(),
                self.decode_buffer.len(),
                &mut out_len,
            )
        };
        if rc != 0 || out_len == 0 || out_len > self.decode_buffer.len() {
            return false;
        }
        let jpeg = self.decode_buffer[..out_len].to_vec();
        let Some((w, h, argb)) = decode_jpeg_argb(&jpeg) else {
            return false;
        };
        let changed = self.jpeg != jpeg;
        self.jpeg = jpeg;
        self.argb = argb;
        self.width = w;
        self.height = h;
        if changed {
            self.image_seq = self.image_seq.wrapping_add(1);
        }
        true
    }

    fn finish(&mut self) {
        if self.decoder.is_null() {
            return;
        }
        unsafe { sm_decoder_flush(self.decoder) };
        self.drain_frames();
        if !self.packets.is_empty() && !self.completed_for_session {
            let decoded = self.try_decode_current();
            if decoded {
                self.phase = "incomplete";
                self.last_complete = false;
                self.completed_seq = self.completed_seq.wrapping_add(1);
                self.completed_for_session = true;
            }
        } else if self.eoi_seen && self.completed_for_session {
            self.phase = "complete";
        }
    }

    fn status_json(&self) -> String {
        let progress = if self.argb.is_empty() { 0.0 } else { 1.0 };
        let elapsed_ms = self.samples_fed * 1000 / u64::from(SAMPLE_RATE);
        serde_json::json!({
            "phase": self.phase,
            "auto": false,
            "modeId": 21,
            "modeName": "SSDV",
            "progress": progress,
            "rows": 0,
            "totalRows": 0,
            "width": self.width,
            "height": self.height,
            "imageSeq": self.image_seq,
            "completedSeq": self.completed_seq,
            "lastComplete": self.last_complete,
            "elapsedMs": elapsed_ms,
            "levelDb": self.level_db,
            "peakDb": self.peak_db,
            "snrDb": 0.0,
            "spectrum": [],
            "waveform": [],
            "error": "",
        })
        .to_string()
    }
}

fn decode_jpeg_argb(jpeg: &[u8]) -> Option<(usize, usize, Vec<i32>)> {
    let mut decoder = jpeg_decoder::Decoder::new(Cursor::new(jpeg));
    let pixels = decoder.decode().ok()?;
    let info = decoder.info()?;
    let width = info.width as usize;
    let height = info.height as usize;
    let count = width.checked_mul(height)?;
    let mut argb = Vec::with_capacity(count);
    match info.pixel_format {
        jpeg_decoder::PixelFormat::L8 => {
            if pixels.len() < count {
                return None;
            }
            for &l in &pixels[..count] {
                argb.push(
                    0xFF00_0000u32 as i32
                        | (i32::from(l) << 16)
                        | (i32::from(l) << 8)
                        | i32::from(l),
                );
            }
        }
        jpeg_decoder::PixelFormat::RGB24 => {
            if pixels.len() < count * 3 {
                return None;
            }
            for rgb in pixels[..count * 3].as_chunks::<3>().0 {
                argb.push(
                    0xFF00_0000u32 as i32
                        | (i32::from(rgb[0]) << 16)
                        | (i32::from(rgb[1]) << 8)
                        | i32::from(rgb[2]),
                );
            }
        }
        _ => return None,
    }
    Some((width, height, argb))
}

/// A receive-only SSDV decoder for 48 kHz audio with the BPSK signal at a
/// 12 kHz IF. Cheap to share behind an `Arc`; every method is synchronised.
pub struct SsdvReceiver {
    inner: Mutex<Inner>,
}

// The raw `sm_decoder` pointer is only ever touched while the mutex is held,
// and its C API has no thread-local state.
unsafe impl Send for Inner {}
unsafe impl Send for SsdvReceiver {}

impl SsdvReceiver {
    pub fn new(sample_rate: u32) -> Result<Self, String> {
        if sample_rate != SAMPLE_RATE {
            return Err(format!(
                "SSDV requires 48000 Hz audio with the BPSK signal at a 12 kHz IF (got {sample_rate} Hz)"
            ));
        }
        let decoder = unsafe { sm_decoder_new() };
        if decoder.is_null() {
            return Err(String::from("cannot allocate SSDV soundmodem"));
        }
        Ok(Self {
            inner: Mutex::new(Inner {
                decoder,
                packets: BTreeMap::new(),
                session: None,
                eoi_seen: false,
                completed_for_session: false,
                argb: Vec::new(),
                jpeg: Vec::new(),
                width: 0,
                height: 0,
                image_seq: 0,
                completed_seq: 0,
                last_complete: false,
                phase: "idle",
                samples_fed: 0,
                level_db: -120.0,
                peak_db: -120.0,
                decode_buffer: vec![0u8; JPEG_BUFFER_LEN],
                stopped: false,
            }),
        })
    }

    pub fn feed(&self, samples: &[i16]) {
        if samples.is_empty() {
            return;
        }
        let mut inner = lock(&self.inner);
        if inner.stopped || inner.decoder.is_null() {
            return;
        }
        let mut sum = 0f64;
        let mut peak = 0f64;
        for &sample in samples {
            let value = f64::from(sample) / 32768.0;
            sum += value * value;
            let abs = value.abs();
            if abs > peak {
                peak = abs;
            }
        }
        let rms = (sum / samples.len() as f64).sqrt();
        inner.level_db = if rms > 0.0 {
            (20.0 * rms.log10()).max(-120.0)
        } else {
            -120.0
        };
        inner.peak_db = if peak > 0.0 {
            (20.0 * peak.log10()).max(-120.0)
        } else {
            -120.0
        };
        inner.samples_fed = inner.samples_fed.saturating_add(samples.len() as u64);
        unsafe { sm_decoder_feed(inner.decoder, samples.as_ptr(), samples.len()) };
        inner.drain_frames();
    }

    /// Flush the last audio block and finalise the current image. Called at
    /// end-of-file / end-of-demo so a pass without an EOI packet still becomes
    /// a completed (PARTIAL) image instead of disappearing with the handle.
    pub fn finish(&self) {
        let mut inner = lock(&self.inner);
        if inner.stopped {
            return;
        }
        inner.finish();
    }

    pub fn status_json(&self) -> String {
        let inner = lock(&self.inner);
        inner.status_json()
    }

    pub fn image(&self, out: &mut [i32]) -> ImageCopy {
        let inner = lock(&self.inner);
        let needed = inner.width.saturating_mul(inner.height);
        if inner.argb.is_empty() || needed == 0 {
            return ImageCopy::None;
        }
        if out.len() < needed {
            return ImageCopy::TooSmall;
        }
        out[..needed].copy_from_slice(&inner.argb[..needed]);
        ImageCopy::Copied {
            seq: inner.image_seq,
            width: inner.width,
            height: inner.height,
        }
    }

    pub fn shutdown(&self) {
        let mut inner = lock(&self.inner);
        if inner.stopped {
            return;
        }
        inner.stopped = true;
        if !inner.decoder.is_null() {
            let decoder = inner.decoder;
            inner.decoder = std::ptr::null_mut();
            unsafe { sm_decoder_free(decoder) };
        }
    }
}

impl Drop for SsdvReceiver {
    fn drop(&mut self) {
        self.shutdown();
    }
}

fn lock(inner: &Mutex<Inner>) -> std::sync::MutexGuard<'_, Inner> {
    inner
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}
