# SITV Poem — Architecture & Shared Contract

This file is the contract between the Rust core, the Android infrastructure and the Compose UI. Keep code and this document in sync; if a contract field has to change, tell the Lead before changing it.

## What the app is

SITV Poem is an Android **receiver and encoder** for analog slow-scan television (SSTV). The Rust core decodes standard SSTV audio into images using VIS headers and per-mode sync/timing, and encodes images into standard SSTV audio (for playback into a radio's microphone input, or WAV export). The app does **not** transmit RF; the radio does.

- UI language: Chinese, with small English technical labels.
- Design: Swiss International Style, white paper + ink + signal red. See `docs/DESIGN.md`.
- Target: Android 10+ (minSdk 29), compile/target SDK 35, arm64-v8a + armeabi-v7a + x86_64.

## Repository layout

```
docs/                         design + this contract
rust/                         Rust DSP core (crate sstvpoem-core, cdylib + rlib)
android/                      Gradle project (single :app module)
  app/src/main/java/dev/dariondong/sstvpoem/
    MainActivity.kt           Lead
    SstvPoemApp.kt            android-core
    core/                     android-core (JNI bridge, controllers, service, store, audio, export)
    ui/                       Lead (+ UI teammate later)
  app/src/main/assets/        demo_robot36.wav, test_card.png (Lead/DSP)
  app/src/main/res/           scaffold + resources
.github/workflows/            CI & release
tools/                        demo/test-card generation scripts
```

**Do not run git commits or pushes from teammates.** The Lead commits and pushes. Work in the shared working tree; keep your writes inside your scope. Don't edit files owned by another member without messaging first.

## Rust core

- Crate: `sstvpoem-core`, lib name `sstvpoem_core`, crate types `cdylib`, `rlib`. JNI functions are exported from this cdylib; Android loads `libsstvpoem_core.so`.
- Decoding/encoding DSP uses the MIT-licensed `sstv` crate `0.1.2` (streaming `Decoder`/`Events`, `Encoder` + `Synthesizer`), vendored at `rust/vendor/sstv` with a small weak-VIS/boundary patch (`README-SITVPOEM.md` there): valid-VIS boundary plus a manual-mode soft preamble cut when the VIS code/parity bits are unreadable. It implements the Dayton/N7CXI mode timings and VIS detection, plus Martin M3/M4 (KB4YZ / slowrx timings and VIS 36/32), and is tested against off-air ISS recordings and synthetic M3/M4 round trips. Add value around it: threads, buffers, telemetry, spectrum, streaming JNI, tests.
- Rust deps: `jni` 0.21, `rustfft` 6, `serde_json`, `jpeg-decoder` 0.3 (SSDV JPEG to ARGB), std. Build dep: `cc`.
- C deps (GPL-3.0-or-later, compiled by `rust/build.rs` into the native library): OpenHoshimi soundmodem (9k6 BPSK + Viterbi + CCSDS/RS) and DSLWP SSDV (CRC/RS/JPEG). See THIRD_PARTY_NOTICES and the vendor README/LICENSE files.
- No panics may cross FFI. Use `catch_unwind`; return 0 / -1 / error JSON.
- Sample format: **mono i16 PCM**, nominal 48 000 Hz. Decoder supports 44.1 kHz fallback (pass sample rate to create).
- Mode ids (`0..=20`), same order as `sstv::Mode::ALL`; id **21** is the receive-only digital SSDV mode:

| id | name | VIS (7-bit) | W×H | sec | family |
|---|---|---|---|---|---|
| 0 | Auto detect | — | — | — | auto |
| 1 | Scottie S1 | 60 | 320×256 | 111 | Scottie |
| 2 | Scottie S2 | 56 | 320×256 | 73 | Scottie |
| 3 | Scottie DX | 76 | 320×256 | 271 | Scottie |
| 4 | Martin M1 | 44 | 320×256 | 116 | Martin |
| 5 | Martin M2 | 40 | 320×256 | 60 | Martin |
| 6 | Robot 36 | 8 | 320×240 | 38 | Robot |
| 7 | Robot 72 | 12 | 320×240 | 74 | Robot |
| 8 | Wrasse SC2-180 | 55 | 320×256 | 184 | Wrasse |
| 9 | Pasokon P3 | 113 | 640×496 | 205 | Pasokon |
| 10 | Pasokon P5 | 114 | 640×496 | 306 | Pasokon |
| 11 | Pasokon P7 | 115 | 640×496 | 408 | Pasokon |
| 12 | PD-50 | 93 | 320×256 | 51 | PD |
| 13 | PD-90 | 99 | 320×256 | 92 | PD |
| 14 | PD-120 | 95 | 640×496 | 128 | PD |
| 15 | PD-160 | 98 | 512×400 | 163 | PD |
| 16 | PD-180 | 96 | 640×496 | 189 | PD |
| 17 | PD-240 | 97 | 640×496 | 250 | PD |
| 18 | PD-290 | 94 | 800×616 | 290 | PD |
| 19 | Martin M3 | 36 | 320×128 | 59 | Martin (extension) |
| 20 | Martin M4 | 32 | 320×128 | 31 | Martin (extension) |
| 21 | SSDV · ASRTU-1 | — | 9k6 BPSK/CCSDS | — | Digital (receive only) |

(Durations are real encoder airtimes in seconds at 48 kHz, including the VIS/leader header (measured with `cargo run --example mode_durations`; Robot 36 is 37.71 s total). `encoderInfo.totalSamples` is the exact TX length; UI progress during TX must use it. Mode ids 1..20 (analog) must map 1:1 to this table on both sides of the JNI boundary; 21 is handled by the SSDV receiver, not by `sstv`. M3/M4 are appended after the 18 Dayton modes so existing ids stay stable. `ModeCatalog` on Android is the UI source of truth; Rust maps ids internally.)

### JNI bridge

Kotlin object `dev.dariondong.sstvpoem.core.SstvNative` loads `sstvpoem_core`. Native symbols must be named `Java_dev_dariondong_sstvpoem_core_SstvNative_<method>`.

```kotlin
// Receiver
external fun createReceiver(sampleRate: Int, modeId: Int): Long          // 0 on failure
external fun destroyReceiver(handle: Long)
external fun setMode(handle: Long, modeId: Int)                          // restarts decode, keeps listening
external fun feed(handle: Long, samples: ShortArray, count: Int)
external fun status(handle: Long): String                                // JSON, never null
external fun image(handle: Long, out: IntArray): Long                    // fill ARGB; returns imageSeq, -1 none, -2 out too small

// Encoder
external fun createEncoder(modeId: Int, width: Int, height: Int, argb: IntArray, sampleRate: Int): Long // 0 on failure
external fun encoderInfo(handle: Long): String                           // {"modeId":..,"width":..,"height":..,"totalSamples":..,"durationMs":..}
external fun encoderRead(handle: Long, out: ShortArray, maxSamples: Int): Int // samples written; 0 = done; <0 error
external fun destroyEncoder(handle: Long)
```

All calls are made from background threads except possibly lifecycle destroy; each is internally synchronized/thread-safe. `feed` is called at ~50 Hz with 20 ms chunks from the capture thread. `status`/`image` are polled ~20 Hz from the controller poller. The decoder thread is decoupled through a ring/deque with a condition variable; a blocking pull iterator feeding `sstv::Decoder` is a good fit. `setMode` bumps a generation, drops queued samples, cleared image, and restarts decoder; `nativeCreate` starts in `modeId` (0 = Auto/VIS). 

**`status` JSON** (all fields always present; telemetry values valid before first feed):

```json
{
  "phase": "idle",            // "idle" | "image" | "complete" | "incomplete" | "error"
  "auto": true,
  "modeId": 0,                // detected/selected mode; 0 while auto has no image yet
  "modeName": "",             // e.g. "Martin M1"; empty when unknown
  "progress": 0.0,            // 0..1
  "rows": 0,
  "totalRows": 0,
  "width": 0,
  "height": 0,
  "imageSeq": 0,              // increments on ImageStart, every Row, and ImageEnd
  "completedSeq": 0,          // increments on ImageEnd (complete or not)
  "lastComplete": false,
  "elapsedMs": 0,             // audio time since this image's start; keeps counting while images arrive
  "levelDb": -120.0,          // input RMS dBFS, smoothed
  "peakDb": -120.0,           // recent peak dBFS
  "snrDb": 0.0,               // smoothed (level - adaptive noise floor), >= 0
  "spectrum": [0.0, ...],     // exactly 128 values, 0..1, 600..2800 Hz linear, 0=noise floor, 1=strong
  "waveform": [0.0, ...],     // 96 values, -1..1, newest ~20 ms for the idle scope
  "error": ""                 // human-readable error, empty if none
}
```

Semantics:
- On `ImageStart`: phase=`image`, width/height from event, modeId/name set, clear image to opaque white (`0xFFFFFFFF`), rows=0, progress=0, elapsedMs=0, imageSeq++.
- On `Row`: blit row at `row.index()`; rows++; progress = rows / height clamped; imageSeq++.
- On `ImageEnd { complete }`: phase=`complete` or `incomplete`; `lastComplete=complete`; `progress` = 1 for complete, current for incomplete; `completedSeq++`; `imageSeq++`. The image remains readable until the next ImageStart, `setMode`, or receiver destroy. Keep listening for a new VIS after completion.
- **Continuous-image boundary (vendored sstv patch)**: before each scanline the decoder checks a bounded VIS lookahead. When a valid VIS preamble starts before the current image's expected end (using the active layout's row durations), the current image ends as `ImageEnd { complete: false }` and state returns to Searching; `search()` keeps the already-demodulated lookahead (`FrequencyStream::reorigin`) so the new VIS can immediately start the next image. This prevents a truncated or midstream/headerless-acquired image from consuming the next image's VOX/VIS as rows. Auto mode from mid-image still waits for the next VIS (no mode information for the partial first image); manual mode can acquire the partial first image and cuts it at the next VIS. In manual mode the decoder additionally accepts a **soft preamble**: leader/break/leader plus the 30 ms VIS start bit (two of three centre samples) when the VIS code/parity bits are unreadable; it cuts there and the following search locks the next image by line-sync spacing. Auto mode is unchanged and still requires a valid VIS. Lookahead is limited to one row plus a short preamble window; full VIS validation runs only after a leader/break candidate, so ordinary rows do not wait for long future audio. Tests: `vis_boundary_cuts_a_truncated_image_in_auto_mode`, `manual_midstream_acquisition_is_cut_at_the_next_vis`, `auto_midstream_waits_for_the_next_vis`, `receiver_keeps_both_images_when_a_truncated_image_is_followed_by_another`, `manual_mode_soft_preamble_cuts_when_next_vis_is_unreadable`.
- `image()` returns the current image as ARGB ints (`0xAARRGGBB`), row-major width×height from status. Unreceived rows are white. Kotlin passes an IntArray of width*height. If no image has started, return -1 and don't write.
- `completedSeq` must increment exactly once per ImageEnd. Kotlin uses the transition of `completedSeq` to save the finished image.
- `elapsedMs` is derived from audio sample time; it should not depend on wall-clock sleeps. UI may display it as elapsed.
- Spectrum/waveform/level are computed from raw samples in `feed` (not from decoder events) so they are live when idle. If decoder lags, telemetry must still be current.
- `encoderRead`: returns 0 at end; playback and WAV export both use this. `encoderInfo.totalSamples` is the exact total from the synthesizer if feasible (otherwise derive from timings and say so). Encoder handles may be used by one playback/export thread; destroy must be safe after a stopped playback.
- `createEncoder` inputs: `argb` is width*height row-major opaque/near-opaque ARGB; ignore alpha. width/height must equal the mode's dimensions (1..20 analog); reject 0/invalid/SSDV mode. 
- Unit tests (host): encoder→receiver end-to-end for Robot 36 (Auto) and PD-120 (Auto, at least one high-res) with image similarity; manual mode acquisition; encoder header/VIS; telemetry fields present; no panic on invalid inputs. Use `sstv`'s own decode for extra interop tests if useful.

