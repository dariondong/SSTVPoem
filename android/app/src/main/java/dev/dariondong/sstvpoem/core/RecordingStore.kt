package dev.dariondong.sstvpoem.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.RandomAccessFile

/** One finished receive recording on disk (WAV PCM16, the audio fed to the decoder). */
data class RecordingItem(
    val fileName: String,
    val file: File,
    val createdAtMs: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val sampleRate: Int,
    val source: String,
    /** Receive mode used by the session: 0 = Auto/VIS, 1..21 = a fixed mode. */
    val modeId: Int = 0,
)

/**
 * Store and session recorder for received audio.
 *
 * When "接收时自动录音" is enabled, [ReceiverController] streams every sample it
 * feeds to the decoder into a `.wav.part` file. Microphone listening sessions
 * are always finalised and kept, even when no image was decoded, so a quiet
 * band or a missed VIS can still be reviewed and re-decoded. Demo sessions are
 * kept only when an image was seen; replay/fast-decode sessions are never
 * recorded. A recording can be replayed (2× real time) or fast-decoded from
 * 档案 → 录音, with VIS/leader audio intact. Recordings are never uploaded and
 * are stored in `filesDir/recordings/`.
 */
object RecordingStore {

    private const val DIR = "recordings"
    private val lock = Any()

    private val _items = MutableStateFlow<List<RecordingItem>>(emptyList())
    val items: StateFlow<List<RecordingItem>> = _items.asStateFlow()

    fun init(context: Context) {
        val app = context.applicationContext
        val dir = directory(app)
        // Drop partial recordings left by a killed process.
        runCatching { dir.listFiles()?.forEach { f -> if (f.name.endsWith(".part")) f.delete() } }
        refresh(app)
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        val dir = directory(app)
        val found = ArrayList<RecordingItem>()
        runCatching {
            dir.listFiles()?.forEach { file ->
                if (!file.isFile || !file.name.endsWith(".wav")) return@forEach
                try {
                    val header = file.inputStream().buffered().use { WavIo.readHeader(it) }
                    val bytesPerSecond = header.sampleRate.toLong() * header.channels * (header.bitsPerSample / 8)
                    val duration = if (bytesPerSecond > 0L) header.dataBytes * 1000L / bytesPerSecond else 0L
                    found += RecordingItem(
                        fileName = file.name,
                        file = file,
                        createdAtMs = file.lastModified(),
                        durationMs = duration,
                        sizeBytes = file.length(),
                        sampleRate = header.sampleRate,
                        source = if (file.name.startsWith("dm_")) "DEMO" else "RX",
                        modeId = readMode(file),
                    )
                } catch (t: Throwable) {
                    // Not a usable WAV: ignore rather than breaking the whole list.
                }
            }
        }
        val sorted = found.sortedByDescending { it.createdAtMs }
        synchronized(lock) { _items.value = sorted }
    }

    fun delete(context: Context, item: RecordingItem) {
        runCatching { item.file.delete() }
        runCatching { modeFile(item.file).delete() }
        refresh(context)
    }

    /**
     * Persist the decode mode for a recording. Called when a clip decode picks
     * a mode other than the inherited one, so later fast/replay use the same
     * choice without an always-visible mode selector.
     */
    fun setMode(context: Context, fileName: String, modeId: Int) {
        val file = File(directory(context.applicationContext), fileName)
        if (!file.isFile) return
        runCatching { modeFile(file).writeText(modeId.coerceIn(0, 21).toString()) }
        refresh(context)
    }

    internal fun writeMode(file: File, modeId: Int) {
        runCatching { modeFile(file).writeText(modeId.coerceIn(0, 21).toString()) }
    }

    private fun readMode(wav: File): Int =
        runCatching { modeFile(wav).readText().trim().toInt() }.getOrDefault(0).coerceIn(0, 21)

    private fun modeFile(wav: File): File = File(wav.parentFile, "${wav.name}.mode")

    fun clear(context: Context) {
        val dir = directory(context.applicationContext)
        runCatching { dir.listFiles()?.forEach { if (it.isFile) it.delete() } }
        refresh(context)
    }

