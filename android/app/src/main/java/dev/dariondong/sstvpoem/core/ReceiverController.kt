package dev.dariondong.sstvpoem.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * Owns the receive pipeline: microphone/demo audio capture, the single native
 * receiver handle, the 20 Hz status poller and the resulting [state]/[frame]
 * flows.
 *
 * Threading model
 *  - Capture (20 ms PCM chunks -> `SstvNative.feed`) and polling (`status` /
 *    `image`) run on two dedicated daemon threads per session; nothing blocks
 *    the main thread.
 *  - Every native call on a handle is taken under the session's `nativeLock`,
 *    and the handle is only destroyed after the worker threads have been asked
 *    to stop and joined (with a bounded wait).
 *  - A monotonically increasing request id lets [ReceiverService] detect a
 *    stale START request (e.g. the user tapped "demo" or "stop" before the
 *    service came up) and stop itself without starting capture.
 *  - All public mutators are safe to call from the main thread.
 */
object ReceiverController {

    private const val TAG = "SITVPoem"
    private const val SAMPLE_RATE_PRIMARY = 48000
    private const val SAMPLE_RATE_FALLBACK = 44100
    private const val POLL_INTERVAL_MS = 50L
    private const val MAX_PIXELS = 4_000_000L
    private const val DEMO_ASSET = "demo_robot36.wav"
    private const val SSDV_DEMO_ASSET = "demo_ssdv.wav"
    private const val SSDV_MODE_ID = 21
    private const val DEMO_SPEED_FACTOR = 2
    private const val DEMO_COMPLETION_GRACE_MS = 2500L
    private const val FAST_COMPLETION_GRACE_MS = 6000L
    private const val FAST_DRAIN_TIMEOUT_MS = 4000L
    private const val DEMO_SILENCE_TAIL_MS = 1800L
    private const val SESSION_IMAGE_LIMIT = 32
    private const val SPECTRUM_BINS = 128
    private const val WAVEFORM_POINTS = 96

    private val _state = MutableStateFlow(ReceiverState())
    val state: StateFlow<ReceiverState> = _state.asStateFlow()

    private val _frame = MutableStateFlow<ReceivedFrame?>(null)
    val frame: StateFlow<ReceivedFrame?> = _frame.asStateFlow()

    private val _sessionImages = MutableStateFlow<List<ReceivedImage>>(emptyList())
    /** Every completed image of the current capture session, in order. */
    val sessionImages: StateFlow<List<ReceivedImage>> = _sessionImages.asStateFlow()

    /** Guards only `current` transitions and state writes; never held while joining. */
    private val lifecycleLock = Any()

    @Volatile
    private var current: RxSession? = null

    @Volatile
    private var appContext: Context? = null

    /** True while the most recent request wants capture (mic or demo). */
    @Volatile
    private var wantsCapture: Boolean = false

    private val requestLock = Any()
    private var requestCounter: Long = 0L
    @Volatile
    private var activeRequest: Long = 0L

    // --------------------------------------------------------------- public API

    /**
     * Starts microphone listening in the given mode (0 = Auto/VIS) via the
     * foreground [ReceiverService]. Stops TX/demo first. If microphone permission
     * is missing, or the service cannot be started, [state] carries a short
     * Chinese error and listening stays false.
     */
    fun startRx(context: Context, modeId: Int = 0) {
        val app = context.applicationContext
        appContext = app
        val mode = normalizeMode(modeId)

        // TX must be fully idle before the microphone is opened.
        TransmitController.stop()
        TransmitController.awaitIdle(2500)

        // Replace a previous demo or RX session; the foreground service (if any)
        // is kept and its next onStartCommand will call beginRx().
        stopCurrentSession(clearError = true, stopService = false)

        if (!hasMicPermission(app)) {
            stopForegroundService()
            setError("未授予麦克风权限，无法开始守听。")
            return
        }

        val requestId = nextRequest()
        wantsCapture = true

        // Optimistic state so the UI reacts immediately; beginRx() re-publishes it.
        synchronized(lifecycleLock) {
            _frame.value = null
            _sessionImages.value = emptyList()
            _state.value = ReceiverState(
                listening = true,
                demo = false,
                phase = RxPhase.IDLE,
                auto = mode == 0,
                modeId = mode,
                modeName = if (mode == 0) null else ModeCatalog.name(mode),
                error = null,
            )
        }

        val intent = Intent(app, ReceiverService::class.java).apply {
            action = ReceiverService.ACTION_START
            putExtra(ReceiverService.EXTRA_MODE_ID, mode)
            putExtra(ReceiverService.EXTRA_REQUEST_ID, requestId)
        }
        try {
            ContextCompat.startForegroundService(app, intent)
        } catch (t: Throwable) {
            stopForegroundService()
            setError("无法启动守听服务。")
        }
    }

    /** Stops the foreground service and any capture (mic or demo). */
    fun stopRx(context: Context) {
        appContext = context.applicationContext
        wantsCapture = false
        invalidateRequests()
        stopCurrentSession(clearError = true, stopService = true)
    }

