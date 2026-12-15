package dev.dariondong.sstvpoem.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import dev.dariondong.sstvpoem.R
import kotlin.math.max

private const val WF_COLS = 128
private const val WF_ROWS = 64

private val LUT = IntArray(256) { i -> inkRamp(i / 255f) }

/** Ink on paper: low energy is paper, high energy is dense black. */
private fun inkRamp(v: Float): Int {
    val stops = floatArrayOf(0f, 0.2f, 0.42f, 0.64f, 0.84f, 1f)
    val colors = intArrayOf(
        0xFFFFFFFF.toInt(),
        0xFFF1F1ED.toInt(),
        0xFFCCCCC7.toInt(),
        0xFF91918C.toInt(),
        0xFF3F3F3C.toInt(),
        0xFF111111.toInt(),
    )
    val x = v.coerceIn(0f, 1f)
    var index = 0
    while (index < stops.size - 2 && x > stops[index + 1]) index++
    val t = ((x - stops[index]) / (stops[index + 1] - stops[index])).coerceIn(0f, 1f)
    val a = colors[index]
    val b = colors[index + 1]
    fun channel(shift: Int): Int {
        val ca = (a ushr shift) and 0xFF
        val cb = (b ushr shift) and 0xFF
        return (ca + (cb - ca) * t).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/**
 * Low-resolution ring buffer rendered with nearest-neighbour sampling. It is a
 * printerly spectrogram: white paper, grey ink, full black for signal. Newest
 * row on top; 64 rows ≈ 3.2 s at 20 Hz polling.
 */
private class WaterfallBuffer {
    val bitmap: Bitmap = Bitmap.createBitmap(WF_COLS, WF_ROWS, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(WF_COLS * WF_ROWS) { 0xFFFFFFFF.toInt() }

    fun clear() {
        java.util.Arrays.fill(pixels, 0xFFFFFFFF.toInt())
        bitmap.setPixels(pixels, 0, WF_COLS, 0, 0, WF_COLS, WF_ROWS)
    }

    fun push(spectrum: FloatArray) {
        System.arraycopy(pixels, 0, pixels, WF_COLS, WF_COLS * (WF_ROWS - 1))
        for (col in 0 until WF_COLS) {
            val raw = if (col < spectrum.size) spectrum[col] else 0f
            val value = if (raw.isFinite()) raw.coerceIn(0f, 1f) else 0f
            pixels[col] = LUT[(value * 255f).toInt().coerceIn(0, 255)]
        }
        bitmap.setPixels(pixels, 0, WF_COLS, 0, 0, WF_COLS, WF_ROWS)
    }
}

/**
 * Live waterfall. [spectrum] is the 0..1, 128-bin, 600–2800 Hz array from the
 * receiver status JSON. While [active] is false the panel is blank paper.
 */
@Composable
fun Waterfall(
    spectrum: FloatArray,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val buffer = remember { WaterfallBuffer() }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, spectrum) {
        if (active) buffer.push(spectrum) else buffer.clear()
        revision++
    }
    val paint = remember {
        Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
            isDither = false
        }
    }
    Canvas(modifier) {
        if (revision >= 0) {
            drawIntoCanvas { canvas ->
                val w = max(1, size.width.toInt())
                val h = max(1, size.height.toInt())
                canvas.nativeCanvas.drawBitmap(buffer.bitmap, null, Rect(0, 0, w, h), paint)
            }
        }
    }
}

/** 600–2800 Hz scale: 1.2 / 1.5 / 1.9 / 2.3 kHz, with 1.9 in signal red. */
@Composable
fun SpectrumAxis(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val labelSize = with(density) { 9.sp.toPx() }
    val typeface = remember {
        runCatching { ResourcesCompat.getFont(context, R.font.silkscreen_regular) }.getOrNull()
    }
    val paint = remember(typeface, labelSize) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = labelSize
            textAlign = Paint.Align.CENTER
            this.typeface = typeface
        }
    }
    Canvas(modifier.fillMaxWidth().height(26.dp)) {
        val start = 600f
        val end = 2800f
        val ticks = listOf(
            1200 to "1.2",
            1500 to "1.5",
            1900 to "1.9",
            2300 to "2.3",
        )
        for ((freq, label) in ticks) {
            val x = size.width * ((freq - start) / (end - start))
            val red = freq == 1900
            drawLine(
                color = if (red) Signal else Faint,
                start = Offset(x, 0f),
                end = Offset(x, if (red) 8.dp.toPx() else 6.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
            paint.color = (if (red) Signal else Muted).toArgb()
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawText(label, x, 23.dp.toPx(), paint)
            }
        }
    }
}

/**
 * The spectrum block used on the receive screen: header, ink waterfall, axis.
 * The red 1.9 kHz marker is drawn in the axis; the waterfall itself stays
 * monochrome so the received content is the only colour on the page.
 */
@Composable
fun SpectrumPanel(
    spectrum: FloatArray,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelLabel(cn = "频谱", en = "SPECTRUM")
            Spacer(Modifier.weight(1f))
            Text("600 - 2800 HZ", style = PoemType.tinyCaption.copy(letterSpacing = 0.3.sp))
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink))
        Box(Modifier.fillMaxWidth().height(58.dp).background(Paper)) {
            Waterfall(
                spectrum = spectrum,
                active = active,
                modifier = Modifier.fillMaxSize(),
            )
            if (!active) {
                Text(
                    text = "NO AUDIO",
                    style = PoemType.tinyCaption.copy(letterSpacing = 0.4.sp, color = Faint),
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Rule))
        SpectrumAxis()
    }
}
