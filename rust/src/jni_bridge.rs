//! JNI surface for `dev.dariondong.sstvpoem.core.SstvNative`.
//!
//! Every method is a static native on the Kotlin `object SstvNative`, so the
//! JNI signature is `(JNIEnv, JClass, ...)`. Symbols are named exactly
//! `Java_dev_dariondong_sstvpoem_core_SstvNative_<method>`.
//!
//! No panic may cross the FFI boundary: each entry point wraps its body in
//! `catch_unwind` and returns the documented failure value (`0`, `-1`, `-2`,
//! an error status JSON, or an all-zero encoderInfo JSON). Handles are
//! registry ids, so a concurrent `destroy` can never invalidate a call that
//! is already in flight.

use std::panic::{catch_unwind, AssertUnwindSafe};

use jni::objects::{JByteArray, JClass, JIntArray, JShortArray, JString};
use jni::sys::{jbyteArray, jint, jlong, jstring};
use jni::JNIEnv;

use crate::encoder::{Encoder, EncoderHandle};
use crate::mode::transmit_mode_from_id;
use crate::receiver::{error_status_json, ImageCopy, Receiver};
use crate::registry::{self, ReceiverHandle};
use crate::ssdv::{decode_ssdv_packets, encode_ssdv_jpeg, SsdvReceiver};

/// Run `body`, turning any panic into `default`. Nothing unwinds into the JVM.
fn catch_or<T>(default: T, body: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(body)).unwrap_or(default)
}

fn new_jstring(env: &mut JNIEnv<'_>, value: &str) -> jstring {
    match env.new_string(value) {
        Ok(string) => string.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

// ---------------------------------------------------------------------------
// Receiver
// ---------------------------------------------------------------------------

/// `createReceiver(sampleRate: Int, modeId: Int): Long` — receiver handle, or
/// 0 if the sample rate/mode is invalid or the decoder thread cannot start.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_createReceiver<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
    sample_rate: jint,
    mode_id: jint,
) -> jlong {
    catch_or(0, || {
        let Ok(rate) = u32::try_from(sample_rate) else {
            return 0;
        };
        if mode_id == 21 {
            return match SsdvReceiver::new(rate) {
                Ok(receiver) => registry::insert_ssdv(receiver),
                Err(_) => 0,
            };
        }
        match Receiver::new(rate, mode_id) {
            Ok(receiver) => registry::insert_receiver(receiver),
            Err(_) => 0,
        }
    })
}

/// `destroyReceiver(handle: Long)` — stops the decoder thread and releases
/// the handle. Unknown handles and repeated calls are no-ops.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_destroyReceiver<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    catch_or((), || {
        if let Some(receiver) = registry::remove_receiver(handle) {
            receiver.shutdown();
        }
    });
}

/// `setMode(handle: Long, modeId: Int)` — 0 = Auto, 1..=20 manual. Clears the
/// image and queued audio and restarts the decoder; keeps listening.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_setMode<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    mode_id: jint,
) {
    catch_or((), || {
        match registry::get_receiver(handle) {
            Some(ReceiverHandle::Sstv(receiver)) => {
                let _ = receiver.set_mode(mode_id);
            }
            Some(ReceiverHandle::Ssdv(_)) => {
                // The Kotlin controller never switches between the analog and
                // digital families while a session is live; the SSDV mode has
                // no sub-modes to switch to.
            }
            None => {}
        }
    });
}

/// `finish(handle: Long)` — end-of-file/end-of-demo hook. For SSDV it flushes
/// the soundmodem and finalises the current image as a partial result when no
/// EOI packet arrived; for analog SSTV it is a no-op.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_finish<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    catch_or((), || {
        if let Some(ReceiverHandle::Ssdv(receiver)) = registry::get_receiver(handle) {
            receiver.finish();
        }
    });
}

