package dev.dariondong.sstvpoem.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import dev.dariondong.sstvpoem.core.SstvMode
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Standard "crop and zoom" framing for the image selected from the gallery (or
 * the test card). A fixed frame with the SSTV mode's aspect ratio stays in the
 * middle; the source image is zoomed/panned underneath. What is inside the
 * frame is the final encoded picture, so no letterbox bars are introduced by a
 * custom crop.
 */
@Composable
fun ImageFramingDialog(
    source: android.graphics.Bitmap,
    mode: SstvMode,
    initialCrop: SourceCrop?,
    onDismiss: () -> Unit,
    onApply: (SourceCrop) -> Unit,
) {
    val density = LocalDensity.current
    val marginPx = with(density) { 24.dp.toPx() }
    val aspect = mode.width.toFloat() / mode.height.coerceAtLeast(1).toFloat()
    val sourceImage = remember(source) { source.asImageBitmap() }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(source, mode.id) { mutableFloatStateOf(1f) }
    var pan by remember(source, mode.id) { mutableStateOf(Offset.Zero) }
    var initialized by remember(source, mode.id) { mutableStateOf(false) }

    fun windowFor(cs: IntSize): Size {
        if (cs.width <= 0 || cs.height <= 0) return Size.Zero
        val maxW = (cs.width - marginPx * 2f).coerceAtLeast(1f)
        val maxH = (cs.height - marginPx * 2f).coerceAtLeast(1f)
        return if (maxW / maxH > aspect) {
            Size(maxH * aspect, maxH)
        } else {
            Size(maxW, maxW / aspect)
        }
    }

    fun baseScale(win: Size): Float =
        max(win.width / source.width.toFloat(), win.height / source.height.toFloat())

    fun clampPan(value: Offset, z: Float, win: Size, base: Float): Offset {
        if (win.width <= 0f || win.height <= 0f) return value
        val maxX = ((source.width.toFloat() * base * z - win.width) / 2f).coerceAtLeast(0f)
        val maxY = ((source.height.toFloat() * base * z - win.height) / 2f).coerceAtLeast(0f)
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }

    LaunchedEffect(canvasSize, source, mode.id, initialCrop) {
        val win = windowFor(canvasSize)
        if (win.width <= 0f || win.height <= 0f) {
            initialized = false
            return@LaunchedEffect
        }
        val base = baseScale(win)
        val crop = initialCrop
        if (crop != null && crop.width > 0f && crop.height > 0f && crop.aspectCloseTo(aspect)) {
            val natural = win.width / (crop.width * source.width.toFloat())
            val newZoom = (natural / base).coerceIn(1f, 8f)
            val scale = base * newZoom
            val centerX = crop.left + crop.width / 2f
            val centerY = crop.top + crop.height / 2f
            val raw = Offset(
                (0.5f - centerX) * source.width.toFloat() * scale,
                (0.5f - centerY) * source.height.toFloat() * scale,
            )
            zoom = newZoom
            pan = clampPan(raw, newZoom, win, base)
        } else {
            zoom = 1f
            pan = Offset.Zero
        }
        initialized = true
    }

    fun zoomBy(factor: Float) {
        val win = windowFor(canvasSize)
        if (win.width <= 0f || win.height <= 0f) return
        val next = (zoom * factor).coerceIn(1f, 8f)
        zoom = next
        pan = clampPan(pan, next, win, baseScale(win))
    }

    fun applyCrop() {
        val win = windowFor(canvasSize)
        if (!initialized || win.width <= 0f || win.height <= 0f) return
        val base = baseScale(win)
        val scale = base * zoom
        if (scale <= 0f) return
        val sw = source.width.toFloat()
        val sh = source.height.toFloat()
        val imageLeft = canvasSize.width / 2f + pan.x - sw * scale / 2f
        val imageTop = canvasSize.height / 2f + pan.y - sh * scale / 2f
        val windowLeft = (canvasSize.width - win.width) / 2f
        val windowTop = (canvasSize.height - win.height) / 2f
        val cropW = (win.width / scale / sw).coerceIn(0.0001f, 1f)
        val cropH = (win.height / scale / sh).coerceIn(0.0001f, 1f)
        val left = ((windowLeft - imageLeft) / scale / sw).coerceIn(0f, (1f - cropW).coerceAtLeast(0f))
        val top = ((windowTop - imageTop) / scale / sh).coerceIn(0f, (1f - cropH).coerceAtLeast(0f))
        onApply(SourceCrop(left, top, cropW.coerceAtMost(1f - left), cropH.coerceAtMost(1f - top)))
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
                    FramingIconButton(PixelGlyph.Close, "取消", onDismiss)
                    Spacer(Modifier.weight(1f))
                    Text("调整取景", style = PoemType.sectionTitle.copy(fontSize = 17.sp))
                    Spacer(Modifier.weight(1f))
                    FramingIconButton(PixelGlyph.Check, "应用取景", { applyCrop() })
                }
                InkRule()
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PixelLabel(cn = "目标画面", en = "TARGET FRAME")
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${mode.name} · ${mode.width} × ${mode.height}",
                            style = PoemType.meta.copy(fontSize = 11.sp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "双指放大缩小、拖动平移；框内就是最终编码画面，输出会填满画幅。",
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f).background(Ink)) {
                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .onSizeChanged { canvasSize = it }
                            .pointerInput(canvasSize, source, mode.id) {
                                detectTransformGestures { centroid, panChange, gestureZoom, _ ->
                                    val win = windowFor(canvasSize)
                                    if (win.width <= 0f || win.height <= 0f) return@detectTransformGestures
                                    val base = baseScale(win)
                                    val nextZoom = (zoom * gestureZoom).coerceIn(1f, 8f)
                                    val k = nextZoom / zoom
                                    val cropCenter = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
                                    val rel = centroid - cropCenter
                                    val proposed = rel - (rel - pan) * k + panChange
                                    zoom = nextZoom
                                    pan = clampPan(proposed, nextZoom, win, base)
                                }
                            },
                    ) {
                        val win = windowFor(IntSize(size.width.roundToInt(), size.height.roundToInt()))
                        if (win.width <= 0f || win.height <= 0f) return@Canvas
                        val base = baseScale(win)
                        val scale = base * zoom
                        val drawW = source.width.toFloat() * scale
                        val drawH = source.height.toFloat() * scale
                        val imageLeft = size.width / 2f + pan.x - drawW / 2f
                        val imageTop = size.height / 2f + pan.y - drawH / 2f
                        drawImage(
                            image = sourceImage,
                            dstOffset = IntOffset(imageLeft.roundToInt(), imageTop.roundToInt()),
                            dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt()),
                            filterQuality = FilterQuality.Medium,
                        )
                        val cropLeft = (size.width - win.width) / 2f
                        val cropTop = (size.height - win.height) / 2f
                        val cropRight = cropLeft + win.width
                        val cropBottom = cropTop + win.height
                        val shade = Color.Black.copy(alpha = 0.58f)
                        drawRect(shade, Offset(0f, 0f), Size(size.width, cropTop))
                        drawRect(shade, Offset(0f, cropBottom), Size(size.width, size.height - cropBottom))
                        drawRect(shade, Offset(0f, cropTop), Size(cropLeft, win.height))
                        drawRect(shade, Offset(cropRight, cropTop), Size(size.width - cropRight, win.height))
                        val frameColor = Color.White
                        for (i in 1..2) {
                            val gx = cropLeft + win.width * i / 3f
                            val gy = cropTop + win.height * i / 3f
                            drawLine(
                                frameColor.copy(alpha = 0.35f),
                                Offset(gx, cropTop),
                                Offset(gx, cropBottom),
                                strokeWidth = 1.dp.toPx(),
                            )
                            drawLine(
                                frameColor.copy(alpha = 0.35f),
                                Offset(cropLeft, gy),
                                Offset(cropRight, gy),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                        drawRect(
                            color = frameColor,
                            topLeft = Offset(cropLeft, cropTop),
                            size = Size(win.width, win.height),
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                        // Signal-red corner brackets make the crop window readable
                        // over both bright and dark source images.
                        val arm = 14.dp.toPx()
                        val corner = Signal
                        for ((x, y, dx, dy) in listOf(
                            Corner(cropLeft, cropTop, 1f, 1f),
                            Corner(cropRight, cropTop, -1f, 1f),
                            Corner(cropLeft, cropBottom, 1f, -1f),
                            Corner(cropRight, cropBottom, -1f, -1f),
                        )) {
                            drawLine(corner, Offset(x, y), Offset(x + dx * arm, y), strokeWidth = 2.dp.toPx())
                            drawLine(corner, Offset(x, y), Offset(x, y + dy * arm), strokeWidth = 2.dp.toPx())
                        }
                    }
                }
                InkRule()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "缩放 ${(zoom * 100f).roundToInt()}%",
                        style = PoemType.tinyCaption,
                    )
                    Spacer(Modifier.weight(1f))
                    TextAction(
                        text = "缩小",
                        onClick = { zoomBy(0.8f) },
                        enabled = zoom > 1.001f,
                    )
                    Spacer(Modifier.width(14.dp))
                    TextAction(
                        text = "放大",
                        onClick = { zoomBy(1.25f) },
                        enabled = zoom < 7.99f,
                    )
                    Spacer(Modifier.width(14.dp))
                    TextAction(
                        text = "重置",
                        onClick = {
                            zoom = 1f
                            pan = Offset.Zero
                        },
                        enabled = zoom > 1.001f || pan != Offset.Zero,
                    )
                }
                // Dialog windows do not reliably propagate navigation-bar
                // insets to this edge; reserve the gesture area explicitly so
                // 缩小/放大/重置 are tappable (same issue as the clip sheet).
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

private data class Corner(val x: Float, val y: Float, val dx: Float, val dy: Float)

private fun SourceCrop.aspectCloseTo(target: Float): Boolean {
    if (width <= 0f || height <= 0f) return false
    return kotlin.math.abs(width / height - target) <= target * 0.04f
}

@Composable
private fun FramingIconButton(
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
