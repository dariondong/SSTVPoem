package dev.dariondong.sstvpoem.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Plays an encoded SSTV image as real-time 48 kHz mono PCM through AudioTrack,
 * and exports the same encoder output as a WAV file.
 *
 * TX and RX never overlap: [play] first stops any TX, then synchronously halts
 * RX/demo capture (including the foreground service) before the worker thread
 * opens AudioTrack. Starting RX/demo calls [stop] and waits for this controller
 * to report idle before opening the microphone; the capture thread also waits on
 * [awaitIdle], so no audio can be recorded while playback is still releasing.
 *
 * Worker threads do all native/audio work; the public API never blocks on
 * encoding or playback. [play] only waits briefly for a previous TX/RX teardown
 * and for RX capture release (bounded), which is what guarantees the exclusion.
 */
object TransmitController {

    private const val TAG = "SITVPoem"
    private const val SAMPLE_RATE = 48000
    private const val CHUNK_SAMPLES = 1920 // 40 ms per encoder read / AudioTrack write
    private const val IDLE_WAIT_MS = 3000L
    private const val PROGRESS_UPDATE_NS = 60_000_000L // ~16 Hz state updates
    private const val PLAYBACK_TAIL_TIMEOUT_NS = 700_000_000L
    private const val MAX_EXPORT_SAMPLES = 48_000L * 600L // 10 minutes, safety bound

    private val _state = MutableStateFlow(TxState())
    val state: StateFlow<TxState> = _state.asStateFlow()

    /** Guards `current`, `active` and state writes for TX lifecycle transitions. */
    private val txLock = Any()

    @Volatile
    private var current: TxSession? = null

    /** True from just before the worker starts until it has released all audio resources. */
    @Volatile
    private var active: Boolean = false

    private class TxSession(
        val mode: SstvMode,
        val pixels: IntArray,
        val appContext: Context,
    ) {
        @Volatile
        var canceled: Boolean = false
        @Volatile
        var audioTrack: AudioTrack? = null
        @Volatile
        var thread: Thread? = null
    }

    /**
     * Starts real-time playback of [argb] (width*height row-major pixels, alpha
     * ignored) encoded in [modeId]. Stops RX/demo first. If the request is
     * invalid, [state] gets a short Chinese error and RX is left untouched.
     */
    fun play(context: Context, modeId: Int, argb: IntArray) {
        val app = context.applicationContext
        val mode = ModeCatalog.byId(modeId)
        if (mode == null || mode.id == 0 || !ModeCatalog.isEncodable(modeId)) {
            _state.update { it.copy(playing = false, error = "无效的编码模式。") }
            return
        }
        val expected = mode.width.toLong() * mode.height.toLong()
        if (expected <= 0L || expected > Int.MAX_VALUE || argb.size < expected.toInt()) {
            _state.update { it.copy(playing = false, error = "图像尺寸与模式不匹配。") }
            return
        }
        val pixels = if (argb.size == expected.toInt()) argb else argb.copyOf(expected.toInt())

        // Preempt any previous TX, then make sure RX/demo capture is released.
        stop()
        awaitIdle(IDLE_WAIT_MS)
        ReceiverController.haltForTransmit()

        val session = TxSession(mode, pixels, app)
        synchronized(txLock) {
            current = session
            active = true
            _state.value = TxState(
                playing = true,
                modeId = mode.id,
                progress = 0f,
                elapsedMs = 0L,
                totalMs = mode.seconds.toLong() * 1000L,
                error = null,
            )
        }
        val thread = Thread({ runPlayback(session) }, "sstv-tx-playback")
        thread.isDaemon = true
        session.thread = thread
        try {
            thread.start()
        } catch (t: Throwable) {
            synchronized(txLock) {
                if (current === session) current = null
                active = false
                _state.update {
                    if (it.playing) it.copy(playing = false, error = "无法启动播放线程。") else it
                }
            }
        }
    }

