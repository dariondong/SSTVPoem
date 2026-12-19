package dev.dariondong.sstvpoem.core

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max

/** PCM16 WAV layout found by [AudioClip.inspect]. */
data class ClipInfo(
    val dataOffset: Long,
    val dataBytes: Long,
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
) {
    val frameBytes: Int get() = channels * bitsPerSample / 8
    val totalFrames: Long get() = dataBytes / frameBytes.coerceAtLeast(1)
    val durationMs: Long get() = if (sampleRate <= 0) 0 else totalFrames * 1000L / sampleRate
}

/** Peak envelope for the clip sheet; one normalised peak per bucket. */
data class ClipWaveform(val info: ClipInfo, val peaks: FloatArray)

/**
 * Read-only helpers for recordings and picked WAVs: inspect the PCM16 data
 * region without loading the audio, compute a waveform envelope, and copy a
 * selected frame range into a fresh cache WAV. The original recording is never
 * modified.
 */
object AudioClip {
    private const val WAVE_BUCKETS = 480
    private const val CLIP_DIR = "clip_decode"

    fun inspect(file: File): ClipInfo? {
        if (!file.isFile) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val riff = ByteArray(12)
                raf.readFully(riff)
                if (ascii(riff, 0) != "RIFF" || ascii(riff, 8) != "WAVE") return null
                var fmtTag = 0
                var channels = 0
                var sampleRate = 0
                var bits = 0
                var guard = 0
                while (guard++ < 64 && raf.filePointer + 8 <= raf.length()) {
                    val head = ByteArray(8)
                    raf.readFully(head)
                    val id = ascii(head, 0)
                    val size = le32(head, 4)
                    val body = raf.filePointer
                    when (id) {
                        "fmt " -> {
                            val bodySize = minOf(size, 16L).toInt()
                            val data = ByteArray(bodySize)
                            raf.readFully(data)
                            if (bodySize < 16) return null
                            fmtTag = le16(data, 0)
                            channels = le16(data, 2)
                            sampleRate = le32(data, 4).toInt()
                            bits = le16(data, 14)
                            raf.seek(body + size + (size and 1L))
                        }
                        "data" -> {
                            if (fmtTag != 1 || bits != 16 || channels !in 1..2) return null
                            if (sampleRate !in 8000..192000) return null
                            val available = (raf.length() - body).coerceAtLeast(0L)
                            val raw = minOf(size, available)
                            val frameBytes = channels * 2
                            val frames = raw / frameBytes
                            if (frames <= 0) return null
                            return ClipInfo(body, frames * frameBytes, sampleRate, channels, bits)
                        }
                        else -> raf.seek(body + size + (size and 1L))
                    }
                }
                null
            }
        }.getOrNull()
    }

    /** Streaming peak envelope; memory use stays independent of clip length. */
    fun waveform(file: File, buckets: Int = WAVE_BUCKETS): ClipWaveform? {
        val info = inspect(file) ?: return null
        val frames = info.totalFrames
        if (frames <= 0) return null
        val count = buckets.coerceIn(64, 2000)
        val peaks = FloatArray(count)
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(info.dataOffset)
                val frameBytes = info.frameBytes
                val chunkFrames = 4096
                val buffer = ByteArray(chunkFrames * frameBytes)
                var frameIndex = 0L
                while (frameIndex < frames) {
                    val wantFrames = minOf((frames - frameIndex), chunkFrames.toLong()).toInt()
                    val wantBytes = wantFrames * frameBytes
                    raf.readFully(buffer, 0, wantBytes)
                    for (i in 0 until wantFrames) {
                        var peak = 0
                        for (channel in 0 until info.channels) {
                            val offset = i * frameBytes + channel * 2
                            val sample = ((buffer[offset + 1].toInt() shl 8) or (buffer[offset].toInt() and 0xFF)).toShort().toInt()
                            peak = max(peak, kotlin.math.abs(sample))
                        }
                        val bucket = (((frameIndex + i) * count) / frames).toInt().coerceIn(0, count - 1)
                        val level = peak / 32768f
                        if (level > peaks[bucket]) peaks[bucket] = level
                    }
                    frameIndex += wantFrames
                }
            }
            ClipWaveform(info, peaks)
        }.getOrNull()
    }

    /**
     * Copies `[startMs, endMs)` (aligned to the WAV block size) into a new
     * canonical PCM16 WAV under `cacheDir/clip_decode/`. Only one clip file is
     * kept. Returns the new file or null on invalid/empty ranges.
     */
    fun trimToCache(context: Context, file: File, startMs: Long, endMs: Long): File? {
        val info = inspect(file) ?: return null
        val frames = info.totalFrames
        if (frames <= 0) return null
        val startFrame = (startMs.coerceAtLeast(0L) * info.sampleRate / 1000L).coerceIn(0L, frames)
        val endFrame = (endMs.coerceAtLeast(startMs) * info.sampleRate / 1000L).coerceIn(0L, frames)
        if (endFrame <= startFrame) return null
        val dir = File(context.applicationContext.cacheDir, CLIP_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val target = File(dir, "SSTVpoem_clip_${System.currentTimeMillis()}.wav")
        return runCatching {
            val byteStart = info.dataOffset + startFrame * info.frameBytes
            val bytes = (endFrame - startFrame) * info.frameBytes
            RandomAccessFile(file, "r").use { source ->
                source.seek(byteStart)
                RandomAccessFile(target, "rw").use { out ->
                    out.setLength(0L)
                    WavIo.writeHeader(out, bytes, info.sampleRate, info.channels, 16)
                    val buffer = ByteArray(64 * 1024)
                    var remaining = bytes
                    while (remaining > 0L) {
                        val want = minOf(remaining, buffer.size.toLong()).toInt()
                        source.readFully(buffer, 0, want)
                        out.write(buffer, 0, want)
                        remaining -= want
                    }
                }
            }
            target
        }.getOrNull()
    }

    private fun ascii(bytes: ByteArray, offset: Int): String =
        String(bytes, offset, 4, Charsets.US_ASCII)

    private fun le16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun le32(bytes: ByteArray, offset: Int): Long =
        le16(bytes, offset).toLong() or (le16(bytes, offset + 2).toLong() shl 16)
}
