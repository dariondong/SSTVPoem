package dev.dariondong.sstvpoem.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.R
import dev.dariondong.sstvpoem.core.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

enum class CaptionColor { PAPER, INK, SIGNAL }

enum class CaptionSize { SMALL, MEDIUM, LARGE }

/** 3×3 anchor grid, row-major from top-left to bottom-right. */
enum class CaptionPosition(val row: Int, val column: Int, val label: String) {
    TOP_START(0, 0, "左上"),
    TOP_CENTER(0, 1, "上中"),
    TOP_END(0, 2, "右上"),
    MIDDLE_START(1, 0, "左中"),
    MIDDLE_CENTER(1, 1, "居中"),
    MIDDLE_END(1, 2, "右中"),
    BOTTOM_START(2, 0, "左下"),
    BOTTOM_CENTER(2, 1, "下中"),
    BOTTOM_END(2, 2, "右下"),
}

data class CaptionOptions(
    val text: String = "",
    val color: CaptionColor = CaptionColor.INK,
    val size: CaptionSize = CaptionSize.MEDIUM,
    val position: CaptionPosition = CaptionPosition.BOTTOM_START,
    val plate: Boolean = true,
)

/** Row-major ARGB pixels, the format every store/controller in the app uses. */
fun bitmapToArgb(bitmap: Bitmap): IntArray {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return pixels
}

/**
 * Draws one optional caption layer onto a copy of [source] and returns the new
 * bitmap. The caption uses Fusion Pixel (so Chinese works), wraps to the image
 * width, shrinks its line count to fit the height, and can sit on a contrast
 * plate. The original bitmap is never modified. Safe off the main thread if the
 * source is not being mutated concurrently (callers pass an immutable decode).
 */
fun renderCaption(source: Bitmap, options: CaptionOptions, context: Context): Bitmap {
    val output = source.copy(Bitmap.Config.ARGB_8888, true)
        ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val text = options.text.trim()
    if (text.isEmpty()) return output

    val canvas = Canvas(output)
    val minDim = minOf(output.width, output.height).toFloat()
    val factor = when (options.size) {
        CaptionSize.SMALL -> 0.062f
        CaptionSize.MEDIUM -> 0.090f
        CaptionSize.LARGE -> 0.125f
    }
    val sizePx = (minDim * factor).coerceIn(12f, 140f)
    val typeface = runCatching {
        ResourcesCompat.getFont(context, R.font.fusion_pixel)
    }.getOrNull() ?: Typeface.MONOSPACE

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = sizePx
        color = textColor(options.color)
    }
    val fm = paint.fontMetrics
    val lineHeight = (fm.descent - fm.ascent) + sizePx * 0.18f
    val margin = minDim * 0.045f
    val padX = if (options.plate) sizePx * 0.50f else 0f
    val padY = if (options.plate) sizePx * 0.30f else 0f
    val availableWidth = (output.width - 2f * margin - 2f * padX).coerceAtLeast(sizePx)
    val availableHeight = (output.height - 2f * margin - 2f * padY).coerceAtLeast(lineHeight)
    val maxLines = (availableHeight / lineHeight).toInt().coerceIn(1, 8)
    val lines = wrapCaption(text, paint, availableWidth, maxLines)
    val lineWidths = lines.map { paint.measureText(it) }
    val textWidth = lineWidths.maxOrNull() ?: 0f
    val blockW = textWidth + 2f * padX
    val blockH = lines.size * lineHeight + 2f * padY

    val x = when (options.position.column) {
        0 -> margin
        1 -> (output.width - blockW) / 2f
        else -> output.width - margin - blockW
    }
    val y = when (options.position.row) {
        0 -> margin
        1 -> (output.height - blockH) / 2f
        else -> output.height - margin - blockH
    }

    if (options.plate) {
        val platePaint = Paint().apply {
            color = plateColor(options.color)
            style = Paint.Style.FILL
            isAntiAlias = false
        }
        canvas.drawRect(x, y, x + blockW, y + blockH, platePaint)
        val borderPaint = Paint().apply {
            color = 0xFF111111.toInt()
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1f, sizePx * 0.055f)
            isAntiAlias = false
        }
        canvas.drawRect(x, y, x + blockW, y + blockH, borderPaint)
    }

    for (index in lines.indices) {
        val baseline = y + padY - fm.ascent + index * lineHeight
        canvas.drawText(lines[index], x + padX, baseline, paint)
    }
    return output
}

