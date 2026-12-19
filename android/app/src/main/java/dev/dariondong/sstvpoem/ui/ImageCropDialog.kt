package dev.dariondong.sstvpoem.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Free-form normalised crop region (in the source image) returned by the editor crop UI. */
data class CropRegion(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/**
 * Full-screen free crop for the canvas editor. The image is fit; four corner
 * handles resize the crop, dragging inside moves it. Applying flattens the
 * current annotations into the cropped base (handled by ImageEditorScreen).
 */
@Composable
fun ImageCropDialog(
    source: android.graphics.Bitmap,
    onDismiss: () -> Unit,
    onApply: (CropRegion) -> Unit,
) {
    val density = LocalDensity.current
    val handleRadius = with(density) { 30.dp.toPx() }
    val image = remember(source) { source.asImageBitmap() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var crop by remember { mutableStateOf(CropRegion(0f, 0f, 1f, 1f)) }

    fun displayRect(cs: IntSize): Pair<Float, Float>? {
        if (cs.width <= 0 || cs.height <= 0 || source.width <= 0 || source.height <= 0) return null
        val scale = min(cs.width.toFloat() / source.width, cs.height.toFloat() / source.height)
        return (source.width * scale) to (source.height * scale)
    }

    fun screenToImage(cs: IntSize, pos: Offset): Offset {
        val (dw, dh) = displayRect(cs) ?: return Offset.Zero
        val ox = (cs.width - dw) / 2f
        val oy = (cs.height - dh) / 2f
        return Offset(
            ((pos.x - ox) / dw).coerceIn(0f, 1f),
            ((pos.y - oy) / dh).coerceIn(0f, 1f),
        )
    }

    fun imageToScreen(cs: IntSize, nx: Float, ny: Float): Offset {
        val (dw, dh) = displayRect(cs) ?: return Offset.Zero
        val ox = (cs.width - dw) / 2f
        val oy = (cs.height - dh) / 2f
        return Offset(ox + nx * dw, oy + ny * dh)
    }

    fun setAspect(ratio: Float) {
        if (source.width <= 0 || source.height <= 0) return
        val sourceAspect = source.width.toFloat() / source.height.toFloat()
        val w: Float
        val h: Float
        if (sourceAspect > ratio) {
            w = ratio / sourceAspect
            h = 1f
        } else {
            w = 1f
            h = sourceAspect / ratio
        }
        crop = CropRegion((1f - w) / 2f, (1f - h) / 2f, w, h)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Paper)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().height(48.dp).padding(start = 4.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CropIconButton(PixelGlyph.Close, "取消", onDismiss)
                    Spacer(Modifier.weight(1f))
                    Text("裁剪", style = PoemType.sectionTitle.copy(fontSize = 17.sp))
                    Spacer(Modifier.weight(1f))
                    CropIconButton(PixelGlyph.Check, "应用裁剪", { onApply(crop) })
                }
                InkRule()
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
                    PixelLabel(cn = "裁剪", en = "CROP")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "拖动四角的红色手柄调整范围；拖动框内移动。框内为保留画面。",
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f).background(Ink)) {
                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .onSizeChanged { canvasSize = it }
                            .pointerInput(canvasSize, source) {
                                var mode = -1
                                var startCrop = CropRegion(0f, 0f, 1f, 1f)
                                var startNorm = Offset.Zero
                                detectDragGestures(
                                    onDragStart = { pos ->
                                        val cs = canvasSize
                                        val corners = listOf(
                                            imageToScreen(cs, crop.left, crop.top),
                                            imageToScreen(cs, crop.left + crop.width, crop.top),
                                            imageToScreen(cs, crop.left, crop.top + crop.height),
                                            imageToScreen(cs, crop.left + crop.width, crop.top + crop.height),
                                        )
                                        val hit = corners.indexOfFirst { (it - pos).getDistance() <= handleRadius }
                                        val tl = corners[0]
                                        val br = corners[3]
                                        mode = when {
                                            hit >= 0 -> hit
                                            pos.x in tl.x..br.x && pos.y in tl.y..br.y -> 4
                                            else -> -1
                                        }
                                        startCrop = crop
                                        startNorm = screenToImage(cs, pos)
                                    },
                                    onDrag = { change, _ ->
                                        if (mode >= 0) {
                                        val cs = canvasSize
                                        val p = screenToImage(cs, change.position)
                                        val c = startCrop
                                        val minSize = 0.08f
                                        crop = when (mode) {
                                            0 -> {
                                                val left = p.x.coerceIn(0f, c.left + c.width - minSize)
                                                val top = p.y.coerceIn(0f, c.top + c.height - minSize)
                                                CropRegion(left, top, c.left + c.width - left, c.top + c.height - top)
                                            }
                                            1 -> {
                                                val right = p.x.coerceIn(c.left + minSize, 1f)
                                                val top = p.y.coerceIn(0f, c.top + c.height - minSize)
                                                CropRegion(c.left, top, right - c.left, c.top + c.height - top)
                                            }
                                            2 -> {
                                                val left = p.x.coerceIn(0f, c.left + c.width - minSize)
                                                val bottom = p.y.coerceIn(c.top + minSize, 1f)
                                                CropRegion(left, c.top, c.left + c.width - left, bottom - c.top)
                                            }
                                            3 -> {
                                                val right = p.x.coerceIn(c.left + minSize, 1f)
                                                val bottom = p.y.coerceIn(c.top + minSize, 1f)
                                                CropRegion(c.left, c.top, right - c.left, bottom - c.top)
                                            }
                                            else -> {
                                                val dx = p.x - startNorm.x
                                                val dy = p.y - startNorm.y
                                                CropRegion(
                                                    (c.left + dx).coerceIn(0f, 1f - c.width),
                                                    (c.top + dy).coerceIn(0f, 1f - c.height),
                                                    c.width,
                                                    c.height,
                                                )
                                            }
                                        }
                                        change.consume()
                                        }
                                    },
                                )
                            },
                    ) {
                        val (dw, dh) = displayRect(IntSize(size.width.roundToInt(), size.height.roundToInt()))
                            ?: return@Canvas
                        val ox = (size.width - dw) / 2f
                        val oy = (size.height - dh) / 2f
                        drawImage(
                            image = image,
                            dstOffset = IntOffset(ox.roundToInt(), oy.roundToInt()),
                            dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                            filterQuality = FilterQuality.Medium,
                        )
                        val left = ox + crop.left * dw
                        val top = oy + crop.top * dh
                        val right = left + crop.width * dw
                        val bottom = top + crop.height * dh
                        // Dim everything outside the crop rectangle. The canvas is
                        // larger than the fit image, so use full canvas bounds.
                        val shade = Color.Black.copy(alpha = 0.56f)
                        drawRect(shade, Offset(0f, 0f), Size(size.width, top))
                        drawRect(shade, Offset(0f, bottom), Size(size.width, size.height - bottom))
                        drawRect(shade, Offset(0f, top), Size(left, bottom - top))
                        drawRect(shade, Offset(right, top), Size(size.width - right, bottom - top))
                        val frame = Color.White
                        for (i in 1..2) {
                            val gx = left + crop.width * dw * i / 3f
                            val gy = top + crop.height * dh * i / 3f
                            drawLine(frame.copy(alpha = 0.32f), Offset(gx, top), Offset(gx, bottom), 1.dp.toPx())
                            drawLine(frame.copy(alpha = 0.32f), Offset(left, gy), Offset(right, gy), 1.dp.toPx())
                        }
                        drawRect(frame, Offset(left, top), Size(right - left, bottom - top), style = Stroke(1.5.dp.toPx()))
                        val hr = 8.dp.toPx()
                        for (corner in listOf(Offset(left, top), Offset(right, top), Offset(left, bottom), Offset(right, bottom))) {
                            drawRect(Paper, Offset(corner.x - hr, corner.y - hr), Size(hr * 2, hr * 2))
                            drawRect(Signal, Offset(corner.x - hr, corner.y - hr), Size(hr * 2, hr * 2), style = Stroke(2.dp.toPx()))
                        }
                    }
                }
                InkRule()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "保留 ${(crop.width * 100f).roundToInt()}% × ${(crop.height * 100f).roundToInt()}%",
                        style = PoemType.tinyCaption,
                    )
                    Spacer(Modifier.weight(1f))
                    TextAction(text = "1:1", onClick = { setAspect(1f) }, underlined = true)
                    Spacer(Modifier.width(10.dp))
                    TextAction(text = "4:3", onClick = { setAspect(4f / 3f) }, underlined = true)
                    Spacer(Modifier.width(10.dp))
                    TextAction(text = "3:4", onClick = { setAspect(3f / 4f) }, underlined = true)
                    Spacer(Modifier.width(10.dp))
                    TextAction(
                        text = "重置",
                        onClick = { crop = CropRegion(0f, 0f, 1f, 1f) },
                        enabled = crop.left > 0.001f || crop.top > 0.001f || crop.width < 0.999f || crop.height < 0.999f,
                    )
                }
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

@Composable
private fun CropIconButton(
    glyph: PixelGlyph,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(44.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        PixelGlyph(glyph = glyph, size = 20.dp, tint = Ink)
    }
}