## Demo signal and test card

- `android/app/src/main/assets/demo_robot36.wav`: 48 kHz mono 16-bit WAV, Robot 36, generated from the bundled test card. The Android demo source streams its PCM at **2× real time**, without microphone permission. It uses the same receiver path. (Asset generation is Lead/DSP; backend only reads it.)
- `android/app/src/main/assets/test_card.png`: Swiss test card (white, black masthead, red mark, callsign `CQ CQ DE SITVPOEM`), 320×240 or larger. Used as the encoder's default test image.
- If the demo asset is missing, the demo action surfaces a normal error in state; it must not crash.

## Android: package and shared types

Package `dev.dariondong.sstvpoem`. Public contract (android-core provides; UI consumes):

```kotlin
// core/ModeCatalog.kt
data class SstvMode(val id: Int, val name: String, val visCode: Int, val width: Int, val height: Int,
                    val seconds: Int, val family: String, val blurb: String, val featured: Boolean)
object ModeCatalog {
    val auto: SstvMode                  // id 0, name "Auto"
    val all: List<SstvMode>             // 18 modes, order of the table
    val featured: List<SstvMode>
    fun byId(id: Int): SstvMode?
    fun name(id: Int): String           // "Auto" / "Martin M1" / fallback
}

// core/Models.kt
enum class RxPhase { IDLE, IMAGE, COMPLETE, INCOMPLETE }
data class ReceivedFrame(val seq: Long, val width: Int, val height: Int, val argb: IntArray)
data class ReceiverState(
    val listening: Boolean = false,
    val demo: Boolean = false,
    val replay: Boolean = false,   // 2× playback of a saved recording; demo is true too
    val fast: Boolean = false,     // full-speed decode of a WAV; source FILE, demo is true too
    val phase: RxPhase = RxPhase.IDLE,
    val auto: Boolean = true,
    val modeId: Int = 0,
    val modeName: String? = null,
    val progress: Float = 0f,
    val rows: Int = 0, val totalRows: Int = 0,
    val width: Int = 0, val height: Int = 0,
    val completedSeq: Long = 0,
    val lastComplete: Boolean = false,
    val levelDb: Float = -120f,
    val snrDb: Float = 0f,
    val elapsedMs: Long = 0,
    val error: String? = null,
    val spectrum: FloatArray = FloatArray(0), // 128 bins, 0..1, 600..2800 Hz
    val waveform: FloatArray = FloatArray(0), // 96 points, -1..1, newest ~20 ms
)
data class TxState(
    val playing: Boolean = false,
    val modeId: Int = 0,
    val progress: Float = 0f,
    val elapsedMs: Long = 0,
    val totalMs: Long = 0,
    val error: String? = null,
)
data class AppSettings(
    val rxInputDeviceId: Int = 0,       // 0 = system default
    val txOutputDeviceId: Int = 0,      // 0 = system default
    val preferUnprocessed: Boolean = true,
    val autoSave: Boolean = false,     // manual save by default; opt-in auto-save
    val autoRecord: Boolean = true,    // save WAV of sessions that decoded an image
    val keepScreenOn: Boolean = true,
    val haptics: Boolean = true,
)
data class AudioDeviceOption(val id: Int, val name: String, val typeLabel: String)
data class ArchiveItem(
    val id: String, val fileName: String,
    val modeId: Int, val modeName: String,
    val createdAtEpochMs: Long,
    val width: Int, val height: Int,
    val durationMs: Long,
    val complete: Boolean,
    val snrDb: Float,
    val favorite: Boolean,
    val callsign: String,
    val frequencyMhz: String,
    val notes: String,
    val source: String,                 // "RX", "DEMO", "REPLAY" or "FILE"
)
data class RecordingItem(
    val fileName: String, val file: File,
    val createdAtMs: Long, val durationMs: Long, val sizeBytes: Long,
    val sampleRate: Int, val source: String, // "RX" or "DEMO"; replay is not re-recorded
)
```