/// `feed(handle: Long, samples: ShortArray, count: Int)` — mono i16 PCM.
/// `count` is clamped to the array length; values <= 0 are ignored.
#[no_mangle]
#[allow(unused_mut)]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_feed<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    samples: JShortArray<'local>,
    count: jint,
) {
    catch_or((), || {
        if count <= 0 {
            return;
        }
        let Some(receiver) = registry::get_receiver(handle) else {
            return;
        };
        let array_len = match env.get_array_length(&samples) {
            Ok(len) if len > 0 => len,
            _ => return,
        };
        let take = count.min(array_len) as usize;
        if take == 0 {
            return;
        }
        let mut buffer = vec![0i16; take];
        if env
            .get_short_array_region(&samples, 0, &mut buffer)
            .is_err()
        {
            return;
        }
        match &receiver {
            ReceiverHandle::Sstv(receiver) => receiver.feed(&buffer),
            ReceiverHandle::Ssdv(receiver) => receiver.feed(&buffer),
        }
    });
}

/// `status(handle: Long): String` — status JSON, never null for a live JVM.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_status<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> jstring {
    catch_or(std::ptr::null_mut(), || {
        let json = catch_unwind(AssertUnwindSafe(|| match registry::get_receiver(handle) {
            Some(ReceiverHandle::Sstv(receiver)) => receiver.status_json(),
            Some(ReceiverHandle::Ssdv(receiver)) => receiver.status_json(),
            None => error_status_json("receiver is not available"),
        }))
        .unwrap_or_else(|_| error_status_json("internal error while reading receiver status"));
        new_jstring(&mut env, &json)
    })
}

/// `image(handle: Long, out: IntArray): Long` — fills `out` with ARGB pixels
/// and returns the imageSeq of the snapshot; -1 if no image, -2 if `out` is
/// smaller than width*height.
#[no_mangle]
#[allow(unused_mut)]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_image<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    out: JIntArray<'local>,
) -> jlong {
    catch_or(-1i64, || {
        let Some(receiver) = registry::get_receiver(handle) else {
            return -1;
        };
        let array_len = match env.get_array_length(&out) {
            Ok(len) if len >= 0 => len as usize,
            _ => return -1,
        };
        let mut buffer = vec![0i32; array_len];
        let result = match &receiver {
            ReceiverHandle::Sstv(receiver) => receiver.image(&mut buffer),
            ReceiverHandle::Ssdv(receiver) => receiver.image(&mut buffer),
        };
        match result {
            ImageCopy::None => -1,
            ImageCopy::TooSmall => -2,
            ImageCopy::Copied { seq, width, height } => {
                let needed = width.saturating_mul(height);
                if needed == 0 || needed > buffer.len() {
                    return -2;
                }
                if env
                    .set_int_array_region(&out, 0, &buffer[..needed])
                    .is_err()
                {
                    return -1;
                }
                seq as jlong
            }
        }
    })
}

// ---------------------------------------------------------------------------
// Encoder
// ---------------------------------------------------------------------------

/// `createEncoder(modeId: Int, width: Int, height: Int, argb: IntArray,
/// sampleRate: Int): Long` — encoder handle, or 0 on invalid mode/dimensions/
/// sample rate/pixel buffer.
#[no_mangle]
#[allow(unused_mut)]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_createEncoder<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    mode_id: jint,
    width: jint,
    height: jint,
    argb: JIntArray<'local>,
    sample_rate: jint,
) -> jlong {
    catch_or(0, || {
        let Ok(rate) = u32::try_from(sample_rate) else {
            return 0;
        };
        let Some(mode) = transmit_mode_from_id(mode_id) else {
            return 0;
        };
        if width <= 0 || height <= 0 {
            return 0;
        }
        if width as u32 != mode.image_width() || height as u32 != mode.image_height() {
            return 0;
        }
        let needed = (width as usize).saturating_mul(height as usize);
        let array_len = match env.get_array_length(&argb) {
            Ok(len) if len >= 0 => len as usize,
            _ => return 0,
        };
        if array_len < needed {
            return 0;
        }
        let mut pixels = vec![0i32; needed];
        if env.get_int_array_region(&argb, 0, &mut pixels).is_err() {
            return 0;
        }
        match EncoderHandle::spawn(mode_id, width, height, pixels, rate) {
            Ok(encoder) => registry::insert_encoder(encoder),
            Err(_) => 0,
        }
    })
}

