package dev.dariondong.sstvpoem.core

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Received-image archive: full-resolution PNG files in `filesDir/archive/` plus a
 * JSON index (`index.json`). [items] is newest-first and stays in sync with disk.
 *
 * All mutating calls are serialized; PNG encoding happens on the calling thread
 * (the RX poller or a background dispatcher). Index writes go through a temp file
 * and an atomic move, so a crash cannot leave a half-written index behind.
 */
object ArchiveStore {

    private const val ARCHIVE_DIR = "archive"
    private const val INDEX_FILE = "index.json"
    private const val INDEX_TMP = "index.json.tmp"
    private const val INDEX_VERSION = 1

    private val NEWEST_FIRST: Comparator<ArchiveItem> =
        compareByDescending<ArchiveItem> { it.createdAtEpochMs }.thenByDescending { it.id }

    private val lock = Any()

    private val _items = MutableStateFlow<List<ArchiveItem>>(emptyList())
    val items: StateFlow<List<ArchiveItem>> = _items.asStateFlow()

    private val _storageBytes = MutableStateFlow(0L)
    val storageBytes: StateFlow<Long> = _storageBytes.asStateFlow()

    @Volatile
    private var initialized: Boolean = false

    /** Loads the archive index and prunes entries whose PNG is missing. */
    fun init(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            if (initialized) return
            initialized = true
            try {
                val dir = archiveDir(app)
                if (!dir.exists()) dir.mkdirs()
                val loaded = readIndex(dir)
                val existing = loaded.filter { File(dir, it.fileName).isFile }
                if (existing.size != loaded.size) {
                    writeIndex(dir, existing)
                }
                _items.value = existing.sortedWith(NEWEST_FIRST)
                _storageBytes.value = computeStorageBytes(dir)
            } catch (t: Throwable) {
                _items.value = emptyList()
                _storageBytes.value = 0L
            }
        }
    }

    /**
     * Encodes [argb] (width*height, row-major) as a full-resolution PNG, adds it
     * to the index and returns the new item, or null on failure.
     */
    fun saveImage(
        context: Context,
        width: Int,
        height: Int,
        argb: IntArray,
        modeId: Int,
        modeName: String,
        complete: Boolean,
        durationMs: Long,
        snrDb: Float,
        source: String = "RX",
    ): ArchiveItem? {
        val app = context.applicationContext
        if (width <= 0 || height <= 0) return null
        val pixelCount = width.toLong() * height.toLong()
        if (pixelCount > Int.MAX_VALUE || argb.size < pixelCount.toInt()) return null
        synchronized(lock) {
            return try {
                val dir = archiveDir(app)
                if (!dir.exists()) dir.mkdirs()
                val now = System.currentTimeMillis()
                val base = "sstv_${now}_${modeId}"
                var file = File(dir, "$base.png")
                var suffix = 2
                while (file.exists()) {
                    file = File(dir, "${base}_${suffix}.png")
                    suffix++
                }
                val item = ArchiveItem(
                    id = file.nameWithoutExtension,
                    fileName = file.name,
                    modeId = modeId,
                    modeName = modeName.ifBlank { ModeCatalog.name(modeId) },
                    createdAtEpochMs = now,
                    width = width,
                    height = height,
                    durationMs = durationMs.coerceAtLeast(0L),
                    complete = complete,
                    snrDb = if (snrDb.isFinite()) snrDb else 0f,
                    favorite = false,
                    callsign = "",
                    frequencyMhz = "",
                    notes = "",
                    source = source.ifBlank { "RX" },
                )
                if (!writePng(file, width, height, argb)) {
                    runCatching { file.delete() }
                    return null
                }
                val next = (_items.value + item).sortedWith(NEWEST_FIRST)
                if (!writeIndex(dir, next)) {
                    runCatching { file.delete() }
                    return null
                }
                _items.value = next
                _storageBytes.value = computeStorageBytes(dir)
                item
            } catch (t: Throwable) {
                null
            }
        }
    }

    /**
     * Saves an edited copy of [source] as a new archive item, preserving its
     * call sign, frequency, notes, favourite flag and reception metadata. The
     * original file/item is untouched. Source is recorded as `EDIT`.
     */
    fun saveEdited(
        context: Context,
        source: ArchiveItem,
        width: Int,
        height: Int,
        argb: IntArray,
    ): ArchiveItem? {
        val latest = _items.value.firstOrNull { it.id == source.id } ?: source
        val saved = saveImage(
            context = context,
            width = width,
            height = height,
            argb = argb,
            modeId = latest.modeId,
            modeName = latest.modeName,
            complete = latest.complete,
            durationMs = latest.durationMs,
            snrDb = latest.snrDb,
            source = "EDIT",
        ) ?: return null
        val withMeta = saved.copy(
            favorite = latest.favorite,
            callsign = latest.callsign,
            frequencyMhz = latest.frequencyMhz,
            notes = latest.notes,
        )
        update(context, withMeta)
        return _items.value.firstOrNull { it.id == saved.id } ?: withMeta
    }

    /**
     * Updates the editable metadata (favorite, callsign, frequency, notes) of an
     * existing item. Immutable fields are taken from the stored record.
     */
    fun update(context: Context, item: ArchiveItem) {
        val app = context.applicationContext
        synchronized(lock) {
            val current = _items.value
            val index = current.indexOfFirst { it.id == item.id }
            if (index < 0) return
            val old = current[index]
            val merged = old.copy(
                favorite = item.favorite,
                callsign = item.callsign,
                frequencyMhz = item.frequencyMhz,
                notes = item.notes,
            )
            if (merged == old) return
            val next = current.toMutableList().apply { this[index] = merged }.sortedWith(NEWEST_FIRST)
            val dir = archiveDir(app)
            if (writeIndex(dir, next)) {
                _items.value = next
                _storageBytes.value = computeStorageBytes(dir)
            }
        }
    }

    /** Removes an item from the index and deletes its PNG. */
    fun delete(context: Context, item: ArchiveItem) {
        val app = context.applicationContext
        synchronized(lock) {
            val current = _items.value
            if (current.none { it.id == item.id }) return
            val next = current.filterNot { it.id == item.id }
            val dir = archiveDir(app)
            if (!writeIndex(dir, next)) return
            _items.value = next
            runCatching { File(dir, safeFileName(item.fileName)).delete() }
            _storageBytes.value = computeStorageBytes(dir)
        }
    }

    /** Deletes every archived PNG and resets the index. */
    fun clear(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            val dir = archiveDir(app)
            if (dir.exists()) {
                runCatching {
                    dir.listFiles()?.forEach { f -> if (f.isFile) f.delete() }
                }
            }
            writeIndex(dir, emptyList())
            _items.value = emptyList()
            _storageBytes.value = computeStorageBytes(dir)
        }
    }

    /** The PNG backing [item]. The file may not exist if it was deleted externally. */
    fun file(context: Context, item: ArchiveItem): File =
        File(archiveDir(context.applicationContext), safeFileName(item.fileName))

    // ------------------------------------------------------------------ internals

    private fun archiveDir(context: Context): File = File(context.filesDir, ARCHIVE_DIR)

    private fun safeFileName(name: String): String = File(name).name

    private fun computeStorageBytes(dir: File): Long {
        return try {
            // Everything in filesDir/archive (PNGs + index.json) is archive storage.
            dir.listFiles()
                ?.filter { it.isFile }
                ?.sumOf { it.length() }
                ?: 0L
        } catch (t: Throwable) {
            0L
        }
    }

    private fun writePng(file: File, width: Int, height: Int, argb: IntArray): Boolean {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        return try {
            val count = width * height
            val pixels = if (argb.size == count) argb else argb.copyOf(count)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
                FileOutputStream(tmp).use { out ->
                    val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                    runCatching { out.fd.sync() }
                    if (!ok) throw IllegalStateException("PNG 编码失败")
                }
            } finally {
                bitmap.recycle()
            }
            moveAtomically(tmp, file)
            file.isFile && file.length() > 0L
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            runCatching { file.delete() }
            false
        }
    }

    private fun moveAtomically(from: File, to: File) {
        try {
            Files.move(
                from.toPath(),
                to.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (t: Throwable) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun writeIndex(dir: File, items: List<ArchiveItem>): Boolean {
        val tmp = File(dir, INDEX_TMP)
        return try {
            if (!dir.exists()) dir.mkdirs()
            val root = JSONObject()
                .put("version", INDEX_VERSION)
                .put("items", JSONArray().apply {
                    for (item in items) put(itemToJson(item))
                })
            FileOutputStream(tmp).use { out ->
                out.write(root.toString().toByteArray(Charsets.UTF_8))
                out.flush()
                runCatching { out.fd.sync() }
            }
            moveAtomically(tmp, File(dir, INDEX_FILE))
            true
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun readIndex(dir: File): List<ArchiveItem> {
        val file = File(dir, INDEX_FILE)
        if (!file.isFile) return emptyList()
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val array = root.optJSONArray("items") ?: return emptyList()
            val out = ArrayList<ArchiveItem>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val item = itemFromJson(obj) ?: continue
                out.add(item)
            }
            out.sortedWith(NEWEST_FIRST)
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun itemToJson(item: ArchiveItem): JSONObject = JSONObject()
        .put("id", item.id)
        .put("fileName", item.fileName)
        .put("modeId", item.modeId)
        .put("modeName", item.modeName)
        .put("createdAtEpochMs", item.createdAtEpochMs)
        .put("width", item.width)
        .put("height", item.height)
        .put("durationMs", item.durationMs)
        .put("complete", item.complete)
        .put("snrDb", (if (item.snrDb.isFinite()) item.snrDb else 0f).toDouble())
        .put("favorite", item.favorite)
        .put("callsign", item.callsign)
        .put("frequencyMhz", item.frequencyMhz)
        .put("notes", item.notes)
        .put("source", item.source)

    private fun itemFromJson(obj: JSONObject): ArchiveItem? {
        val fileName = obj.optString("fileName", "").trim()
        if (fileName.isEmpty()) return null
        val id = obj.optString("id", "").trim().ifEmpty { safeFileName(fileName).substringBeforeLast('.') }
        if (id.isEmpty()) return null
        val modeId = obj.optInt("modeId", 0)
        val modeName = obj.optString("modeName", "").ifBlank { ModeCatalog.name(modeId) }
        val snr = obj.optDouble("snrDb", 0.0).toFloat()
        return ArchiveItem(
            id = id,
            fileName = safeFileName(fileName),
            modeId = modeId,
            modeName = modeName,
            createdAtEpochMs = obj.optLong("createdAtEpochMs", 0L),
            width = obj.optInt("width", 0),
            height = obj.optInt("height", 0),
            durationMs = obj.optLong("durationMs", 0L),
            complete = obj.optBoolean("complete", false),
            snrDb = if (snr.isFinite()) snr else 0f,
            favorite = obj.optBoolean("favorite", false),
            callsign = obj.optString("callsign", ""),
            frequencyMhz = obj.optString("frequencyMhz", ""),
            notes = obj.optString("notes", ""),
            source = obj.optString("source", "RX").ifBlank { "RX" },
        )
    }
}