```kotlin
// core/ReceiverController.kt — only android-core writes native/threads
object ReceiverController {
    val state: StateFlow<ReceiverState>
    val frame: StateFlow<ReceivedFrame?>   // latest image/partial image, null when none
    fun startRx(context: Context, modeId: Int = 0) // starts foreground service; no-op if capture can't start
    fun stopRx(context: Context)                   // stops FGS + capture
    fun startDemo(context: Context)                // 2× demo WAV, no mic, stops RX/TX first
    fun stopDemo(context: Context)                 // stops the active demo OR recording replay
    fun startReplay(context: Context, recording: File, modeId: Int = 0) // 2× saved recording; 0=Auto/VIS, 1..20 fixed mode; source REPLAY, not recorded
    fun startFastDecode(context: Context, audioFile: File, modeId: Int = 0) // full-speed WAV decode; 0=Auto/VIS, 1..20 fixed mode; source FILE, not recorded
    fun setMode(modeId: Int)                       // auto=0 or manual; restarts decoder; persists in state
    internal fun beginRx(modeId: Int)              // called by ReceiverService after startForeground
    internal fun stopCapture()                     // service/stop path
    internal fun haltForTransmit()                 // synchronous-enough stop so TX never overlaps RX
}

// core/TransmitController.kt
object TransmitController {
    val state: StateFlow<TxState>
    fun play(context: Context, modeId: Int, argb: IntArray) // stops demo/RX first; real-time 48k AudioTrack
    fun stop()
    suspend fun exportWav(context: Context, modeId: Int, argb: IntArray): File? // file in cacheDir/exports (share via ExportUtils)
}

// core/ArchiveStore.kt
object ArchiveStore {
    val items: StateFlow<List<ArchiveItem>>
    val storageBytes: StateFlow<Long>
    fun init(context: Context)
    fun saveImage(context: Context, width: Int, height: Int, argb: IntArray, modeId: Int, modeName: String,
                  complete: Boolean, durationMs: Long, snrDb: Float, source: String = "RX"): ArchiveItem?
    fun update(context: Context, item: ArchiveItem)
    fun delete(context: Context, item: ArchiveItem)
    fun clear(context: Context)
    fun file(context: Context, item: ArchiveItem): File
}

// core/SettingsStore.kt
object SettingsStore {
    val settings: StateFlow<AppSettings>
    fun init(context: Context)
    fun setRxInputDevice(context: Context, id: Int)
    fun setTxOutputDevice(context: Context, id: Int)
    fun setPreferUnprocessed(context: Context, enabled: Boolean)
    fun setAutoSave(context: Context, enabled: Boolean)
    fun setAutoRecord(context: Context, enabled: Boolean)
    fun setKeepScreenOn(context: Context, enabled: Boolean)
    fun setHaptics(context: Context, enabled: Boolean)
}

// core/RecordingStore.kt
object RecordingStore {
    val items: StateFlow<List<RecordingItem>>       // finished .wav files, newest first
    fun init(context: Context)                      // drops stale .part files
    fun refresh(context: Context)
    fun delete(context: Context, item: RecordingItem)
    fun clear(context: Context)
    fun newRecorder(context: Context, prefix: String, sampleRate: Int): SessionRecorder?
}
// core/ArchiveStore.kt
object ArchiveStore {
    // existing saveImage/update/delete/clear/file...
    fun saveEdited(context: Context, source: ArchiveItem, width: Int, height: Int, argb: IntArray): ArchiveItem?
    // new item with source "EDIT"; mode/duration/SNR/complete plus callsign/frequency/notes/favourite copied from latest
}

// ui/ImageEditor.kt — unified canvas editor (all tools in one screen)
sealed interface EditLayer { val id: Long; val name: String; val color: CaptionColor }
data class TextLayer(id, name, text, color, size, x, y, plate, rotation = 0f)
data class ArrowLayer(id, name, color, stroke, x1, y1, x2, y2)
data class RectLayer(id, name, color, stroke, x1, y1, x2, y2)
data class StrokeLayer(id, name, color, stroke, points: List<Offset>)
enum class EditorTool { MOVE, ARROW, RECT, BRUSH, ERASE }
data class EditorSnapshot(base: Bitmap, layers: List<EditLayer>)   // undo/redo, MAX_HISTORY = 20
fun renderLayers(source: Bitmap, layers: List<EditLayer>, context: Context): Bitmap
fun bitmapToArgb(bitmap: Bitmap): IntArray
@Composable fun ImageEditorScreen(
    source: Bitmap, applyLabel: String, onCancel, 
    onApply: (rendered: Bitmap, layers: List<EditLayer>, newBase: Bitmap) -> Unit,
    modifier, applySystemInsets,
)
// reused by Archive detail (编辑图像 → 存为新档案) and Encode (编辑图像 → 用于编码)
// ArchiveDetail ignores newBase; Encode stores it in the edit record.

// core/AudioImport.kt
object AudioImport {
    fun importWav(context: Context, uri: Uri): File // SAF copy to cache; validates PCM16 WAV; clears previous imports
}
// core/UpdateManager.kt
object UpdateManager {
    val state: StateFlow<UpdateState>               // Idle/Checking/UpToDate/Available/Downloading/Verifying/Ready/Error
    fun checkForUpdates(context: Context)           // anonymous GitHub releases/latest
    fun downloadUpdate(context: Context)            // ABI-selected APK -> filesDir/updates, SHA-256 required
    fun cancelDownload()
    fun install(context: Context): InstallOutcome   // NEEDS_PERMISSION opens "install unknown apps"
    fun isNewerVersion(latest: String, current: String): Boolean
}

// core/AudioDevices.kt
object AudioDevices {
    fun inputs(context: Context): List<AudioDeviceOption>  // does not include "default"
    fun outputs(context: Context): List<AudioDeviceOption> // does not include "default"
}

// core/ExportUtils.kt
object ExportUtils {
    fun saveImageToGallery(context: Context, item: ArchiveItem): Boolean
    fun saveWavToDownloads(context: Context, file: File): String?
    fun shareImage(context: Context, item: ArchiveItem)
    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String)
}
```