    /**
     * Plays a bundled demo WAV through the same receiver pipeline at 2× real
     * time. No microphone permission or foreground service is used. Stops RX/TX
     * first. Analog selection (or Auto) plays the Robot 36 test card in Auto
     * mode; selecting SSDV plays the bundled ASRTU-1 SSDV recording in mode 21.
     */
    fun startDemo(context: Context) {
        val app = context.applicationContext
        appContext = app

        TransmitController.stop()
        TransmitController.awaitIdle(2500)

        // Stopping the foreground service can deliver onDestroy later; the
        // service's stopCapture() ignores a demo session, so it cannot kill us.
        stopCurrentSession(clearError = true, stopService = true)

        val ssdvDemo = _state.value.modeId == SSDV_MODE_ID
        val asset = if (ssdvDemo) SSDV_DEMO_ASSET else DEMO_ASSET
        if (!demoAssetExists(app, asset)) {
            setError("演示信号文件缺失（$asset），无法播放演示。")
            return
        }

        // Invalidate any pending RX start request; demo runs in-process (no service).
        nextRequest()
        wantsCapture = true
        val session = RxSession(
            demo = true,
            initialModeId = if (ssdvDemo) SSDV_MODE_ID else 0,
            appContext = app,
        )
        synchronized(lifecycleLock) {
            current = session
            _frame.value = null
            _sessionImages.value = emptyList()
            _state.value = ReceiverState(
                listening = true,
                demo = true,
                replay = false,
                phase = RxPhase.IDLE,
                auto = !ssdvDemo,
                modeId = if (ssdvDemo) SSDV_MODE_ID else 0,
                modeName = if (ssdvDemo) ModeCatalog.name(SSDV_MODE_ID) else null,
                error = null,
            )
        }
        val thread = Thread({ captureLoopDemo(session) }, "sstv-demo-capture")
        thread.isDaemon = true
        session.captureThread = thread
        try {
            thread.start()
        } catch (t: Throwable) {
            failSession(session, "无法启动演示线程。")
        }
    }

    /** Stops the demo if it is the active session. Completed images stay visible. */
    fun stopDemo(context: Context) {
        appContext = context.applicationContext
        val old = current
        if (old == null || !old.demo) return
        wantsCapture = false
        invalidateRequests()
        stopCurrentSession(clearError = true, stopService = false, onlyIfDemo = true)
    }

    /**
     * Replays a saved receive recording through the same receiver pipeline at
     * 2× real time so it can be decoded again. Stops RX/TX/demo/replay first.
     * [modeId] is 0 for Auto/VIS or a fixed 1..20 mode for weak-VIS/satellite
     * audio (the decoder then locks onto line sync instead of a VIS header).
     * Replay itself is not recorded again.
     */
    fun startReplay(context: Context, recording: File, modeId: Int = 0) {
        startPlayback(context, recording, replay = true, fast = false, modeId = modeId)
    }

    /**
     * Decodes a WAV file (an in-app recording or a picked local file) as fast as
     * the decoder can consume it, with no 2×/real-time pacing and no audio
     * output. The same pipeline, telemetry, completion, manual save and optional
     * auto-save apply; the image source is recorded as `FILE`. Fast decode is
     * never recorded again. [modeId] is 0 for Auto/VIS or a fixed 1..20 mode,
     * which also lets a WAV without a usable VIS header decode by line sync.
     */
    fun startFastDecode(context: Context, audioFile: File, modeId: Int = 0) {
        startPlayback(context, audioFile, replay = false, fast = true, modeId = modeId)
    }

    private fun startPlayback(
        context: Context,
        audioFile: File,
        replay: Boolean,
        fast: Boolean,
        modeId: Int = 0,
    ) {
        val app = context.applicationContext
        appContext = app

        TransmitController.stop()
        TransmitController.awaitIdle(2500)
        stopCurrentSession(clearError = true, stopService = true)

        if (!audioFile.isFile) {
            setError("音频文件不存在或已被删除。")
            return
        }
        nextRequest()
        wantsCapture = true
        val fixedMode = normalizeMode(modeId)
        val session = RxSession(demo = true, initialModeId = fixedMode, appContext = app)
        session.replay = replay
        session.fast = fast
        session.playbackFile = audioFile
        synchronized(lifecycleLock) {
            current = session
            _frame.value = null
            _sessionImages.value = emptyList()
            _state.value = ReceiverState(
                listening = true,
                demo = true,
                replay = replay,
                fast = fast,
                phase = RxPhase.IDLE,
                auto = fixedMode == 0,
                modeId = fixedMode,
                modeName = if (fixedMode == 0) null else ModeCatalog.name(fixedMode),
                error = null,
            )
        }
        val threadName = when {
            fast -> "sstv-fast-capture"
            replay -> "sstv-replay-capture"
            else -> "sstv-playback-capture"
        }
        val thread = Thread({ captureLoopDemo(session) }, threadName)
        thread.isDaemon = true
        session.captureThread = thread
        try {
            thread.start()
        } catch (t: Throwable) {
            failSession(session, if (fast) "无法启动快速解码线程。" else "无法启动回放线程。")
        }
    }

    /**
     * Switches the decoder mode (0 = Auto/VIS) without recreating the native
     * handle. Works while listening (restarts decode, clears the live image) and
     * while idle (mode picker before the first start).
     */
    fun setMode(modeId: Int) {
        val mode = normalizeMode(modeId)
        val session = current
        if (session != null && session.running) {
            // Analog SSTV and digital SSDV use different native handles; do not
            // call setMode across that boundary. Stop the active session and
            // leave the newly selected mode ready for the next start.
            if (ModeCatalog.isDigital(session.modeId) != ModeCatalog.isDigital(mode)) {
                wantsCapture = false
                invalidateRequests()
                stopCurrentSession(clearError = true, stopService = true)
                synchronized(lifecycleLock) {
                    _state.update {
                        it.copy(
                            auto = mode == 0,
                            modeId = mode,
                            modeName = if (mode == 0) null else ModeCatalog.name(mode),
                            phase = RxPhase.IDLE,
                            progress = 0f,
                            rows = 0,
                            totalRows = 0,
                            width = 0,
                            height = 0,
                            lastComplete = false,
                            elapsedMs = 0L,
                            spectrum = FloatArray(0),
                            waveform = FloatArray(0),
                        )
                    }
                }
                return
            }
            session.modeId = mode
            var nativeFailure: String? = null
            synchronized(session.nativeLock) {
                val handle = session.handle
                if (handle != 0L && session.running) {
                    try {
                        SstvNative.setMode(handle, mode)
                    } catch (t: Throwable) {
                        nativeFailure = if (!SstvNative.available) {
                            "原生解码库不可用。"
                        } else {
                            "切换模式失败。"
                        }
                    }
                }
            }
            if (nativeFailure != null) {
                failSession(session, nativeFailure!!)
                return
            }
            synchronized(lifecycleLock) {
                if (current === session && session.running) {
                    _frame.value = null
                    _state.update {
                        it.copy(
                            auto = mode == 0,
                            modeId = mode,
                            modeName = if (mode == 0) null else ModeCatalog.name(mode),
                            phase = RxPhase.IDLE,
                            progress = 0f,
                            rows = 0,
                            totalRows = 0,
                            width = 0,
                            height = 0,
                            lastComplete = false,
                            elapsedMs = 0L,
                            spectrum = FloatArray(0),
                            waveform = FloatArray(0),
                        )
                    }
                    return
                }
            }
        }
        // Not listening: only the selected mode changes.
        synchronized(lifecycleLock) {
            _state.update {
                it.copy(
                    auto = mode == 0,
                    modeId = mode,
                    modeName = if (mode == 0) null else ModeCatalog.name(mode),
                )
            }
        }
    }