private fun textColor(color: CaptionColor): Int = when (color) {
    CaptionColor.PAPER -> 0xFFFFFFFF.toInt()
    CaptionColor.INK -> 0xFF111111.toInt()
    CaptionColor.SIGNAL -> 0xFFE5322D.toInt()
}

private fun plateColor(color: CaptionColor): Int = when (color) {
    CaptionColor.PAPER -> 0xFF111111.toInt()
    CaptionColor.INK -> 0xFFFFFFFF.toInt()
    CaptionColor.SIGNAL -> 0xFFFFFFFF.toInt()
}

/**
 * Greedy character wrapping (Chinese has no spaces) with explicit line breaks
 * and a hard line cap so the plate always stays inside the image.
 */
private fun wrapCaption(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
    val lines = ArrayList<String>()
    var truncated = false
    for (paragraph in text.split('\n')) {
        if (lines.size >= maxLines) {
            truncated = true
            break
        }
        if (paragraph.isEmpty()) {
            lines.add("")
            continue
        }
        val current = StringBuilder()
        for (ch in paragraph) {
            val candidate = current.toString() + ch
            if (current.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                lines.add(current.toString())
                current.setLength(0)
                if (lines.size >= maxLines) {
                    truncated = true
                    break
                }
            }
            current.append(ch)
        }
        if (truncated) break
        if (current.isNotEmpty()) lines.add(current.toString())
    }
    if (lines.isEmpty()) lines.add("")
    if (truncated && lines.isNotEmpty()) {
        val last = lines[lines.size - 1]
        lines[lines.size - 1] = if (last.length > 1) last.dropLast(1) + "…" else "…"
    }
    return lines
}

/**
 * Full-screen caption editor used from Archive detail (save as a new item) and
 * Encode (replace the source image). It has one text layer with quick inserts,
 * anchor, colour, size and plate controls; all preview and final rendering use
 * the same rasteriser so what is shown is what gets stored.
 */