### Behavior

- **RX**: mic AudioRecord (mono PCM16, try 48 kHz then 44.1 kHz fallback), source `UNPROCESSED` when available and `preferUnprocessed` else `MIC`; preferred input device from settings; read 20 ms chunks, `SstvNative.feed`; single receiver handle. A foreground service (`ReceiverService`, type `microphone`) owns the notification and keeps capture alive with the screen off. Controller singleton holds state so the UI can reconnect after recreation. Notification: small icon, "正在守听 SITV", tap opens the app, "停止" action. On stop, fully release AudioRecord/handle. If AudioRecord or a native call fails, state gets an error, capture stops, and the service is stopped (don't leave a zombie notification).
- **Polling**: one background poller (~20 Hz) reads `status`, parses JSON, updates `ReceiverState` (including the live `spectrum`/`waveform` arrays), and when `imageSeq` changes reads `image` and publishes a new `ReceivedFrame`; when `completedSeq` changes and autoSave is on, saves the finished image (complete or not; source `FILE`/`REPLAY`/`DEMO`/`RX`, duration from elapsedMs, snr from status, complete from lastComplete). Telemetry should update even when no image. Do not recreate native handle for mode changes. Avoid blocking the main thread. With the default `autoSave=false`, the receive page's sticky bar calls `ArchiveStore.saveImage` itself (source derived from `state.replay`/`state.demo`); a saved image can be saved again as a copy.
- **Manual save UI**: `ReceiverState.demo` and `.replay` are kept after a playback session ends naturally (so the save bar labels the source correctly); `listening=false`. Starting any new capture/stop resets them. Any non-null frame (phase IMAGE, COMPLETE or INCOMPLETE) shows the sticky save bar above the tab bar: during IMAGE it offers `保存当前` and stores an incomplete snapshot without stopping reception; the saved state is tied to `ReceivedFrame.seq` so new rows make it unsaved again. Final images offer `保存图像` / `再存一份`; with autoSave on, final images show `已自动保存` but can still be copied.
- **Session image gallery**: `ReceiverController.sessionImages` keeps up to 32 `ReceivedImage` snapshots per capture/playback session (mode, complete flag, duration, SNR, source, autoSaved). The poller appends on every `completedSeq` transition regardless of `autoSave`, so moving to the next image does not discard the previous one; the list is cleared only when a new session starts. The Receive page shows `本次接收 N 张` when non-empty and opens `SessionImagesSheet`, where each frame (complete or incomplete) can be saved separately. The live frame remains a separate `ReceivedFrame` flow. The first image omitted by Auto/VIS midstream acquisition is still unavailable; use manual mode for that case.
- **Recording mode inheritance (no archive-wide selector)**: a `RecordingItem` carries `modeId` (0=Auto, 1..20=fixed). `SessionRecorder.close(keep, modeId)` writes a `<recording>.wav.mode` sidecar with the capture session's final `session.modeId`; `RecordingStore.refresh` reads it (missing/invalid = 0), `delete` removes it, and `RecordingStore.setMode` rewrites it. `startFastDecode`/`startReplay` receive the recording's `modeId` through `startPlayback` into `RxSession.initialModeId`, so a recording captured in manual mode is decoded by line sync later without any archive-wide picker. The recordings list shows the mode as metadata, not as a control. The clip sheet shows that mode and a local `更换`: changing it writes the recording's sidecar so later fast/replay follow the same choice, and the clip decode uses it immediately. Imported WAVs have no metadata and follow the current manual RX mode, else Auto. `SettingsStore.decodeModeId` was removed.
- **Recording share**: `res/xml/file_paths.xml` exposes `files/recordings/` in addition to archive/exports/updates. This fixes the silent no-op when sharing a recording (`shareFile` previously swallowed the FileProvider `IllegalArgumentException`).
- **Recording**: when `autoRecord` is true at session start, capture threads write every PCM chunk fed to the decoder to `filesDir/recordings/<rx|dm>_<epoch>_<rate>.wav.part` through `SessionRecorder`. Microphone listening sessions are always finalised and kept even with no image (`closeRecorder(session, alwaysKeep = true)` in the mic finally); demo sessions are kept only when `sawImage`; replay/fast-decode are never recorded. This fixes the earlier bug where microphone `.wav.part` files were written but never closed. On teardown the header sizes are finalised, `.part` is renamed to `.wav`, and `RecordingStore.refresh` runs; failed/empty recordings are deleted. Recording is best-effort and must never break reception. Demo captures record only the source audio (no silence tail); replay adds its own tail.
- **Replay**: `startReplay` stops TX/RX/current playback, creates a native receiver in Auto mode with the recording's sample rate, reads the saved WAV (WavIo handles stereo→mono), feeds at 2× real time plus a silence tail, and reuses the normal poller/auto-save/manual-save path. Replay is not recorded again and marks its image source `REPLAY`. `stopDemo` stops replays/fast decodes too (all have `demo=true`); reuse `stopDemo` from UI for any playback.
- **SSDV receive (mode 21)**: `SstvNative.createReceiver(rate, 21)` creates an `SsdvReceiver` (not an `sstv` receiver). The input contract is strict: 48 kHz mono i16, with the 9k6 BPSK signal on a 12 kHz IF; a 44.1 kHz mic/open or other sample rate returns 0. `feed` runs the vendored OpenHoshimi soundmodem (BPSK demod → differential Viterbi K=7 → CCSDS/ASM → RS(255,223)) and every validated 223-byte CCSDS frame is forwarded to the DSLWP SSDV decoder. Only VC 1 / CRC-valid SSDV packets are used; packets are collected per image, sorted by packet id, and the image is decoded to a JPEG (missing packets become grey blocks) and then to ARGB via `jpeg-decoder`. The status JSON uses the same field names as analog SSTV: `modeId=21`, `modeName="SSDV"`, `auto=false`, `width/height`, `imageSeq`, `completedSeq`, `lastComplete`, `phase` (`idle/image/complete/incomplete`), `progress=1` once an image exists, `elapsedMs` from fed audio, `levelDb/peakDb` from RMS/peak, empty spectrum/waveform arrays. A packet with EOI marks the image `complete` and bumps `completedSeq`; when a new image session starts, an incomplete previous image is finalised as `incomplete`. End-of-file/end-of-demo calls JNI `finish`, which flushes the soundmodem and finalises the current image as `incomplete` if no EOI arrived. `image()` copies ARGB with the same ImageCopy mapping as SSTV. Kotlin `ReceiveController` uses the same poll/fetch/save/gallery path; session mode 21 is persisted in recording sidecars and accepted by replay/fast-decode/clip-decode; the encoder and mode sheet for encoding reject mode 21. Switching between analog and digital families while a session is running stops the session (the handles are different native types, so `setMode` is not called across families). The bundled `assets/demo_ssdv.wav` (100 s SatNOGS excerpt) runs when SSDV is selected and `播放演示信号` is tapped. 
- **SSDV image/packet encoding**: `SstvNative.encodeSsdvJpeg(jpeg, callsign, imageId, quality)` and `decodeSsdvPackets(packets)` call the C bridge `sitv_ssdv_encode_jpeg` / `sitv_ssdv_decode_normal` in `rust/vendor/ssdv_dslwp/sitv_ssdv_bridge.c`. Encoding uses the same vendored SSDV C library (`ssdv_enc_*`, normal 256-byte packet mode with RS(255,223)); a first pass queries the exact packet-stream size, the second writes it. The JPEG input is re-compressed by the SSDV encoder using its standard tables, so the exported JPEG is the decoder's reconstruction from the packets, not the original source file. Output packets are a multiple of 256 bytes and start with `55 66`/`55 67`. This is image/packet encoding only; it does not produce 2-FSK/BPSK audio. The encoder screen calls it from `runSsdvExport` after fitting the current source image to 320×240 or 640×480 and compressing to JPEG; `.ssdv` and the reconstructed `.jpg` are written to `cache/exports` and then `Download/SITVPoem` via MediaStore (`ExportUtils.saveBytesToDownloads`), or shared with `ExportUtils.shareFile`.

- **Encoder presets**: `SettingsStore` persists `encodeModeId`, `encodeUseFit`, `encodePresets` (a JSON array of `{id,name,modeId,useFit,outputDeviceId}`, max 20, mode validated 1..20, device IDs sanitised against current outputs, duplicate names dropped). The encode screen initialises its mode/fit state from settings and writes each pick, so last-used choices survive restarts and tab switches. Presets are saved/loaded/deleted via the `编码预设` bottom sheet; a chip row on the encode screen quick-loads them. Applying a preset sets mode, fit and output device; a preset is highlighted when its fields match the current config. WAV export: `saveWavToDownloads` inserts into MediaStore.Downloads under `Download/SITVPoem` (no storage permission, API 29+), `shareFile` remains the share path.
- **Unified canvas editor**: state is `baseState` (Bitmap) + `layers` (normalised `TextLayer` / `ArrowLayer` / `RectLayer` / `StrokeLayer`) + transient `draft`. Text size/stroke width are fractions of the image short side; text layers carry a `rotation` in degrees around the text block centre. The base preview is drawn in an ink canvas with a view transform (zoom 1..8, pan clamped). Gestures: two fingers always pinch/pan; if the second finger arrives after a one-finger drag began, the drag is cancelled/rolled back and pinch takes over. One-finger MOVE hits handles first (bounding-box corners, arrow endpoints, text rotate handle), then layers (move), then empty space (pan); drawing tools draw with one finger and stay active; tapping the active tool returns to MOVE. Text is added/edited inline above the keyboard (max 90 chars, quick inserts CQ/73/QSL/date, plate), is placed at the visible centre and selected; selected text shows a rotated outline, four corner scale handles and a circular rotate handle. Tools: `选择 / 涂鸦 / 文字 / 箭头 / 方框 / 橡皮 / 裁剪 / 旋转`, colour palette, pre-draw width/colour, selection-specific size/width, plate, edit/delete. Eraser removes whole annotation layers by tap or stroke. Crop uses the full-screen free-crop dialog (`ImageCropDialog`, four corner handles, inside drag, reset); rotate is left/right 90°. Both geometry operations flatten the current annotations into a new base, clear layers, push an `EditorSnapshot`, and keep the history so Undo restores the previous base+layers; an apply with only geometry is allowed. Undo/redo store `EditorSnapshot(base, layers)` (max 20) covering add/delete/move/resize/style/rotation/erase/crop/rotate. Preview is rendered from a ≤1024 px copy (~35 ms debounce); apply renders the full source off the main thread. `EditProjectStore` (filesDir/edit_projects) saves base PNG + layers JSON (including rotation), max 12 documents; the Encode screen auto-saves on apply and can reopen the same base+layers or any record, using the new flattened base after geometry. Archive detail saves a new `EDIT` item via `ArchiveStore.saveEdited`; the original stays. Encode replaces `sourceBitmap` and the saved edit base, so fit/crop and duration math apply. BackHandler cancels composition first, then the editor; `applySystemInsets` is used by the full-screen Archive route.
- **Fast audio decode**: `startFastDecode(context, file)` uses the same playback pipeline but sets `fast=true`, `replay=false` and skips the 2× wall-clock pacing in the main read loop; `SstvNative.feed` back-pressures the producer so no samples are dropped. After the main audio it waits (up to 4 s) for the decoder to reach the last row (or completion) before feeding the silence tail **at the 2× pace**, because native squelch measures raw-input silence: enqueueing 1.8 s of silence while the decoder is behind would close the image as PARTIAL too early. It decodes up to native speed, never records, marks image source `FILE`, and plays no audio. The Receive page's `快速解码音频` (SAF picker `audio/*`) and Archive → Recordings' `选择 WAV`/`快速解码` use it; imported files are copied to `cacheDir/imports/import_*.wav` and validated as PCM16 WAV before use. `AudioImport` rejects unsupported containers (<300 MB, 16-bit PCM, mono/stereo, 8–192 kHz) with a user-visible message. `startReplay` at 2× remains available as `回放 2×` on recording rows.
- **Demo EOF / ImageEnd**: the `sstv` decoder needs audio after the last transmitted line to emit the final rows + `ImageEnd`; the demo source therefore feeds a silence tail (currently 1.8 s) at 2× pace after the WAV ends. Real microphone audio keeps flowing naturally. Host tests feed a 1 s silence tail for the same reason.
- **Images at encode time**: `Images.kt` only fits (`留边`) or center-crops (`裁切`) the source to the mode's native dimensions. Custom framing is gone; use the unified editor's free crop (or rotate) and apply the new base. `makeTargetBitmap(source, width, height, fit)` and `prepareTxImage(source, mode, fit)` are the only path; changing source, test card, mode, preset or saved edit replaces the encode source. `ImageCropDialog` exists only inside the editor, so the editor's crop is always layer-aware.
- **Mode**: `setMode` calls native setMode and updates state; UI persists nothing except runtime. Default on start is Auto (0) unless `startRx` got a mode. On manual mode, VIS is bypassed by the crate's sync acquisition; that's expected. For the demo, `startDemo` uses Auto (VIS) by default; manual setMode still works.
- **RX/TX exclusion**: starting TX stops RX/demo/replay and waits for capture thread release before playing; starting RX/demo/replay stops TX. The UI will also call stop methods defensively. No simultaneous mic capture + audio playback.
- **TX**: AudioTrack 48 kHz mono PCM16, streaming; preferred output device from settings; request audio focus (USAGE_MEDIA / AUDIOFOCUS_GAIN) and abandon after. Encoder is created from ARGB pixels already at target mode dimensions. Feed chunks of 1920 samples; update TxState progress with totalSamples from encoderInfo when available, elapsed with sample count; at end wait for playback tail, release. `stop()` stops promptly. No foreground service for TX (the user operates the radio; keep screen awake via UI). `exportWav` creates a WAV (RIFF, PCM16, 48 kHz, mono) in `cacheDir/exports/`, returns File; Share via ExportUtils.
- **Foreground service**: `ReceiverService` in manifest with `foregroundServiceType="microphone"`, permissions `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS` (optional, API 33+). Notification channel ID `sstvpoem_listening`. UI requests permissions; service assumes RECORD_AUDIO granted and reports error otherwise. START_NOT_STICKY; onDestroy stops capture. On Android 14+ call `startForeground(id, notification, FOREGROUND_SERVICE_TYPE_MICROPHONE)`.
- **SettingsStore**: SharedPreferences file `settings`; init in Application; flush synchronously/commit or apply; expose StateFlow. Defaults as above. Device IDs invalid after reboot -> fall back to default when unavailable.
- **ArchiveStore**: `filesDir/archive/` with PNG files and `index.json`; load on init; atomic-ish writes; keep `items` newest-first; update index on save/update/delete/clear; compute `storageBytes`. Save full-resolution PNG (mode dimensions) from ARGB; file names `sstv_<timestamp>_<modeId>.png` (unique). Export helpers: save to MediaStore `Pictures/SITVPoem` (API 29+ no permission), share image via FileProvider authority `${applicationId}.files`, same helper for WAV. Add `res/xml/file_paths.xml` covering `files/archive`, `files/recordings`, `files/updates` and `cache/exports`. Do not request storage permissions.
- **ModeCatalog**: implement the full table above in Kotlin; `blurb` short Chinese; `featured` = commonly used modes (Martin 1/2, Scottie 1/2, Robot 36/72, PD-50/90/120/160/180/240; Scottie DX and others non-featured, PD-290 non-featured). Family names as in table.
- **Update**: `UpdateManager` first tries `https://api.github.com/repos/dariondong/SSTVPoem/releases/latest` with a `User-Agent`; requires tag `v<semver>`, an APK and an exact `<apk>.sha256` asset. API selection: first APK containing `-<abi>` for each of `Build.SUPPORTED_ABIS` in order, then `universal`, then any legacy APK. Because anonymous API quota is per-IP (60/h; shared CI/NAT ranges hit 403), any API failure falls back to the public web path: `/releases/latest` redirect → tag; `/releases.atom` first entry → title/date/notes; asset names by convention `SSTVPoem-<tag>-<abi>.apk`, `-universal`, legacy no-suffix, accepted only when the matching `.sha256` exists. The `.sha256` asset is always the source of the digest, and asset URLs must be `https://github.com/`. Downloads stream to `filesDir/updates/`, progress is reported at most ~8 Hz, then SHA-256 is checked; mismatch deletes the temp file and shows an error. Web fallback has no API-provided APK size/date metadata beyond the Atom feed, so the About meta line is simply shorter. `install()` checks `canRequestPackageInstalls()` and opens `ACTION_MANAGE_UNKNOWN_APP_SOURCES` if needed; otherwise `ACTION_VIEW` with FileProvider URI + read grant. No silent install; no background periodic checks. About page triggers a check when opened and exposes manual retry.
- **Permissions** are handled by UI; TX/export/photo-picker need no storage permission. Mic permission must be requested before startRx; controller should still validate in service. Release adds `INTERNET` and `REQUEST_INSTALL_PACKAGES`. FileProvider authority `${applicationId}.files` also exposes `files/updates/`.

## Build / CI

- `rust/` tested with `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test --release` (or debug if faster; document).
- Android: AGP 8.7.3, Gradle 8.11.1, Kotlin 2.0.21, Compose BOM 2024.12.01, JDK 17, compile/target 35, min 29. Versions are conservative known-good; adjust only if the CI proves an issue and tell the Lead.
- Rust Android libs built with cargo-ndk for arm64-v8a, armeabi-v7a, x86_64 into `android/app/src/main/jniLibs/<abi>/libsstvpoem_core.so`. Android's `abiFilters` include those three.
- CI runs on `ubuntu-24.04` and uses the preinstalled Android SDK at `/usr/local/lib/android/sdk` via `sdkmanager`; do **not** use `android-actions/setup-android@v3` (its `sdkmanager tools` step fails on current runners). NDK is `27.2.12479018`; platform/build-tools 35. `cargo-ndk` is installed with `cargo install`.
- `.github/workflows/emulator-smoke.yml` is the manual QA workflow: it downloads the latest successful APK artifact (or an x86_64 APK from `release_tag`), boots an Android 15 emulator, installs the APK and runs `tools/emulator_smoke.sh` (demo decode → manual save → archive → detail → recordings fast decode + 2× replay → encode play/stop → WAV export → settings → microphone start/stop → mode sheet → About auto-update check), uploading real screenshots and app logcat. The optional `update_test=true` input, used with an older `release_tag` after a newer release exists, drives the in-app update through download, SHA-256 and the system installer. `ui-compile.yml` was a temporary fast-feedback workflow and has been removed.
- Workflow `.github/workflows/android.yml`: core tests job + Android release job. Release signing comes from repository secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) materialized as `android/app/sstvpoem-release.jks` + `android/key.properties`; if absent, fall back to debug signing so forks build. Release signing config reads `android/key.properties` when present. No secrets in the repo. Tags `v*` create a GitHub Release with ABI-split APKs, a universal APK, per-APK `.sha256` and `SHA256SUMS`. Lead handles secrets/keystore and final release.
- Split APKs are named `SSTVPoem-v<version>-<abi>-<shortsha>.apk` on branch builds and `SSTVPoem-v<version>-<abi>.apk` on tags; `app/build/outputs/apk/release/app-<abi>-release.apk` and `app-universal-release.apk` are the Gradle outputs.