    // ---------------------------------------------------- internal service hooks

    /**
     * Called by [ReceiverService] after it has called startForeground(). Opens
     * the microphone, creates the native receiver and starts capture + polling.
     */
    internal fun beginRx(modeId: Int) {
        val app = appContext
        if (app == null) return
        if (!wantsCapture) {
            // A newer request (stop/demo/another start) superseded this service start.
            stopForegroundService()
            synchronized(lifecycleLock) {
                if (current == null) {
                    _state.update { it.copy(listening = false, demo = false, replay = false, fast = false) }
                }
            }
            return
        }
        if (!hasMicPermission(app)) {
            reportServiceError("未授予麦克风权限，无法开始守听。")
            stopForegroundService()
            return
        }
        // Replace any existing session (demo, or a previous RX session).
        stopCurrentSession(clearError = true, stopService = false)

        val mode = normalizeMode(modeId)
        val session = RxSession(demo = false, initialModeId = mode, appContext = app)
        synchronized(lifecycleLock) {
            current = session
            _frame.value = null
            _state.value = ReceiverState(
                listening = true,
                demo = false,
                phase = RxPhase.IDLE,
                auto = mode == 0,
                modeId = mode,
                modeName = if (mode == 0) null else ModeCatalog.name(mode),
                error = null,
            )
        }
        val thread = Thread({ captureLoopMic(session) }, "sstv-rx-capture")
        thread.isDaemon = true
        session.captureThread = thread
        try {
            thread.start()
        } catch (t: Throwable) {
            failSession(session, "无法启动采集线程。")
        }
    }

    /**
     * Service stop path. Stops microphone capture but leaves an active demo
     * session alone (a stale service onDestroy must not cancel a demo the user
     * started after stopping RX).
     */
    internal fun stopCapture() {
        val old = current
        if (old != null && old.demo) return
        wantsCapture = false
        invalidateRequests()
        stopCurrentSession(clearError = false, stopService = false, onlyIfDemo = false)
    }

    /**
     * onDestroy hook for [ReceiverService]: only the service instance that is
     * still serving the latest receiver request may stop capture. A late
     * onDestroy from an older service instance (e.g. quick stop → start) must
     * not invalidate or tear down the newer request/session.
     */
    internal fun stopCaptureForService(requestId: Long) {
        if (requestId != 0L && !isActiveReceiverRequest(requestId)) return
        stopCapture()
    }

    /**
     * Synchronously stops RX/demo capture (and the service notification) so TX
     * can never overlap a recording microphone. Called by [TransmitController]
     * before playback starts.
     */
    internal fun haltForTransmit() {
        wantsCapture = false
        invalidateRequests()
        val old = current
        if (old != null) {
            teardown(old)
            synchronized(lifecycleLock) {
                if (current === old) {
                    current = null
                    _state.update { it.copy(listening = false, demo = false, replay = false, fast = false, error = null) }
                }
            }
        } else {
            synchronized(lifecycleLock) {
                _state.update { it.copy(listening = false, demo = false, replay = false, fast = false, error = null) }
            }
        }
        stopForegroundService()
    }

    /** True when [requestId] is still the latest receiver command. */
    internal fun isActiveReceiverRequest(requestId: Long): Boolean =
        requestId != 0L && activeRequest == requestId

    /** True while a capture session (mic or demo) is active. */
    internal fun hasActiveSession(): Boolean = current?.running == true

    /**
     * Used by the service when it cannot start foreground capture (permission
     * revoked, startForeground failure). Reports the error and tears down.
     */
    internal fun reportServiceError(message: String) {
        val old = current
        if (old != null && !old.demo) {
            wantsCapture = false
            invalidateRequests()
            teardown(old)
            synchronized(lifecycleLock) {
                if (current === old) current = null
            }
        }
        setError(message)
    }

    // --------------------------------------------------------------- demo helpers

    private fun demoAssetExists(context: Context, asset: String): Boolean = try {
        context.assets.list("")?.contains(asset) == true
    } catch (t: Throwable) {
        false
    }

    // ------------------------------------------------------------- capture (mic)

    private data class OpenedMic(val record: AudioRecord, val sampleRate: Int)

    private data class FetchedImage(val seq: Long, val argb: IntArray)

    private data class NativeStatus(
        val phase: String,
        val auto: Boolean,
        val modeId: Int,
        val modeName: String,
        val progress: Float,
        val rows: Int,
        val totalRows: Int,
        val width: Int,
        val height: Int,
        val imageSeq: Long,
        val completedSeq: Long,
        val lastComplete: Boolean,
        val elapsedMs: Long,
        val levelDb: Float,
        val snrDb: Float,
        val error: String,
        val spectrum: FloatArray,
        val waveform: FloatArray,
    ) {
        val isError: Boolean get() = phase == "error"
    }

