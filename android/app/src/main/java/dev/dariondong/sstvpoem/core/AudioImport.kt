package dev.dariondong.sstvpoem.core

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Copies a picked/shared audio document into app cache and makes it readable by
 * the streaming decoder. The picker uses the Storage Access Framework, so no
 * storage permission is needed; the temporary copy is removed from cache on the
 * next import and by the system when space is low.
 *
 * PCM WAV (16-bit, mono/stereo, 8–192 kHz) is copied through. MP3 is decoded by
 * the platform MediaCodec into 16-bit mono PCM WAV at its native sample rate
 * (the receiver supports 8–192 kHz; 44.1 kHz MP3s need no resampling here).
 * Other containers are intentionally refused with a clear message.
 */
object AudioImport {

    private const val MAX_BYTES = 300L * 1024L * 1024L
    private const val MAX_DECODE_MS = 180_000L
    private const val DIR = "imports"

    /**
     * Imports a WAV or MP3 document and returns a PCM16 WAV in `cache/imports/`.
     * Throws [IOException] with a user-facing Chinese message on unsupported or
     * unreadable input.
     */
    fun importAudio(context: Context, uri: Uri): File {
        val app = context.applicationContext
        val dir = File(app.cacheDir, DIR).apply { mkdirs() }
        val stamp = System.currentTimeMillis()
        val raw = File(dir, "import_$stamp.src")
        val mp3 = File(dir, "import_$stamp.mp3")
        val target = File(dir, "import_$stamp.wav")
        try {
            copyUri(app, uri, raw)
            val wavLike = runCatching {
                raw.inputStream().buffered().use { WavIo.readHeader(it) }
            }.isSuccess
            if (wavLike) {
                if (raw.length() <= 44L) throw IOException("音频文件为空或过短。")
                if (!raw.renameTo(target)) {
                    raw.copyTo(target, overwrite = true)
                    raw.delete()
                }
            } else {
                // Give MediaExtractor a .mp3 name: some platform extractors rely on
                // the extension even though they also sniff the container.
                if (!raw.renameTo(mp3)) {
                    raw.copyTo(mp3, overwrite = true)
                    raw.delete()
                }
                Log.i("SSTVpoemImport", "AudioImport: not WAV, decoding MP3 ($mp3)")
                decodeMp3(mp3, target)
                mp3.delete()
            }
            // Only the newest imported file needs to stay in cache.
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name != target.name) runCatching { file.delete() }
            }
            return target
        } catch (t: Throwable) {
            runCatching { raw.delete() }
            runCatching { mp3.delete() }
            runCatching { target.delete() }
            Log.w("SSTVpoemImport", "AudioImport failed", t)
            throw if (t is IOException) t else IOException("无法读取所选音频文件。", t)
        }
    }

    private fun copyUri(app: Context, uri: Uri, target: File) {
        val input = app.contentResolver.openInputStream(uri)
            ?: throw IOException("无法打开所选音频文件。")
        input.use { source ->
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_BYTES) throw IOException("音频文件超过 300 MB，已中止。")
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
        }
        if (target.length() <= 0L) throw IOException("音频文件为空或过短。")
    }

    /**
     * Decode an MP3 file to a canonical 16-bit mono PCM WAV at the decoder's
     * native sample rate. MediaCodec is a platform decoder, so no MP3 library is
     * bundled in the APK.
     */
    private fun decodeMp3(raw: File, out: File) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            try {
                extractor.setDataSource(raw.absolutePath)
            } catch (t: Throwable) {
                throw IOException("仅支持 PCM WAV 或 MP3 音频。", t)
            }
            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    trackFormat = format
                    break
                }
            }
            val format = trackFormat
            if (trackIndex < 0 || format == null) {
                throw IOException("音频文件中没有可解码的音轨。")
            }
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            Log.i("SSTVpoemImport", "MediaExtractor track mime=$mime track=$trackIndex")
            if (!mime.startsWith("audio/mpeg") && !mime.startsWith("audio/mp3") &&
                !mime.startsWith("audio/x-mpeg")
            ) {
                throw IOException("仅支持 PCM WAV 或 MP3 音频。")
            }
            extractor.selectTrack(trackIndex)

            val decoder = try {
                MediaCodec.createDecoderByType(mime)
            } catch (t: Throwable) {
                throw IOException("系统没有可用的 MP3 解码器。", t)
            }
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE, 0)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 0)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var inputEos = false
            var outputEos = false
            var dataBytes = 0L
            val info = MediaCodec.BufferInfo()
            val startedAt = System.nanoTime()
            Log.i("SSTVpoemImport", "MediaCodec decode start mime=$mime rate=$sampleRate channels=$channels")
            RandomAccessFile(out, "rw").use { raf ->
                // Reserve the header; it is rewritten once the duration is known.
                WavIo.writeHeader(raf, 0, 48_000, 1, 16)
                while (!outputEos) {
                    if (System.nanoTime() - startedAt > MAX_DECODE_MS * 1_000_000L) {
                        throw IOException("MP3 解码超时。")
                    }
                    if (!inputEos) {
                        val inIndex = decoder.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val inBuf = decoder.getInputBuffer(inIndex)
                            if (inBuf == null) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0, 0)
                            } else {
                                val size = extractor.readSampleData(inBuf, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(
                                        inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    inputEos = true
                                } else {
                                    decoder.queueInputBuffer(
                                        inIndex, 0, size, extractor.sampleTime, 0,
                                    )
                                    extractor.advance()
                                }
                            }
                        }
                    }
                    val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                    if (outIndex >= 0) {
                        if (info.size > 0) {
                            val outBuf = decoder.getOutputBuffer(outIndex)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val bytes = ByteArray(info.size)
                                outBuf.get(bytes)
                                val mono = toMono16(bytes, channels, pcmEncoding)
                                if (mono.isNotEmpty()) {
                                    raf.write(mono)
                                    dataBytes += mono.size
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputEos = true
                        }
                    } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFormat = decoder.outputFormat
                        sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                        channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT, channels)
                        pcmEncoding = outFormat.getInteger(
                            MediaFormat.KEY_PCM_ENCODING,
                            AudioFormat.ENCODING_PCM_16BIT,
                        )
                    }
                    // INFO_TRY_AGAIN_LATER: keep pumping. Input EOS is already queued.
                }
                Log.i("SSTVpoemImport", "MediaCodec decode done rate=$sampleRate channels=$channels pcm=$dataBytes encoding=$pcmEncoding")
                if (dataBytes <= 0L) throw IOException("MP3 解码后没有音频。")
                if (sampleRate !in 8_000..192_000) {
                    throw IOException("MP3 采样率不受支持（$sampleRate）。")
                }
                WavIo.writeHeader(raf, dataBytes, sampleRate, 1, 16)
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Convert decoder PCM (16-bit or float, any channel count) to 16-bit mono
     * little-endian samples. Trailing partial frames are ignored.
     */
    private fun toMono16(bytes: ByteArray, channels: Int, encoding: Int): ByteArray {
        if (channels <= 0) return ByteArray(0)
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val frameBytes = channels * 4
            val frames = bytes.size / frameBytes
            if (frames <= 0) return ByteArray(0)
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val out = ByteArray(frames * 2)
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until channels) sum += buf.get(f * channels + c)
                val v = (sum / channels * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[f * 2] = (v and 0xFF).toByte()
                out[f * 2 + 1] = ((v shr 8) and 0xFF).toByte()
            }
            return out
        }
        if (encoding != AudioFormat.ENCODING_PCM_16BIT) {
            throw IOException("不支持的 MP3 PCM 输出格式（$encoding）。")
        }
        val frameBytes = channels * 2
        val frames = bytes.size / frameBytes
        if (frames <= 0) return ByteArray(0)
        if (channels == 1) return bytes.copyOf(frames * 2)
        val out = ByteArray(frames * 2)
        for (f in 0 until frames) {
            var sum = 0
            val base = f * frameBytes
            for (c in 0 until channels) {
                val i = base + c * 2
                val sample = (bytes[i].toInt() and 0xFF) or (bytes[i + 1].toInt() shl 8)
                sum += sample
            }
            val v = sum / channels
            out[f * 2] = (v and 0xFF).toByte()
            out[f * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }
}