@Composable
fun ImageEditorScreen(
    source: Bitmap,
    applyLabel: String,
    onCancel: () -> Unit,
    onApply: (Bitmap) -> Unit,
    modifier: Modifier = Modifier,
    applySystemInsets: Boolean = false,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val haptic = LocalHapticFeedback.current
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()

    var text by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(CaptionColor.INK) }
    var size by remember { mutableStateOf(CaptionSize.MEDIUM) }
    var position by remember { mutableStateOf(CaptionPosition.BOTTOM_START) }
    var plate by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    fun hapticTap() {
        if (settings.haptics) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }
    }

    fun appendSnippet(snippet: String) {
        error = null
        val next = if (text.isBlank()) snippet else "${text.trimEnd()} $snippet"
        text = next.take(MAX_CAPTION_CHARS)
    }

    fun applyCaption() {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        error = null
        val rendered = runCatching {
            renderCaption(source, CaptionOptions(trimmed, color, size, position, plate), appContext)
        }.getOrNull()
        if (rendered == null) {
            error = "文字渲染失败，请重试。"
        } else {
            hapticTap()
            onApply(rendered)
        }
    }

    val options = CaptionOptions(text, color, size, position, plate)
    val preview by produceState<Bitmap?>(initialValue = source, source, text, color, size, position, plate) {
        delay(70)
        value = withContext(Dispatchers.Default) {
            if (text.isBlank()) {
                source
            } else {
                runCatching { renderCaption(source, options, appContext) }.getOrNull() ?: source
            }
        }
    }

    BackHandler { onCancel() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Paper)
            .then(
                if (applySystemInsets) {
                    Modifier.statusBarsPadding().navigationBarsPadding()
                } else {
                    Modifier
                },
            )
            .imePadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().height(50.dp).padding(start = 6.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphButton(
                glyph = PixelGlyph.ArrowLeft,
                onClick = onCancel,
                size = 13.dp,
                contentDescription = "取消编辑",
            )
            Text(
                text = "取消",
                style = PoemType.action,
                modifier = Modifier
                    .clickable { onCancel() }
                    .padding(vertical = 10.dp),
            )
            Spacer(Modifier.weight(1f))
            PixelLabel(cn = "文字工具", en = "TEXT")
        }
        InkRule()

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PixelLabel(cn = "预览", en = "PREVIEW")
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${source.width} × ${source.height} PX",
                    style = PoemType.tinyCaption,
                )
            }
            Spacer(Modifier.height(6.dp))
            PlateFrame(aspectRatio = source.width.toFloat() / source.height.toFloat()) {
                Image(
                    bitmap = (preview ?: source).asImageBitmap(),
                    contentDescription = "文字效果预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "文字会直接写入图像；先看预览，再决定保存或用它编码。",
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
            )

            Spacer(Modifier.height(14.dp))
            Rule()
            Spacer(Modifier.height(12.dp))
            UnderlineField(
                label = "文字",
                value = text,
                onValueChange = { if (it.length <= MAX_CAPTION_CHARS) text = it },
                placeholder = "如 CQ CQ DE BA1ABC · 73",
                singleLine = false,
            )
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PixelLabel(cn = "快捷", en = "QUICK")
                Spacer(Modifier.width(10.dp))
                TextAction(text = "CQ", onClick = { appendSnippet("CQ CQ DE") }, underlined = true)
                Spacer(Modifier.width(12.dp))
                TextAction(text = "73", onClick = { appendSnippet("73") }, underlined = true)
                Spacer(Modifier.width(12.dp))
                TextAction(text = "QSL", onClick = { appendSnippet("QSL") }, underlined = true)
                Spacer(Modifier.width(12.dp))
                TextAction(
                    text = "日期",
                    onClick = { appendSnippet(dateStamp(System.currentTimeMillis())) },
                    underlined = true,
                )
            }

            Spacer(Modifier.height(8.dp))
            Rule()
            Spacer(Modifier.height(10.dp))
            PixelLabel(cn = "位置", en = "POSITION")
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    CaptionPosition.entries.chunked(3).forEach { rowItems ->
                        Row {
                            rowItems.forEach { item ->
                                val selected = position == item
                                Box(
                                    modifier = Modifier
                                        .padding(3.dp)
                                        .size(36.dp)
                                        .background(if (selected) Ink else Paper)
                                        .border(1.dp, if (selected) Ink else Rule)
                                        .clickable {
                                            position = item
                                            error = null
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier
                                            .size(6.dp)
                                            .background(if (selected) Paper else Ink),
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column {
                    PixelLabel(cn = "当前", en = "ANCHOR")
                    Spacer(Modifier.height(5.dp))
                    Text(position.label, style = PoemType.sectionTitle.copy(fontSize = 20.sp))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "九宫格定位\n文字整体按这个角对齐",
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Rule()
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PixelLabel(cn = "颜色", en = "COLOR")
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    CaptionColor.entries.forEach { option ->
                        val selected = color == option
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                color = option
                                error = null
                            },
                        ) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .background(swatchColor(option))
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) Ink else Rule,
                                    ),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = colorLabel(option),
                                style = PoemType.tinyCaption.copy(
                                    color = if (selected) Ink else Muted,
                                ),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PixelLabel(cn = "字号", en = "SIZE")
                Spacer(Modifier.weight(1f))
                TextChoice(text = "小", selected = size == CaptionSize.SMALL, onClick = { size = CaptionSize.SMALL })
                Spacer(Modifier.width(14.dp))
                TextChoice(text = "中", selected = size == CaptionSize.MEDIUM, onClick = { size = CaptionSize.MEDIUM })
                Spacer(Modifier.width(14.dp))
                TextChoice(text = "大", selected = size == CaptionSize.LARGE, onClick = { size = CaptionSize.LARGE })
            }
            Spacer(Modifier.height(6.dp))
            Rule()
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("文字底条", style = PoemType.listTitle)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "在文字后加一块对比色底，亮图暗图上都清楚。",
                        style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                SwissSwitch(checked = plate, onCheckedChange = { plate = it })
            }
            Spacer(Modifier.height(10.dp))

            if (error != null) {
                NoticeStrip(message = error!!)
                Spacer(Modifier.height(8.dp))
            }
        }

        InkRule()
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 10.dp)) {
            PrimaryAction(
                text = applyLabel,
                caption = "APPLY TEXT",
                active = false,
                enabled = text.isNotBlank(),
                onClick = { applyCaption() },
            )
            if (text.isBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "先输入文字，或用上方快捷文字。",
                    style = PoemType.meta.copy(fontSize = 11.sp),
                )
            }
        }
    }
}

private const val MAX_CAPTION_CHARS = 90

private fun colorLabel(color: CaptionColor): String = when (color) {
    CaptionColor.PAPER -> "白"
    CaptionColor.INK -> "黑"
    CaptionColor.SIGNAL -> "红"
}

private fun swatchColor(color: CaptionColor): Color = when (color) {
    CaptionColor.PAPER -> Paper
    CaptionColor.INK -> Ink
    CaptionColor.SIGNAL -> Signal
}