    @SuppressLint("MissingPermission")
    private fun captureLoopMic(session: RxSession) {
        try {
            // Never open the microphone while TX audio is still playing.
            if (!TransmitController.awaitIdle(3000)) {
                if (session.running) failSession(session, "音频输出仍在播放，无法开始守听。")
                return
            }
            if (!session.running) return

            val opened = openMic(session)
            session.audioRecord = opened.record
            if (!session.running) {
                // The stop path may have already passed its release step; release here too.
                runCatching { opened.record.release() }
                session.audioRecord = null
                return
            }

            val handle = try {
                SstvNative.createReceiver(opened.sampleRate, session.modeId)
            } catch (t: Throwable) {
                0L
            }
            if (handle == 0L) {
                if (session.running) {
                    failSession(
                        session,
                        if (!SstvNative.available) {
                            "原生解码库不可用。"
                        } else if (session.modeId == SSDV_MODE_ID) {
                            "无法初始化 SSDV 解码器（需 48 kHz 音频）。"
                        } else {
                            "无法初始化 SSTV 解码器。"
                        },
                    )
                }
                return
            }
            var destroyedImmediately = false
            synchronized(session.nativeLock) {
                if (!session.running) {
                    runCatching { SstvNative.destroyReceiver(handle) }
                    destroyedImmediately = true
                } else {
                    session.handle = handle
                }
            }
            if (destroyedImmediately) return

            startPoller(session)
            maybeStartRecorder(session, "rx", opened.sampleRate)

            val chunk = maxOf(256, opened.sampleRate / 50) // 20 ms
            val buffer = ShortArray(chunk)
            while (session.running) {
                val n = try {
                    opened.record.read(buffer, 0, chunk, AudioRecord.READ_BLOCKING)
                } catch (t: Throwable) {
                    if (session.running) failSession(session, "麦克风读取失败。")
                    return
                }
                if (!session.running) break
                if (n < 0) {
                    failSession(session, "麦克风读取失败（$n）。")
                    return
                }
                if (n == 0) continue
                session.recorder?.write(buffer, n)
                var feedFailure: String? = null
                synchronized(session.nativeLock) {
                    val h = session.handle
                    if (h != 0L && session.running) {
                        try {
                            SstvNative.feed(h, buffer, n)
                        } catch (t: Throwable) {
                            feedFailure = "解码器输入失败。"
                        }
                    }
                }
                val failure = feedFailure
                if (failure != null) {
                    failSession(session, failure)
                    return
                }
            }
        } catch (t: Throwable) {
            if (session.running) {
                val message = if (t is SecurityException) {
                    "未授予麦克风权限，无法开始守听。"
                } else {
                    "音频采集失败。"
                }
                failSession(session, message)
            }
        } finally {
            // Finalise every microphone session. This was the missing call that
            // made "守听没有录音": .wav.part files were written but never closed
            // or renamed into the recordings list. Listening recordings are kept
            // even when no image was decoded, so they can be reviewed later.
            closeRecorder(session, alwaysKeep = true)
            if (session.running && !session.failed) {
                failSession(session, "音频采集中断。")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openMic(session: RxSession): OpenedMic {
        val context = session.appContext
        val settings = SettingsStore.settings.value
        val preferred: AudioDeviceInfo? = AudioDevices.inputDevice(context, settings.rxInputDeviceId)

        val sources = ArrayList<Int>(2)
        if (settings.preferUnprocessed) sources.add(MediaRecorder.AudioSource.UNPROCESSED)
        sources.add(MediaRecorder.AudioSource.MIC)

        val rates = intArrayOf(SAMPLE_RATE_PRIMARY, SAMPLE_RATE_FALLBACK)

        // Try the preferred device first, then fall back to the system default if
        // it has gone away or cannot be opened.
        val deviceAttempts = ArrayList<AudioDeviceInfo?>(2)
        if (preferred != null) deviceAttempts.add(preferred)
        deviceAttempts.add(null)

        var lastError: Throwable? = null
        for (device in deviceAttempts) {
            for (source in sources) {
                for (rate in rates) {
                    if (!session.running) throw InterruptedException("采集已取消")
                    var record: AudioRecord? = null
                    try {
                        val minBuffer = AudioRecord.getMinBufferSize(
                            rate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                        )
                        val chunkBytes = (rate / 50) * 2
                        val bufferBytes = maxOf(if (minBuffer > 0) minBuffer else 0, chunkBytes * 4)
                        val format = AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                        val builder = AudioRecord.Builder()
                            .setAudioSource(source)
                            .setAudioFormat(format)
                            .setBufferSizeInBytes(bufferBytes)
                        record = builder.build()
                        if (device != null) {
                            runCatching { record.setPreferredDevice(device) }
                        }
                        if (record.state != AudioRecord.STATE_INITIALIZED) {
                            throw IllegalStateException("AudioRecord 未初始化")
                        }
                        record.startRecording()
                        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                            throw IllegalStateException("无法开始录音")
                        }
                        return OpenedMic(record, rate)
                    } catch (t: Throwable) {
                        lastError = t
                        runCatching { record?.release() }
                        if (t is SecurityException) throw t
                    }
                }
            }
        }
        throw IllegalStateException("无法打开麦克风：${lastError?.message ?: "未知错误"}", lastError)
    }

    // ------------------------------------------------------------ capture (demo)

    @SuppressLint("MissingPermission")
    private fun captureLoopDemo(session: RxSession) {
        var input: InputStream? = null
        try {
            if (!TransmitController.awaitIdle(3000)) {
                if (session.running) {
                    failSession(
                        session,
                        when {
                            session.fast -> "音频输出仍在播放，无法开始快速解码。"
                            session.replay -> "音频输出仍在播放，无法开始回放。"
                            else -> "音频输出仍在播放，无法开始演示。"
                        },
                    )
                }
                return
            }
            if (!session.running) return

            val playback = session.playbackFile
            val demoAsset = if (session.modeId == SSDV_MODE_ID) SSDV_DEMO_ASSET else DEMO_ASSET
            input = BufferedInputStream(
                if (playback != null) FileInputStream(playback) else session.appContext.assets.open(demoAsset),
                1 shl 16,
            )
            val buffered = input
            val data = DataInputStream(buffered)
            val header = WavIo.readHeader(data)
            val sampleRate = header.sampleRate
            val channels = header.channels

            val handle = try {
                SstvNative.createReceiver(sampleRate, session.modeId)
            } catch (t: Throwable) {
                0L
            }
            if (handle == 0L) {
                if (session.running) {
                    failSession(
                        session,
                        if (!SstvNative.available) {
                            "原生解码库不可用。"
                        } else if (session.modeId == SSDV_MODE_ID) {
                            "无法初始化 SSDV 解码器（需 48 kHz 音频）。"
                        } else {
                            "无法初始化 SSTV 解码器。"
                        },
                    )
                }
                return
            }
            var destroyedImmediately = false
            synchronized(session.nativeLock) {
                if (!session.running) {
                    runCatching { SstvNative.destroyReceiver(handle) }
                    destroyedImmediately = true
                } else {
                    session.handle = handle
                }
            }
            if (destroyedImmediately) return

            startPoller(session)
            if (!session.replay) maybeStartRecorder(session, "dm", sampleRate)

            val samplesPerChunk = maxOf(64, sampleRate / 50) // 20 ms of audio
            val frameBytes = channels * 2
            val byteBuffer = ByteArray(samplesPerChunk * frameBytes)
            val out = ShortArray(samplesPerChunk)
            var remaining = header.dataBytes
            var chunkIndex = 0L
            val startNanos = System.nanoTime()
            // 20 ms of audio every 10 ms of wall time = 2× real time. Fast
            // decode (session.fast) feeds as quickly as native back-pressure
            // allows, with no wall-clock pacing.
            val periodNanos = 20_000_000L / DEMO_SPEED_FACTOR

            while (session.running && remaining > 0L) {
                val wantFrames = minOf(remaining, byteBuffer.size.toLong()).toInt() / frameBytes
                if (wantFrames <= 0) break
                val targetBytes = wantFrames * frameBytes
                var readBytes = 0
                var eof = false
                while (readBytes < targetBytes) {
                    val n = data.read(byteBuffer, readBytes, targetBytes - readBytes)
                    if (n < 0) {
                        eof = true
                        break
                    }
                    if (n == 0) continue
                    readBytes += n
                }
                if (readBytes <= 0) break
                remaining -= readBytes
                val frames = readBytes / frameBytes
                if (channels == 1) {
                    for (i in 0 until frames) {
                        val lo = byteBuffer[2 * i].toInt() and 0xFF
                        val hi = byteBuffer[2 * i + 1].toInt()
                        out[i] = ((hi shl 8) or lo).toShort()
                    }
                } else {
                    for (i in 0 until frames) {
                        val l = (byteBuffer[4 * i + 1].toInt() shl 8) or (byteBuffer[4 * i].toInt() and 0xFF)
                        val r = (byteBuffer[4 * i + 3].toInt() shl 8) or (byteBuffer[4 * i + 2].toInt() and 0xFF)
                        out[i] = ((l + r) / 2).toShort()
                    }
                }
                if (session.recorder != null) session.recorder?.write(out, frames)
                var feedFailure: String? = null
                synchronized(session.nativeLock) {
                    val h = session.handle
                    if (h != 0L && session.running) {
                        try {
                            SstvNative.feed(h, out, frames)
                        } catch (t: Throwable) {
                            feedFailure = "解码器输入失败。"
                        }
                    }
                }
                val failure = feedFailure
                if (failure != null) {
                    failSession(session, failure)
                    return
                }
                if (eof) break
                if (!session.fast) {
                    chunkIndex++
                    val targetNanos = startNanos + chunkIndex * periodNanos
                    if (!sleepUntil(targetNanos, session)) break
                }
            }
            if (!session.running) return

            // Digital modes finalise on end-of-stream: soundmodem flush +
            // current image becomes PARTIAL when no EOI packet arrived.
            if (session.modeId == SSDV_MODE_ID) {
                synchronized(session.nativeLock) {
                    val finishHandle = session.handle
                    if (finishHandle != 0L && session.running) {
                        runCatching { SstvNative.finish(finishHandle) }
                    }
                }
            }

            if (session.fast) {
                // The native squelch watches raw input, not decoder position.
                // Enqueueing the silence tail at full speed while the decoder is
                // still catching up makes the squelch close the image as PARTIAL
                // before the final ImageEnd. Let the decoder reach the last real
                // row first; the paced tail below then only flushes the final row
                // and the completion event.
                val drainDeadline = System.nanoTime() + FAST_DRAIN_TIMEOUT_MS * 1_000_000L
                while (session.running && session.completedObservedSeq <= 0L && System.nanoTime() < drainDeadline) {
                    val snapshot = _state.value
                    if (snapshot.completedSeq > 0L ||
                        snapshot.phase == RxPhase.COMPLETE ||
                        snapshot.phase == RxPhase.INCOMPLETE ||
                        snapshot.progress >= 0.999f
                    ) {
                        break
                    }
                    try {
                        Thread.sleep(10)
                    } catch (e: InterruptedException) {
                        break
                    }
                }
            }
            if (!session.running) return

            // Feed a short silence tail at the same 2x pace (including fast
            // decode, after the drain wait). A completed image
            // ignores it; a truncated stream closes as "incomplete" after the
            // receiver's ~1.5 s low-signal detector, so the demo always ends with
            // an ImageEnd (and its auto-save) instead of stopping on a partial
            // frame with no completion event.
            val silenceChunks = (DEMO_SILENCE_TAIL_MS * sampleRate / 1000L) / samplesPerChunk + 1
            val silence = ShortArray(samplesPerChunk)
            var silenceIndex = 0L
            val silenceStart = System.nanoTime()
            while (session.running && silenceIndex < silenceChunks && session.completedObservedSeq <= 0L) {
                var silenceFailure: String? = null
                synchronized(session.nativeLock) {
                    val h = session.handle
                    if (h != 0L && session.running) {
                        try {
                            SstvNative.feed(h, silence, samplesPerChunk)
                        } catch (t: Throwable) {
                            silenceFailure = "解码器输入失败。"
                        }
                    }
                }
                val failure = silenceFailure
                if (failure != null) {
                    failSession(session, failure)
                    return
                }
                silenceIndex++
                if (!sleepUntil(silenceStart + silenceIndex * periodNanos, session)) break
            }
            if (!session.running) return

            // The decoder emits ImageEnd for the final samples as they are fed;
            // keep polling for a short grace period so the completed image and its
            // auto-save are not lost when the capture thread tears the handle down.
            val graceMs = if (session.fast) FAST_COMPLETION_GRACE_MS else DEMO_COMPLETION_GRACE_MS
            val deadline = System.nanoTime() + graceMs * 1_000_000L
            while (session.running && session.completedObservedSeq <= 0L && System.nanoTime() < deadline) {
                try {
                    Thread.sleep(20)
                } catch (e: InterruptedException) {
                    break
                }
            }
            if (session.running) {
                // Give the poller a beat to finish the save that follows the
                // completedSeq transition (teardown below joins it anyway).
                try {
                    Thread.sleep(40)
                } catch (e: InterruptedException) {
                    // fall through to finish
                }
            }
            finishDemoSession(session)
        } catch (e: InterruptedException) {
            // Stopped from another thread.
        } catch (t: Throwable) {
            if (session.running) {
                failSession(
                    session,
                    when {
                        session.fast -> "快速解码失败，请重试。"
                        session.replay -> "回放失败，请重试。"
                        else -> "演示信号播放失败。"
                    },
                )
            }
        } finally {
            runCatching { input?.close() }
            closeRecorder(session)
            if (session.running && !session.failed) {
                failSession(
                    session,
                    when {
                        session.fast -> "快速解码已结束。"
                        session.replay -> "回放已结束。"
                        else -> "演示信号已结束。"
                    },
                )
            }
        }
    }

    /** Starts automatic recording when enabled; replay sessions are never recorded again. */
    private fun maybeStartRecorder(session: RxSession, prefix: String, sampleRate: Int) {
        if (session.replay || session.fast) return
        if (!SettingsStore.settings.value.autoRecord) return
        session.recorder = RecordingStore.newRecorder(session.appContext, prefix, sampleRate)
    }

    /**
     * Finalise the recording. Microphone listening sessions pass [alwaysKeep]
     * so any captured WAV survives even without a decoded image; demos keep a
     * recording only when an image was seen. Replay/fast-decode sessions never
     * create a recorder.
     */
    private fun closeRecorder(session: RxSession, alwaysKeep: Boolean = false) {
        val recorder = session.recorder
        session.recorder = null
        if (recorder != null) {
            runCatching { recorder.close(keep = alwaysKeep || session.sawImage, modeId = session.modeId) }
        }
    }

    private fun sleepUntil(targetNanos: Long, session: RxSession): Boolean {
        while (session.running) {
            val remaining = targetNanos - System.nanoTime()
            if (remaining <= 0L) return true
            val sleepMs = minOf(remaining / 1_000_000L, 5L).coerceAtLeast(1L)
            try {
                Thread.sleep(sleepMs)
            } catch (e: InterruptedException) {
                return false
            }
        }
        return false
    }

    private fun finishDemoSession(session: RxSession) {
        teardown(session)
        synchronized(lifecycleLock) {
            if (current === session) {
                current = null
                wantsCapture = false
                // A finished demo/replay keeps its final phase/frame and reports
                // no error. `demo`/`replay` stay so a manual save can label the
                // source correctly; starting any new capture replaces this state.
                _state.update { it.copy(listening = false, error = null) }
            }
        }
    }

    // ---------------------------------------------------------------- poller

    private fun startPoller(session: RxSession) {
        val thread = Thread(
            { pollLoop(session) },
            when {
                session.fast -> "sstv-fast-poller"
                session.replay -> "sstv-replay-poller"
                session.demo -> "sstv-demo-poller"
                else -> "sstv-rx-poller"
            },
        )
        thread.isDaemon = true
        session.pollThread = thread
        try {
            thread.start()
        } catch (t: Throwable) {
            failSession(session, "无法启动状态轮询。")
        }
    }

    private fun pollLoop(session: RxSession) {
        try {
            while (session.running) {
                pollOnce(session)
                if (!session.running) break
                try {
                    Thread.sleep(POLL_INTERVAL_MS)
                } catch (e: InterruptedException) {
                    break
                }
            }
        } catch (t: Throwable) {
            if (session.running) failSession(session, "接收状态更新失败。")
        }
    }

    private fun pollOnce(session: RxSession) {
        val raw: String = try {
            synchronized(session.nativeLock) {
                val handle = session.handle
                if (handle == 0L || !session.running) return
                SstvNative.status(handle)
            }
        } catch (t: Throwable) {
            if (session.running) failSession(session, "读取解码状态失败。")
            return
        }
        val status = parseStatus(raw, session) ?: run {
            if (session.running) failSession(session, "解码器返回了无法解析的状态。")
            return
        }
        if (status.isError) {
            if (session.running) {
                failSession(session, localizeError(status.error))
            }
            return
        }

        val resolvedModeId = if (status.modeId in 1..21) status.modeId else 0
        val resolvedModeName: String? = when {
            resolvedModeId != 0 -> ModeCatalog.name(resolvedModeId)
            status.modeName.isNotBlank() -> status.modeName
            else -> null
        }
        val phase = when (status.phase) {
            "image" -> RxPhase.IMAGE
            "complete" -> RxPhase.COMPLETE
            "incomplete" -> RxPhase.INCOMPLETE
            else -> RxPhase.IDLE
        }
        if (phase != RxPhase.IDLE || status.imageSeq > 0L) {
            session.sawImage = true
        }

        synchronized(lifecycleLock) {
            if (current !== session || !session.running) return
            _state.update {
                it.copy(
                    listening = true,
                    demo = session.demo,
                    replay = session.replay,
                    fast = session.fast,
                    phase = phase,
                    auto = status.auto,
                    modeId = resolvedModeId,
                    modeName = resolvedModeName,
                    progress = status.progress.coerceIn(0f, 1f),
                    rows = status.rows.coerceAtLeast(0),
                    totalRows = status.totalRows.coerceAtLeast(0),
                    width = status.width.coerceAtLeast(0),
                    height = status.height.coerceAtLeast(0),
                    completedSeq = status.completedSeq,
                    lastComplete = status.lastComplete,
                    levelDb = if (status.levelDb.isFinite()) status.levelDb else -120f,
                    snrDb = if (status.snrDb.isFinite()) status.snrDb.coerceAtLeast(0f) else 0f,
                    elapsedMs = status.elapsedMs.coerceAtLeast(0L),
                    error = if (status.error.isBlank()) null else localizeError(status.error),
                    // Fresh arrays every poll so the waterfall/scope update live.
                    spectrum = status.spectrum,
                    waveform = status.waveform,
                )
            }
        }

        val imageSeqChanged = status.imageSeq > session.lastImageSeq
        val completedChanged = status.completedSeq > session.lastCompletedSeq
        if (!imageSeqChanged && !completedChanged) return

        var fetched: FetchedImage? = null
        if (status.width > 0 && status.height > 0) {
            fetched = fetchImage(session, status.width, status.height)
        }
        session.lastImageSeq = maxOf(session.lastImageSeq, status.imageSeq)

        if (fetched != null) {
            val frame = ReceivedFrame(
                seq = fetched.seq,
                width = status.width,
                height = status.height,
                argb = fetched.argb,
            )
            synchronized(lifecycleLock) {
                if (current === session && session.running) {
                    _frame.value = frame
                }
            }
        } else if (imageSeqChanged) {
            // The native side cleared its image (setMode, ImageStart without a
            // readable buffer, ...). Never keep publishing a stale frame.
            synchronized(lifecycleLock) {
                if (current === session && session.running) {
                    _frame.value = null
                }
            }
        }

        if (completedChanged) {
            if (fetched != null && status.modeId in 1..21) {
                val modeName = resolvedModeName ?: ModeCatalog.name(status.modeId)
                val source = when {
                    session.fast -> "FILE"
                    session.replay -> "REPLAY"
                    session.demo -> "DEMO"
                    else -> "RX"
                }
                val autoSaved = SettingsStore.settings.value.autoSave
                if (autoSaved) {
                    ArchiveStore.saveImage(
                        context = session.appContext,
                        width = status.width,
                        height = status.height,
                        argb = fetched.argb,
                        modeId = status.modeId,
                        modeName = modeName,
                        complete = status.lastComplete,
                        durationMs = status.elapsedMs,
                        snrDb = status.snrDb,
                        source = source,
                    )
                }
                val snapshot = ReceivedImage(
                    frame = ReceivedFrame(
                        seq = fetched.seq,
                        width = status.width,
                        height = status.height,
                        argb = fetched.argb,
                    ),
                    modeId = status.modeId,
                    modeName = modeName,
                    complete = status.lastComplete,
                    durationMs = status.elapsedMs,
                    snrDb = status.snrDb,
                    source = source,
                    autoSaved = autoSaved,
                )
                synchronized(lifecycleLock) {
                    if (current === session && session.running) {
                        _sessionImages.update { (it + snapshot).takeLast(SESSION_IMAGE_LIMIT) }
                    }
                }
            }
            session.lastCompletedSeq = status.completedSeq
            session.completedObservedSeq = status.completedSeq
        }
    }

    /**
     * Copies the current image into a buffer sized from the last status read.
     * -1 (no image / cleared) and -2 (resolution changed between the status and
     * image calls) are not failures: imageSeq changed too, so the next poll
     * re-reads status, reallocates and retries. Returns null in those cases.
     */
    private fun fetchImage(session: RxSession, width: Int, height: Int): FetchedImage? {
        if (width <= 0 || height <= 0) return null
        val pixels = width.toLong() * height.toLong()
        if (pixels <= 0L || pixels > MAX_PIXELS) return null
        val out = IntArray(pixels.toInt())
        val seq = try {
            synchronized(session.nativeLock) {
                val handle = session.handle
                if (handle == 0L || !session.running) return null
                SstvNative.image(handle, out)
            }
        } catch (t: Throwable) {
            if (session.running) failSession(session, "读取图像失败。")
            return null
        }
        return if (seq >= 0L) FetchedImage(seq, out) else null
    }

    private fun parseStatus(raw: String, session: RxSession): NativeStatus? {
        return try {
            val o = JSONObject(raw)
            NativeStatus(
                phase = o.optString("phase", "idle"),
                auto = o.optBoolean("auto", session.modeId == 0),
                modeId = o.optInt("modeId", 0),
                modeName = o.optString("modeName", ""),
                progress = o.optDouble("progress", 0.0).toFloat(),
                rows = o.optInt("rows", 0),
                totalRows = o.optInt("totalRows", 0),
                width = o.optInt("width", 0),
                height = o.optInt("height", 0),
                imageSeq = o.optLong("imageSeq", 0L),
                completedSeq = o.optLong("completedSeq", 0L),
                lastComplete = o.optBoolean("lastComplete", false),
                elapsedMs = o.optLong("elapsedMs", 0L),
                levelDb = o.optDouble("levelDb", -120.0).toFloat(),
                snrDb = o.optDouble("snrDb", 0.0).toFloat(),
                error = o.optString("error", ""),
                spectrum = parseFloatArray(o, "spectrum", SPECTRUM_BINS),
                waveform = parseFloatArray(o, "waveform", WAVEFORM_POINTS),
            )
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * Parses a JSON number array into a FloatArray. Missing/empty arrays yield
     * an empty array; a shorter array is passed through as-is (partial data is
     * tolerated); non-finite entries become 0. At most [limit] values are kept.
     */
    private fun parseFloatArray(o: JSONObject, key: String, limit: Int): FloatArray {
        return try {
            val array = o.optJSONArray(key) ?: return FloatArray(0)
            val size = minOf(array.length(), limit)
            if (size <= 0) return FloatArray(0)
            FloatArray(size) { i ->
                val value = array.optDouble(i, 0.0)
                if (value.isFinite()) value.toFloat() else 0f
            }
        } catch (t: Throwable) {
            FloatArray(0)
        }
    }

    // ------------------------------------------------------------- lifecycle

    private class RxSession(
        val demo: Boolean,
        initialModeId: Int,
        val appContext: Context,
    ) {
        @Volatile
        var modeId: Int = initialModeId
        @Volatile var replay: Boolean = false
        @Volatile var fast: Boolean = false
        @Volatile var playbackFile: File? = null
        @Volatile var sawImage: Boolean = false
        @Volatile var recorder: SessionRecorder? = null
        val nativeLock = Any()
        val teardownLock = Any()
        @Volatile var running: Boolean = true
        @Volatile var handle: Long = 0L
        @Volatile var audioRecord: AudioRecord? = null
        @Volatile var captureThread: Thread? = null
        @Volatile var pollThread: Thread? = null
        @Volatile var lastImageSeq: Long = -1L
        @Volatile var lastCompletedSeq: Long = 0L
        @Volatile var completedObservedSeq: Long = 0L
        @Volatile var teardownStarted: Boolean = false
        @Volatile var failed: Boolean = false
    }

    /**
     * Stops and releases one session. Safe to call from any thread (including
     * the capture or poller thread itself) and idempotent.
     */
    private fun teardown(session: RxSession) {
        synchronized(session.teardownLock) {
            if (session.teardownStarted) return
            session.teardownStarted = true
            session.running = false
            // Unblock a pending AudioRecord.read() before joining the capture thread.
            runCatching { session.audioRecord?.stop() }
            val capture = session.captureThread
            val poller = session.pollThread
            if (capture != null && capture !== Thread.currentThread()) capture.interrupt()
            if (poller != null && poller !== Thread.currentThread()) poller.interrupt()
            if (capture != null && capture !== Thread.currentThread()) joinQuietly(capture, 1500)
            if (poller != null && poller !== Thread.currentThread()) joinQuietly(poller, 1500)
            val handle = session.handle
            session.handle = 0L
            if (handle != 0L) {
                runCatching { SstvNative.destroyReceiver(handle) }
            }
            runCatching { session.audioRecord?.release() }
            session.audioRecord = null
        }
    }

    private fun joinQuietly(thread: Thread, timeoutMs: Long) {
        try {
            thread.join(timeoutMs)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun failSession(session: RxSession, message: String) {
        Log.w(TAG, "receive session stopped: $message")
        session.failed = true
        val wasCurrent = current === session
        if (wasCurrent) {
            wantsCapture = false
            invalidateRequests()
        }
        teardown(session)
        var stopService = false
        synchronized(lifecycleLock) {
            if (current === session) {
                current = null
                _state.update {
                    it.copy(
                        listening = false,
                        demo = false,
                        replay = false,
                        fast = false,
                        phase = RxPhase.IDLE,
                        error = message,
                    )
                }
                stopService = !session.demo
            }
        }
        if (stopService) stopForegroundService()
    }

    private fun stopCurrentSession(
        clearError: Boolean,
        stopService: Boolean,
        onlyIfDemo: Boolean? = null,
    ) {
        val old = current
        if (old == null) {
            synchronized(lifecycleLock) {
                _state.update {
                    it.copy(
                        listening = false,
                        demo = false,
                        replay = false,
                        fast = false,
                        error = if (clearError) null else it.error,
                    )
                }
            }
            if (stopService) stopForegroundService()
            return
        }
        if (onlyIfDemo != null && old.demo != onlyIfDemo) return
        teardown(old)
        val wasCurrent = synchronized(lifecycleLock) {
            if (current === old) {
                current = null
                _state.update {
                    it.copy(
                        listening = false,
                        demo = false,
                        replay = false,
                        fast = false,
                        error = if (clearError) null else it.error,
                    )
                }
                true
            } else {
                false
            }
        }
        if (wasCurrent && stopService) stopForegroundService()
    }

    private fun setError(message: String) {
        Log.w(TAG, "receive error: $message")
        wantsCapture = false
        invalidateRequests()
        synchronized(lifecycleLock) {
            _state.update {
                it.copy(
                    listening = false,
                    demo = false,
                    phase = RxPhase.IDLE,
                    error = message,
                )
            }
        }
    }

    private fun stopForegroundService() {
        val app = appContext ?: return
        runCatching { app.stopService(Intent(app, ReceiverService::class.java)) }
    }

    private fun nextRequest(): Long = synchronized(requestLock) {
        requestCounter += 1L
        activeRequest = requestCounter
        requestCounter
    }

    private fun invalidateRequests() {
        synchronized(requestLock) {
            requestCounter += 1L
            activeRequest = requestCounter
        }
    }

    private fun hasMicPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun normalizeMode(modeId: Int): Int = if (modeId in 0..21) modeId else 0

    /**
     * Native status/error strings are English diagnostics; the UI shows
     * [ReceiverState.error] verbatim, so known internal errors are mapped to
     * short Chinese copy. Unrecognized strings fall back to a generic message.
     */
    private fun localizeError(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return "解码器错误。"
        return when {
            text.contains("not keeping up", ignoreCase = true) -> "解码速度跟不上，已丢弃部分音频。"
            text.contains("not available", ignoreCase = true) -> "解码器不可用。"
            text.contains("failed unexpectedly", ignoreCase = true) -> "解码器线程异常退出。"
            text.contains("internal error", ignoreCase = true) -> "读取解码状态失败。"
            text.contains("invalid receiver mode", ignoreCase = true) -> "无效的接收模式。"
            text.contains("receiver is not", ignoreCase = true) -> "解码器不可用。"
            // Already Chinese (or another non-Latin message): show it as-is.
            text.any { it.code > 0x2E80 } -> text
            else -> "解码器错误。"
        }
    }
}