## Ownership / working agreement

- `dsp-core`: `rust/**`, `tools/**` (encoder/demo generation), tests. 
- `android-core`: `android/settings.gradle.kts`, `android/build.gradle.kts`, `android/gradle.properties`, `android/app/build.gradle.kts`, `android/app/proguard-rules.pro`, `AndroidManifest.xml`, `core/**`, `SstvPoemApp.kt`, `res/xml/**`, `res/values/**` (scaffold), `res/drawable/ic_stat_sstv.xml`, `.github/workflows/**`, plus a temporary `MainActivity.kt` only if none exists.
- Lead: `MainActivity.kt`, `ui/**`, fonts, launcher icons, strings/theme harmonization, `assets/**`, docs/README/license, git, signing secrets, release, final QA.
- UI screens may be split later: Lead keeps `Theme.kt`, `Components.kt`, `ReceiveScreen.kt`, `EncodeScreen.kt`, `Root.kt`; a UI teammate may take `ArchiveScreen.kt`, `ArchiveDetailScreen.kt`, `SettingsScreen.kt`, `ModeSheets.kt`. Wait for Lead's go-ahead before editing `ui/`.
- Git: Lead only. Teammates do not commit/push. Keep messages short, report files changed, commands run, and blockers.

## Verification targets for v0.2.x

1. Rust core: fmt, clippy, tests pass; e2e encode→decode for Robot 36 and PD-120 via JNI layer-equivalent calls.
2. CI: green Android release build; APK installable and signed; release asset available.
3. App smoke test (device or emulator if possible): first launch, permission flow, start listening, demo signal decodes Robot 36 and can be manually saved, mode sheet works, manual mode, encode test card → TX audio plays, export WAV, archive detail edit/star/save/share/delete, recordings fast decode (DONE/100%), 2× replay, About update check/fallback, self-update from the previous release, settings persistence, input/output device sheets, TX/RX exclusion, no crash on rotation/background/notification stop.
4. Visual QA against `docs/DESIGN.md`: white Swiss layout, no AI clichés, no clipped Chinese/English, no Material default widgets glaring through.
5. README with real screenshots if a device is available, build instructions, honest limitations, credits/license.
