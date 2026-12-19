package dev.dariondong.sstvpoem.core

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/**
 * Saves archived images to the system gallery and shares archive images or
 * exported WAVs through the system share sheet.
 *
 * MediaStore inserts on API 29+ need no storage permission. The functions do
 * file/ContentResolver I/O and are synchronous, so call them from a background
 * dispatcher (e.g. `withContext(Dispatchers.IO)`) rather than the main thread.
 * They never throw for missing files or unavailable targets; failures return
 * false / do nothing.
 */
object ExportUtils {

    private const val GALLERY_ALBUM = "SITVPoem"

    /**
     * Copies [item]'s PNG into `Pictures/SITVPoem` via MediaStore. Returns true
     * on success. No storage permission is required on API 29+.
     */
    fun saveImageToGallery(context: Context, item: ArchiveItem): Boolean {
        val app = context.applicationContext
        val source = ArchiveStore.file(app, item)
        if (!source.isFile) return false
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, item.fileName.ifBlank { "sstv_${item.createdAtEpochMs}.png" })
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$GALLERY_ALBUM")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri: Uri = try {
            resolver.insert(collection, values)
        } catch (t: Throwable) {
            null
        } ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
                out.flush()
            } ?: throw IllegalStateException("无法写入相册")
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            true
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    /**
     * Copies an exported WAV into the public Downloads collection under
     * `Download/SITVPoem`. Returns the human-readable relative path on success.
     * Uses MediaStore, so no storage permission is required on API 29+.
     */
    fun saveWavToDownloads(context: Context, file: File): String? {
        if (!file.isFile) return null
        val app = context.applicationContext
        val name = file.name.ifBlank { "sitv_export.wav" }
        val folder = "${Environment.DIRECTORY_DOWNLOADS}/$GALLERY_ALBUM"
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
            put(MediaStore.Downloads.RELATIVE_PATH, folder)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri: Uri = try {
            resolver.insert(collection, values)
        } catch (t: Throwable) {
            null
        } ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
                out.flush()
            } ?: throw IllegalStateException("无法写入下载目录")
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            "$folder/$name"
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }


    /**
     * Saves arbitrary bytes into `Download/SITVPoem` via MediaStore. Used by the
     * SSDV encoder for `.ssdv` packet files and their embedded JPEG. Returns the
     * human-readable relative path on success.
     */
    fun saveBytesToDownloads(
        context: Context,
        bytes: ByteArray,
        displayName: String,
        mimeType: String,
    ): String? {
        if (displayName.isBlank()) return null
        val app = context.applicationContext
        val folder = "${Environment.DIRECTORY_DOWNLOADS}/$GALLERY_ALBUM"
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, folder)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri: Uri = try {
            resolver.insert(collection, values)
        } catch (t: Throwable) {
            null
        } ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("无法写入下载目录")
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            "$folder/$displayName"
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /** Opens the system share sheet for an archived PNG. */
    fun shareImage(context: Context, item: ArchiveItem) {
        val app = context.applicationContext
        shareFile(app, ArchiveStore.file(app, item), "image/png", "分享 SSTV 图像")
    }

    /**
     * Shares any app file exposed by the FileProvider (`files/archive`, `cache/exports`)
     * with the given MIME type. [file] must live under one of the paths declared
     * in `res/xml/file_paths.xml` (archive PNGs and cache exports qualify).
     */
    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        if (!file.isFile) return
        val app = context.applicationContext
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(app.contentResolver, file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, chooserTitle).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // The caller may pass an Application context; chooser is launched
                // from the current task rather than crashing with a missing task.
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(chooser)
        } catch (t: Throwable) {
            // No share target / provider mismatch: sharing is best-effort.
        }
    }
}