    /** Create a recorder writing `prefix_...wav.part`; null if the directory can't be created. */
    fun newRecorder(context: Context, prefix: String, sampleRate: Int): SessionRecorder? {
        return try {
            val app = context.applicationContext
            val dir = directory(app).apply { mkdirs() }
            var finalName = "${prefix}_${System.currentTimeMillis()}_${sampleRate}.wav"
            var suffix = 2
            while (File(dir, finalName).exists()) {
                finalName = "${prefix}_${System.currentTimeMillis()}_${sampleRate}_${suffix++}.wav"
            }
            val finalFile = File(dir, finalName)
            SessionRecorder(app, File(dir, "$finalName.part"), finalFile, sampleRate)
        } catch (t: Throwable) {
            null
        }
    }

    private fun directory(context: Context): File = File(context.filesDir, DIR)
}

/**
 * Streaming WAV writer. A failed write never breaks reception: the recorder
 * disables itself and the file is discarded at close.
 */
class SessionRecorder internal constructor(
    private val appContext: Context,
    private val partFile: File,
    private val finalFile: File,
    private val sampleRate: Int,
) {
    private val lock = Any()
    private var raf: RandomAccessFile? = null
    private var dataBytes: Long = 0L
    private var failed: Boolean = false
    private var closed: Boolean = false
    private var started: Boolean = false

    /** Open/write the first header. Kept lazy so creation never throws into capture. */
    private fun ensureOpen(): Boolean {
        if (started) return raf != null
        started = true
        return try {
            val file = RandomAccessFile(partFile, "rw")
            file.setLength(0)
            WavIo.writeHeader(file, 0L, sampleRate, 1, 16)
            raf = file
            true
        } catch (t: Throwable) {
            failed = true
            raf = null
            false
        }
    }

    fun write(samples: ShortArray, count: Int) {
        if (count <= 0) return
        synchronized(lock) {
            if (closed || failed) return
            if (!ensureOpen()) return
            try {
                val file = raf ?: return
                val bytes = ByteArray(count * 2)
                var offset = 0
                for (i in 0 until count) {
                    val value = samples[i].toInt()
                    bytes[offset++] = (value and 0xFF).toByte()
                    bytes[offset++] = ((value shr 8) and 0xFF).toByte()
                }
                file.write(bytes)
                dataBytes += bytes.size
            } catch (t: Throwable) {
                failed = true
            }
        }
    }

    /**
     * Finish the recording. [keep] must be true only when the session saw at
     * least one image; otherwise the partial file is deleted. Refreshes
     * [RecordingStore] after renaming the finished WAV.
     */
    fun close(keep: Boolean, modeId: Int = 0) {
        val keepIt: Boolean
        val finalised: Boolean
        synchronized(lock) {
            if (closed) return
            closed = true
            val file = raf
            var headerWritten = false
            if (file != null) {
                try {
                    if (!failed && dataBytes > 0L) {
                        WavIo.writeHeader(file, dataBytes, sampleRate, 1, 16)
                        file.fd.sync()
                        headerWritten = true
                    }
                } catch (t: Throwable) {
                    // fall through: delete the partial
                }
                runCatching { file.close() }
            }
            raf = null
            finalised = headerWritten && !failed
            keepIt = keep && finalised
            if (keepIt) {
                if (finalFile.exists()) finalFile.delete()
                runCatching { partFile.renameTo(finalFile) }
                if (!finalFile.exists()) {
                    // rename failed (rare); fall back to copy
                    runCatching { partFile.copyTo(finalFile, overwrite = true) }
                }
            }
            if (!keepIt || !finalFile.exists()) {
                runCatching { partFile.delete() }
                if (!keepIt) runCatching { finalFile.delete() }
            } else {
                runCatching { partFile.delete() }
            }
        }
        if (keepIt) {
            // A recording remembers the receive mode of its session, so the
            // archive can decode it without asking for a mode every time.
            runCatching { RecordingStore.writeMode(finalFile, modeId) }
            RecordingStore.refresh(appContext)
        }
    }
}
