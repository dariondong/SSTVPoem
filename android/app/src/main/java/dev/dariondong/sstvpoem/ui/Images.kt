package dev.dariondong.sstvpoem.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.dariondong.sstvpoem.core.SstvMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** A mode-sized image ready to hand to the Rust encoder. */
data class TxImage(
    val bitmap: Bitmap,
    val argb: IntArray,
    val width: Int,
    val height: Int,
)

private val bitmapCache = object : LruCache<String, Bitmap>(16) {}

/**
 * Normalised (0..1) rectangle in the source image used as a custom encoder
 * framing. The rectangle's aspect ratio is the target mode's aspect ratio, so
 * the crop fills the SSTV frame without bars.
 */
data class SourceCrop(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/** Decode a bundled asset (e.g. test_card.png). Safe to call off the main thread. */
fun loadAssetBitmap(context: Context, assetName: String): Bitmap? {
    return try {
        context.assets.open(assetName).use { stream -> BitmapFactory.decodeStream(stream) }
    } catch (t: Throwable) {
        null
    }
}

/**
 * Decode a user-picked image. ImageDecoder applies EXIF orientation; allocator
 * is software because we read pixels back. Large images are capped at 2048px.
 */
fun loadUriBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            if (w > 0 && h > 0) {
                val scale = 2048f / max(w, h).toFloat()
                if (scale < 1f) {
                    decoder.setTargetSize(
                        (w * scale).toInt().coerceAtLeast(1),
                        (h * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        }
    } catch (t: Throwable) {
        null
    }
}

/**
 * Fit (letterbox, black bars), center crop-to-fill, or a custom [crop] of the
 * source in the mode's frame. A valid custom crop always fills the frame; the
 * crop's aspect should match the target frame (the framing editor enforces it).
 */
fun makeTargetBitmap(
    source: Bitmap,
    width: Int,
    height: Int,
    fit: Boolean,
    crop: SourceCrop? = null,
): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(android.graphics.Color.BLACK)
    val sw = source.width.toFloat()
    val sh = source.height.toFloat()
    if (sw <= 0f || sh <= 0f || width <= 0 || height <= 0) return out
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    if (crop != null && crop.width > 0f && crop.height > 0f) {
        val left = (crop.left * sw).toInt().coerceIn(0, source.width)
        val top = (crop.top * sh).toInt().coerceIn(0, source.height)
        val right = ((crop.left + crop.width) * sw).toInt().coerceIn(left, source.width)
        val bottom = ((crop.top + crop.height) * sh).toInt().coerceIn(top, source.height)
        if (right - left >= 2 && bottom - top >= 2) {
            canvas.drawBitmap(
                source,
                Rect(left, top, right, bottom),
                RectF(0f, 0f, width.toFloat(), height.toFloat()),
                paint,
            )
            return out
        }
    }
    val scale = if (fit) {
        min(width / sw, height / sh)
    } else {
        max(width / sw, height / sh)
    }
    val dw = sw * scale
    val dh = sh * scale
    val left = (width - dw) / 2f
    val top = (height - dh) / 2f
    canvas.drawBitmap(source, null, RectF(left, top, left + dw, top + dh), paint)
    return out
}

/** Mode-sized preview + ARGB buffer for the encoder. Returns null on OOM. */
fun prepareTxImage(
    source: Bitmap,
    mode: SstvMode,
    fit: Boolean,
    crop: SourceCrop? = null,
): TxImage? {
    return try {
        val target = makeTargetBitmap(source, mode.width, mode.height, fit, crop)
        val argb = IntArray(mode.width * mode.height)
        target.getPixels(argb, 0, mode.width, 0, 0, mode.width, mode.height)
        TxImage(target, argb, mode.width, mode.height)
    } catch (t: Throwable) {
        null
    }
}

/** Sampled decode for contact-sheet thumbnails and the full detail image. */
fun loadArchiveBitmap(file: File, maxDimension: Int = 480, full: Boolean = false): Bitmap? {
    if (!file.isFile) return null
    val key = "${if (full) "f" else "t"}:${file.absolutePath}:${file.lastModified()}:$maxDimension"
    bitmapCache.get(key)?.let { return it }
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val longest = max(bounds.outWidth, bounds.outHeight)
        while (longest / (sample * 2) >= maxDimension) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeFile(file.absolutePath, options)?.also { bitmapCache.put(key, it) }
    } catch (t: Throwable) {
        null
    }
}

@Composable
fun rememberArchiveBitmap(
    file: File,
    maxDimension: Int = 480,
    full: Boolean = false,
): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(
        null,
        file.absolutePath,
        file.lastModified(),
        maxDimension,
        full,
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching { loadArchiveBitmap(file, maxDimension, full)?.asImageBitmap() }.getOrNull()
        }
    }
    return bitmap
}

@Composable
fun rememberAssetBitmap(context: Context, assetName: String): Bitmap? {
    val bitmap by produceState<Bitmap?>(null, assetName) {
        value = withContext(Dispatchers.IO) {
            runCatching { loadAssetBitmap(context.applicationContext, assetName) }.getOrNull()
        }
    }
    return bitmap
}