/// `encoderInfo(handle: Long): String` — `{"modeId":..,"width":..,
/// "height":..,"totalSamples":..,"durationMs":..}`; all zeroes for an unknown
/// handle.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_encoderInfo<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> jstring {
    catch_or(std::ptr::null_mut(), || {
        let json = catch_unwind(AssertUnwindSafe(|| match registry::get_encoder(handle) {
            Some(encoder) => encoder.info_string().to_string(),
            None => Encoder::unavailable_info_json(),
        }))
        .unwrap_or_else(|_| Encoder::unavailable_info_json());
        new_jstring(&mut env, &json)
    })
}

/// `encoderRead(handle: Long, out: ShortArray, maxSamples: Int): Int` —
/// number of PCM samples written; 0 when finished; < 0 on error.
#[no_mangle]
#[allow(unused_mut)]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_encoderRead<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    out: JShortArray<'local>,
    max_samples: jint,
) -> jint {
    catch_or(-1, || {
        let Some(encoder) = registry::get_encoder(handle) else {
            return -1;
        };
        if max_samples <= 0 {
            return 0;
        }
        let array_len = match env.get_array_length(&out) {
            Ok(len) if len > 0 => len,
            _ => return -1,
        };
        let take = max_samples.min(array_len) as usize;
        let mut buffer = vec![0i16; take];
        match encoder.read(&mut buffer) {
            Ok(written) if written > 0 => {
                if env
                    .set_short_array_region(&out, 0, &buffer[..written])
                    .is_err()
                {
                    return -1;
                }
                written as jint
            }
            Ok(_) => 0,
            Err(_) => -1,
        }
    })
}

/// `destroyEncoder(handle: Long)` — releases the encoder. Unknown handles and
/// repeated calls are no-ops.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_destroyEncoder<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    catch_or((), || {
        if let Some(encoder) = registry::remove_encoder(handle) {
            encoder.shutdown();
        }
    });
}

// ---------------------------------------------------------------------------
// SSDV image/packet encoding (normal 256-byte SSDV packets)
// ---------------------------------------------------------------------------

/// `encodeSsdvJpeg(jpeg: ByteArray, callsign: String, imageId: Int, quality: Int):
/// ByteArray?` — standard SSDV packets. Null on invalid input or encoder error.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_encodeSsdvJpeg<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    jpeg: JByteArray<'local>,
    callsign: JString<'local>,
    image_id: jint,
    quality: jint,
) -> jbyteArray {
    catch_or(std::ptr::null_mut(), || {
        let jpeg = match env.convert_byte_array(&jpeg) {
            Ok(bytes) => bytes,
            Err(_) => return std::ptr::null_mut(),
        };
        let callsign: String = match env.get_string(&callsign) {
            Ok(value) => value.into(),
            Err(_) => return std::ptr::null_mut(),
        };
        let image_id = image_id.clamp(0, 255) as u8;
        let quality = quality.clamp(0, 7) as u8;
        match encode_ssdv_jpeg(&jpeg, &callsign, image_id, quality) {
            Ok(packets) => match env.byte_array_from_slice(&packets) {
                Ok(array) => array.into_raw(),
                Err(_) => std::ptr::null_mut(),
            },
            Err(_) => std::ptr::null_mut(),
        }
    })
}

/// `decodeSsdvPackets(packets: ByteArray): ByteArray?` — decode a standard
/// 256-byte SSDV packet stream into its embedded baseline JPEG.
#[no_mangle]
pub extern "system" fn Java_dev_dariondong_sstvpoem_core_SstvNative_decodeSsdvPackets<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    packets: JByteArray<'local>,
) -> jbyteArray {
    catch_or(std::ptr::null_mut(), || {
        let packets = match env.convert_byte_array(&packets) {
            Ok(bytes) => bytes,
            Err(_) => return std::ptr::null_mut(),
        };
        match decode_ssdv_packets(&packets) {
            Ok(jpeg) => match env.byte_array_from_slice(&jpeg) {
                Ok(array) => array.into_raw(),
                Err(_) => std::ptr::null_mut(),
            },
            Err(_) => std::ptr::null_mut(),
        }
    })
}
