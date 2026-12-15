package dev.dariondong.sstvpoem.core

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException

/**
 * Copies a user-picked audio document into app cache and validates that it is a
 * PCM WAV the streaming decoder can read. The picker itself uses the Storage
 * Access Framework, so no storage permission is needed; the temporary copy is
 * removed from cache on the next import and by the system when space is low.
 *
 * Only WAV (PCM 16-bit, mono/stereo, 8–192 kHz) is accepted. Compressed
 * containers (AAC/MP3/OGG) are intentionally refused with a clear message
 * rather than guessed at.
 */
object AudioImport {

    private const val MAX_BYTES = 300L * 1024L * 1024L
    private const val DIR = "imports"

    fun importWav(context: Context, uri: Uri): File {
        val app = context.applicationContext
        val dir = File(app.cacheDir, DIR).apply { mkdirs() }
        val target = File(dir, "import_${System.currentTimeMillis()}.wav")
        try {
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
            if (target.length() <= 44L) throw IOException("音频文件为空或过短。")
            try {
                target.inputStream().buffered().use { WavIo.readHeader(it) }
            } catch (t: Throwable) {
                throw IOException("仅支持 16-bit PCM WAV（单声道/立体声）。", t)
            }
            // Only the newest picked file needs to stay in cache.
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name != target.name) runCatching { file.delete() }
            }
            return target
        } catch (t: Throwable) {
            runCatching { target.delete() }
            throw if (t is IOException) t else IOException("无法读取所选音频文件。", t)
        }
    }
}
