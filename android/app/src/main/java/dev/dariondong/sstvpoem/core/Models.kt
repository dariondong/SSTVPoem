package dev.dariondong.sstvpoem.core

/** Shared state model types. These are part of the contract with the Compose UI. */

enum class RxPhase { IDLE, IMAGE, COMPLETE, INCOMPLETE }

/**
 * One snapshot of the received image. [argb] is row-major, `0xAARRGGBB`, and is
 * a fresh array on every emission (do not mutate it). [seq] is the native
 * `imageSeq` the snapshot corresponds to.
 */
data class ReceivedFrame(
    val seq: Long,
    val width: Int,
    val height: Int,
    val argb: IntArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReceivedFrame) return false
        return seq == other.seq && width == other.width && height == other.height && argb.contentEquals(other.argb)
    }

    override fun hashCode(): Int {
        var result = seq.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + argb.contentHashCode()
        return result
    }
}

/**
 * A completed (complete or partial) image kept for the current listening /
 * playback session. This is deliberately separate from the live [ReceivedFrame]
 * so earlier images survive when the decoder moves on to the next one.
 */
data class ReceivedImage(
    val frame: ReceivedFrame,
    val modeId: Int,
    val modeName: String,
    val complete: Boolean,
    val durationMs: Long,
    val snrDb: Float,
    val source: String,
    val autoSaved: Boolean,
)

data class ReceiverState(
    val listening: Boolean = false,
    val demo: Boolean = false,
    val replay: Boolean = false,
    val fast: Boolean = false,     // full-speed decode of a WAV (recordings or imported files)
    val phase: RxPhase = RxPhase.IDLE,
    val auto: Boolean = true,
    val modeId: Int = 0,
    val modeName: String? = null,
    val progress: Float = 0f,
    val rows: Int = 0,
    val totalRows: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val completedSeq: Long = 0,
    val lastComplete: Boolean = false,
    val levelDb: Float = -120f,
    val snrDb: Float = 0f,
    val elapsedMs: Long = 0,
    val error: String? = null,
    /** Live 600..2800 Hz spectrum, 0..1 (native: normally 128 bins; may be empty). */
    val spectrum: FloatArray = FloatArray(0),
    /** Newest ~20 ms of audio for the idle scope, -1..1 (native: normally 96 points; may be empty). */
    val waveform: FloatArray = FloatArray(0),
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
    val rxInputDeviceId: Int = 0,      // 0 = system default
    val txOutputDeviceId: Int = 0,     // 0 = system default
    val preferUnprocessed: Boolean = true,
    val autoSave: Boolean = false,
    val autoRecord: Boolean = true,
    val keepScreenOn: Boolean = true,
    val haptics: Boolean = true,
    val encodeModeId: Int = 6,
    val encodeUseFit: Boolean = true,
    val encodePresets: List<EncodePreset> = emptyList(),
    /** Playback/fast/clip decode mode: 0 = Auto/VIS, 1..18 = fixed mode (weak-vis satellite use). */
    val decodeModeId: Int = 0,
)

/** A saved encoder configuration: mode + framing + audio output. */
data class EncodePreset(
    val id: String,
    val name: String,
    val modeId: Int,
    val useFit: Boolean,
    val outputDeviceId: Int = 0,
)

data class AudioDeviceOption(
    val id: Int,
    val name: String,
    val typeLabel: String,
)

data class ArchiveItem(
    val id: String,
    val fileName: String,
    val modeId: Int,
    val modeName: String,
    val createdAtEpochMs: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val complete: Boolean,
    val snrDb: Float,
    val favorite: Boolean,
    val callsign: String,
    val frequencyMhz: String,
    val notes: String,
    val source: String,                // "RX" or "DEMO"
)