    /**
     * Stops playback promptly. Returns immediately; the worker thread releases
     * AudioTrack and the encoder in the background. [awaitIdle] can be used to
     * wait for that release (RX/demo do this before touching the microphone).
     */
    fun stop() {
        val session = current
        if (session == null) {
            if (_state.value.playing) _state.update { it.copy(playing = false, error = null) }
            return
        }
        session.canceled = true
        val track = session.audioTrack
        // Unblock a write that is waiting on buffer space and silence output now.
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        synchronized(txLock) {
            if (current === session) {
                current = null
                _state.update { it.copy(playing = false, error = null) }
            }
        }
    }

    /**
     * Suspending WAV export: encodes [argb] in [modeId] to a RIFF/PCM16/48 kHz
     * mono WAV in `cacheDir/exports/` and returns it, or null on failure (with
     * [state] carrying the error when idle). Share the result with
     * [ExportUtils.shareFile]. Runs on [Dispatchers.IO]; does not stop RX/TX.
     */
    suspend fun exportWav(context: Context, modeId: Int, argb: IntArray): File? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val mode = ModeCatalog.byId(modeId)
        if (mode == null || mode.id == 0 || !ModeCatalog.isEncodable(modeId)) {
            setExportError("无效的编码模式。")
            return@withContext null
        }
        val expected = mode.width.toLong() * mode.height.toLong()
        if (expected <= 0L || expected > Int.MAX_VALUE || argb.size < expected.toInt()) {
            setExportError("图像尺寸与模式不匹配。")
            return@withContext null
        }
        val pixels = if (argb.size == expected.toInt()) argb else argb.copyOf(expected.toInt())
        var handle = 0L
        var file: File? = null
        try {
            handle = try {
                SstvNative.createEncoder(mode.id, mode.width, mode.height, pixels, SAMPLE_RATE)
            } catch (t: Throwable) {
                0L
            }
            if (handle == 0L) {
                setExportError(
                    if (!SstvNative.available) {
                        "原生编码库不可用。"
                    } else {
                        "无法创建编码器。"
                    },
                )
                return@withContext null
            }
            val dir = File(app.cacheDir, "exports").apply { if (!exists()) mkdirs() }
            pruneOldExports(dir)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val baseName = "SITVPoem_${mode.name.replace(' ', '-')}_$stamp"
            var outFile = File(dir, "$baseName.wav")
            var suffix = 2
            while (outFile.exists()) {
                outFile = File(dir, "${baseName}_$suffix.wav")
                suffix++
            }
            file = outFile
            val buffer = ShortArray(CHUNK_SAMPLES)
            val bytes = ByteArray(CHUNK_SAMPLES * 2)
            var totalSamples = 0L
            RandomAccessFile(outFile, "rw").use { raf ->
                raf.setLength(0L)
                // Placeholder header; rewritten once the payload length is known.
                WavIo.writeHeader(raf, 0L, SAMPLE_RATE, 1, 16)
                while (true) {
                    val n = try {
                        SstvNative.encoderRead(handle, buffer, CHUNK_SAMPLES)
                    } catch (t: Throwable) {
                        -1
                    }
                    if (n < 0) throw IOException("编码失败（$n）")
                    if (n == 0) break
                    for (i in 0 until n) {
                        val v = buffer[i].toInt()
                        bytes[2 * i] = (v and 0xFF).toByte()
                        bytes[2 * i + 1] = ((v ushr 8) and 0xFF).toByte()
                    }
                    raf.write(bytes, 0, n * 2)
                    totalSamples += n
                    if (totalSamples > MAX_EXPORT_SAMPLES) throw IOException("编码输出异常过长")
                }
                if (totalSamples <= 0L) throw IOException("编码结果为空")
                WavIo.writeHeader(raf, totalSamples * 2L, SAMPLE_RATE, 1, 16)
                raf.setLength(44L + totalSamples * 2L)
            }
            clearExportError()
            file
        } catch (t: Throwable) {
            Log.w(TAG, "WAV export failed", t)
            runCatching { file?.delete() }
            setExportError("导出失败。")
            null
        } finally {
            if (handle != 0L) runCatching { SstvNative.destroyEncoder(handle) }
        }
    }

    /**
     * Waits until the current TX worker has fully released its audio resources
     * and encoder. Returns false on timeout or if the calling thread is
     * interrupted. Used by RX/demo capture before opening the microphone and by
     * [play] before starting a new playback.
     */
    internal fun awaitIdle(timeoutMs: Long = IDLE_WAIT_MS): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (active) {
            if (System.nanoTime() >= deadline) return false
            try {
                Thread.sleep(5)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return true
    }

    // ------------------------------------------------------------- worker thread

    private fun runPlayback(session: TxSession) {
        val app = session.appContext
        val mode = session.mode
        var encoder = 0L
        var track: AudioTrack? = null
        var focusRequest: AudioFocusRequest? = null
        var focusGranted = false
        val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        try {
            if (session.canceled) return
            encoder = try {
                SstvNative.createEncoder(mode.id, mode.width, mode.height, session.pixels, SAMPLE_RATE)
            } catch (t: Throwable) {
                0L
            }
            if (encoder == 0L) {
                failTx(
                    session,
                    if (!SstvNative.available) {
                        "原生编码库不可用。"
                    } else {
                        "无法创建编码器。"
                    },
                )
                return
            }
            if (session.canceled) return

            // Exact total from the synthesizer when available; fall back to the
            // catalog's nominal duration otherwise.
            var totalSamples = mode.seconds.toLong() * SAMPLE_RATE
            var totalMs = mode.seconds.toLong() * 1000L
            try {
                val info = JSONObject(SstvNative.encoderInfo(encoder))
                val ts = info.optLong("totalSamples", 0L)
                val dm = info.optLong("durationMs", 0L)
                if (ts > 0L) {
                    totalSamples = ts
                    totalMs = if (dm > 0L) dm else ts * 1000L / SAMPLE_RATE
                } else if (dm > 0L) {
                    totalMs = dm
                    totalSamples = dm * SAMPLE_RATE / 1000L
                }
            } catch (t: Throwable) {
                // keep catalog fallback
            }
            synchronized(txLock) {
                if (current === session) _state.update { it.copy(totalMs = totalMs) }
            }
            if (session.canceled) return

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()

            if (audioManager != null) {
                val listener = AudioManager.OnAudioFocusChangeListener { change ->
                    when (change) {
                        AudioManager.AUDIOFOCUS_LOSS,
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> stop()
                    }
                }
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(listener)
                    .build()
                focusRequest = request
                focusGranted = try {
                    audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                } catch (t: Throwable) {
                    false
                }
                if (!focusGranted) focusRequest = null
            }
            if (session.canceled) return

            val minBuffer = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val bufferBytes = maxOf(if (minBuffer > 0) minBuffer else 0, CHUNK_SAMPLES * 2 * 4)
            val builder = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
            val preferred = AudioDevices.outputDevice(app, SettingsStore.settings.value.txOutputDeviceId)
            val audioTrack = builder.build()
            if (preferred != null) {
                runCatching { audioTrack.setPreferredDevice(preferred) }
            }
            track = audioTrack
            session.audioTrack = audioTrack
            if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
                failTx(session, "无法初始化音频输出。")
                return
            }
            if (session.canceled) return
            try {
                audioTrack.play()
            } catch (t: Throwable) {
                failTx(session, "无法开始播放。")
                return
            }
            if (audioTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                failTx(session, "音频输出未进入播放状态。")
                return
            }

            val buffer = ShortArray(CHUNK_SAMPLES)
            var samplesWritten = 0L
            var lastStateUpdate = 0L
            while (!session.canceled) {
                val n = try {
                    SstvNative.encoderRead(encoder, buffer, CHUNK_SAMPLES)
                } catch (t: Throwable) {
                    -1
                }
                if (n < 0) {
                    failTx(session, "编码失败。")
                    return
                }
                if (n == 0) break
                var offset = 0
                while (offset < n && !session.canceled) {
                    val written = try {
                        audioTrack.write(buffer, offset, n - offset, AudioTrack.WRITE_NON_BLOCKING)
                    } catch (t: Throwable) {
                        -1
                    }
                    if (written < 0) {
                        failTx(session, "音频输出失败。")
                        return
                    }
                    if (written == 0) {
                        // Buffer is full; wait a little for the hardware to drain.
                        try {
                            Thread.sleep(5)
                        } catch (e: InterruptedException) {
                            // stop() is the only interrupter; the cancel check exits the loop.
                        }
                        if (session.canceled) break
                        continue
                    }
                    offset += written
                }
                if (session.canceled) break
                samplesWritten += n
                val now = System.nanoTime()
                if (now - lastStateUpdate >= PROGRESS_UPDATE_NS) {
                    lastStateUpdate = now
                    updateProgress(session, samplesWritten, totalSamples, totalMs)
                }
            }
            if (session.canceled) return

            updateProgress(session, samplesWritten, totalSamples, totalMs)
            // Let the audio hardware play the buffered tail before we release.
            waitForPlaybackTail(session, audioTrack, samplesWritten)
            if (session.canceled) return
            runCatching { audioTrack.stop() }

            synchronized(txLock) {
                if (current === session) {
                    current = null
                    _state.update {
                        it.copy(
                            playing = false,
                            progress = 1f,
                            elapsedMs = totalMs,
                            totalMs = totalMs,
                            error = null,
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "playback failed", t)
            if (!session.canceled) failTx(session, "播放失败。")
        } finally {
            session.canceled = true
            val ownedTrack = track
            session.audioTrack = null
            if (ownedTrack != null) {
                runCatching { ownedTrack.pause() }
                runCatching { ownedTrack.flush() }
                runCatching { ownedTrack.release() }
            }
            if (encoder != 0L) runCatching { SstvNative.destroyEncoder(encoder) }
            if (focusGranted && focusRequest != null) {
                runCatching { audioManager?.abandonAudioFocusRequest(focusRequest!!) }
            }
            // Only this TX worker owns `active`; a new playback waits for idle first.
            active = false
        }
    }

    private fun updateProgress(session: TxSession, written: Long, totalSamples: Long, totalMs: Long) {
        val progress = if (totalSamples > 0L) {
            (written.toDouble() / totalSamples.toDouble()).coerceIn(0.0, 1.0).toFloat()
        } else {
            0f
        }
        val elapsed = if (totalSamples > 0L) {
            (written.coerceAtLeast(0L) * 1000L / SAMPLE_RATE).coerceAtMost(totalMs.coerceAtLeast(0L))
        } else {
            0L
        }
        synchronized(txLock) {
            if (current === session) {
                _state.update { it.copy(progress = progress, elapsedMs = elapsed, totalMs = totalMs) }
            }
        }
    }

    /**
     * Bounded wait for the last buffered samples to play. MODE_STREAM's stop()
     * drains queued data on its own; this avoids cutting the final chunk early
     * on devices where stop() returns before the tail is audible.
     */
    private fun waitForPlaybackTail(session: TxSession, track: AudioTrack, samplesWritten: Long) {
        if (samplesWritten <= 0L) return
        val deadline = System.nanoTime() + PLAYBACK_TAIL_TIMEOUT_NS
        while (!session.canceled && System.nanoTime() < deadline) {
            val head = try {
                track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            } catch (t: Throwable) {
                return
            }
            if (head >= samplesWritten) return
            try {
                Thread.sleep(10)
            } catch (e: InterruptedException) {
                return
            }
        }
    }

    private fun failTx(session: TxSession, message: String) {
        Log.w(TAG, "playback stopped: $message")
        session.canceled = true
        synchronized(txLock) {
            if (current === session) {
                current = null
                _state.update { it.copy(playing = false, error = message) }
            }
        }
        val track = session.audioTrack
        runCatching { track?.pause() }
        runCatching { track?.flush() }
    }

    // -------------------------------------------------------------- export helpers

    private fun setExportError(message: String) {
        _state.update { if (it.playing) it else it.copy(error = message) }
    }

    private fun clearExportError() {
        _state.update { if (!it.playing && it.error != null) it.copy(error = null) else it }
    }

    /** Keeps the exports directory small; WAV files are large and only recent ones matter. */
    private fun pruneOldExports(dir: File) {
        runCatching {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }
                ?: return
            files.drop(MAX_KEPT_EXPORTS).forEach { runCatching { it.delete() } }
        }
    }

    private const val MAX_KEPT_EXPORTS = 8
}
