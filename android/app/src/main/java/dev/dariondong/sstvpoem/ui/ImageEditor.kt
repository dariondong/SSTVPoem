package dev.dariondong.sstvpoem.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.R
import dev.dariondong.sstvpoem.core.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

enum class CaptionColor { PAPER, INK, SIGNAL, YELLOW, BLUE, GREEN }

enum class EditorTool { MOVE, ARROW, RECT, BRUSH }

/** Free-form annotation layers. Coordinates are normalised (0..1) to the image. */
sealed interface EditLayer {
    val id: Long
    val name: String
    val color: CaptionColor
}

data class TextLayer(
    override val id: Long,
    override val name: String,
    val text: String,
    override val color: CaptionColor,
    val size: Float,       // fraction of the image's short side
    val x: Float,          // normalised centre
    val y: Float,
    val plate: Boolean,
) : EditLayer

data class ArrowLayer(
    override val id: Long,
    override val name: String,
    override val color: CaptionColor,
    val stroke: Float,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
) : EditLayer

data class RectLayer(
    override val id: Long,
    override val name: String,
    override val color: CaptionColor,
    val stroke: Float,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
) : EditLayer

data class StrokeLayer(
    override val id: Long,
    override val name: String,
    override val color: CaptionColor,
    val stroke: Float,
    val points: List<Offset>,
) : EditLayer

/** Row-major ARGB pixels, the format every store/controller in the app uses. */
fun bitmapToArgb(bitmap: Bitmap): IntArray {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return pixels
}

private const val MAX_TEXT_CHARS = 90

private data class TextBlock(
    val paint: Paint,
    val fm: Paint.FontMetrics,
    val lines: List<String>,
    val lineHeight: Float,
    val padX: Float,
    val padY: Float,
    val blockW: Float,
    val blockH: Float,
    val x: Float,
    val y: Float,
)

private data class EditorDragSession(
    val movingId: Long?,
    val base: List<EditLayer>,
    val start: Offset,
)

/**
 * Renders every annotation layer onto a copy of [source]. The original is not
 * touched. Text is wrapped/clamped to the image; shapes use the same normalised
 * coordinates as the editor.
 */
fun renderLayers(source: Bitmap, layers: List<EditLayer>, context: Context): Bitmap {
    val output = source.copy(Bitmap.Config.ARGB_8888, true)
        ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    if (layers.isEmpty()) return output
    val canvas = Canvas(output)
    val typeface = captionTypeface(context)
    for (layer in layers) {
        when (layer) {
            is TextLayer -> drawTextLayer(canvas, layer, output.width.toFloat(), output.height.toFloat(), typeface)
            is ArrowLayer -> drawArrowLayer(canvas, layer, output.width.toFloat(), output.height.toFloat())
            is RectLayer -> drawRectLayer(canvas, layer, output.width.toFloat(), output.height.toFloat())
            is StrokeLayer -> drawStrokeLayer(canvas, layer, output.width.toFloat(), output.height.toFloat())
        }
    }
    return output
}

/**
 * Full-screen free canvas: add multiple text layers, arrows, rectangles and
 * freehand brush strokes. Elements can be dragged directly on the preview (or
 * selected from the layer strip), recoloured, resized, undone and deleted.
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
    val focusManager = LocalFocusManager.current
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val typeface = remember(appContext) { captionTypeface(appContext) }
    val previewSource = remember(source) { scaleDownForPreview(source) }

    val layersState = remember { mutableStateOf<List<EditLayer>>(emptyList()) }
    val selectedIdState = remember { mutableStateOf<Long?>(null) }
    val toolState = remember { mutableStateOf(EditorTool.MOVE) }
    val draftState = remember { mutableStateOf<EditLayer?>(null) }
    val undoState = remember { mutableStateOf<List<List<EditLayer>>>(emptyList()) }
    val nextIdState = remember { mutableLongStateOf(1L) }
    val defaultColorState = remember { mutableStateOf(CaptionColor.INK) }
    val defaultTextSizeState = remember { mutableFloatStateOf(0.085f) }
    val defaultStrokeState = remember { mutableFloatStateOf(0.012f) }
    val defaultPlateState = remember { mutableStateOf(true) }
    val canvasSizeState = remember { mutableStateOf(IntSize.Zero) }
    var applying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val layers = layersState.value
    val selectedId = selectedIdState.value
    val selected = layers.firstOrNull { it.id == selectedId }
    val selectedText = selected as? TextLayer
    val tool = toolState.value
    val draft = draftState.value
    val undoSize = undoState.value.size

    fun hapticTap() {
        if (settings.haptics) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }
    }

    fun pushUndo(snapshot: List<EditLayer> = layersState.value) {
        undoState.value = (undoState.value + listOf(snapshot)).takeLast(30)
    }

    fun updateSelected(transform: (EditLayer) -> EditLayer) {
        val id = selectedIdState.value ?: return
        layersState.value = layersState.value.map { if (it.id == id) transform(it) else it }
    }

    fun appendText(snippet: String) {
        val id = selectedIdState.value ?: return
        layersState.value = layersState.value.map { layer ->
            if (layer.id == id && layer is TextLayer) {
                val next = if (layer.text.isBlank()) snippet else "${layer.text.trimEnd()} $snippet"
                layer.copy(text = next.take(MAX_TEXT_CHARS))
            } else {
                layer
            }
        }
    }

    fun addText() {
        val count = layersState.value.count { it is TextLayer } + 1
        val id = nextIdState.value
        nextIdState.value += 1L
        pushUndo()
        layersState.value = layersState.value + TextLayer(
            id = id,
            name = "文字 $count",
            text = "",
            color = defaultColorState.value,
            size = defaultTextSizeState.value,
            x = 0.5f,
            y = 0.5f,
            plate = defaultPlateState.value,
        )
        selectedIdState.value = id
        toolState.value = EditorTool.MOVE
        draftState.value = null
        error = null
    }

    fun deleteSelected() {
        val id = selectedIdState.value ?: return
        pushUndo()
        layersState.value = layersState.value.filterNot { it.id == id }
        selectedIdState.value = null
        draftState.value = null
        focusManager.clearFocus()
        hapticTap()
    }

    fun undo() {
        val last = undoState.value.lastOrNull() ?: return
        undoState.value = undoState.value.dropLast(1)
        layersState.value = last
        selectedIdState.value = selectedIdState.value?.takeIf { sid -> last.any { it.id == sid } }
        draftState.value = null
        focusManager.clearFocus()
    }

    fun chooseTool(next: EditorTool) {
        focusManager.clearFocus()
        toolState.value = next
        draftState.value = null
        error = null
    }

    fun pickLayer(layer: EditLayer) {
        focusManager.clearFocus()
        selectedIdState.value = layer.id
        toolState.value = EditorTool.MOVE
        draftState.value = null
        error = null
    }

    // ------------------------------------------------------------- gestures

    fun beginDrag(startPx: Offset): EditorDragSession? {
        val cs = canvasSizeState.value
        if (cs.width <= 0 || cs.height <= 0) return null
        val nx = (startPx.x / cs.width).coerceIn(0f, 1f)
        val ny = (startPx.y / cs.height).coerceIn(0f, 1f)
        val currentTool = toolState.value
        if (currentTool == EditorTool.MOVE) {
            val hit = hitTestLayer(layersState.value, nx, ny, previewSource.width, previewSource.height, typeface)
            val target = hit ?: layersState.value.firstOrNull { it.id == selectedIdState.value } ?: return null
            selectedIdState.value = target.id
            return EditorDragSession(target.id, layersState.value, Offset(nx, ny))
        }
        val id = nextIdState.value
        nextIdState.value += 1L
        val color = defaultColorState.value
        val stroke = defaultStrokeState.value
        val layer = when (currentTool) {
            EditorTool.ARROW -> ArrowLayer(
                id, "箭头 ${layersState.value.count { it is ArrowLayer } + 1}", color, stroke, nx, ny, nx, ny,
            )
            EditorTool.RECT -> RectLayer(
                id, "方框 ${layersState.value.count { it is RectLayer } + 1}", color, stroke, nx, ny, nx, ny,
            )
            EditorTool.BRUSH -> StrokeLayer(
                id, "画笔 ${layersState.value.count { it is StrokeLayer } + 1}", color, stroke, listOf(Offset(nx, ny)),
            )
            else -> return null
        }
        draftState.value = layer
        return EditorDragSession(null, layersState.value, Offset(nx, ny))
    }

    fun continueDrag(session: EditorDragSession, norm: Offset) {
        if (session.movingId != null) {
            val dx = norm.x - session.start.x
            val dy = norm.y - session.start.y
            layersState.value = session.base.map {
                if (it.id == session.movingId) translateLayer(it, dx, dy) else it
            }
            return
        }
        val current = draftState.value ?: return
        draftState.value = when (current) {
            is ArrowLayer -> current.copy(x2 = norm.x, y2 = norm.y)
            is RectLayer -> current.copy(x2 = norm.x, y2 = norm.y)
            is StrokeLayer -> {
                val last = current.points.lastOrNull()
                if (last == null || (last - norm).getDistance() > 0.003f) {
                    if (current.points.size >= 400) current else current.copy(points = current.points + norm)
                } else {
                    current
                }
            }
            else -> current
        }
    }

    fun finishDrag(session: EditorDragSession) {
        if (session.movingId != null) {
            if (layersState.value != session.base) pushUndo(session.base)
            return
        }
        val drawn = draftState.value
        if (drawn != null && isMeaningful(drawn)) {
            pushUndo()
            layersState.value = layersState.value + drawn
            selectedIdState.value = drawn.id
            hapticTap()
        }
        draftState.value = null
        toolState.value = EditorTool.MOVE
    }

    fun handleTap(nx: Float, ny: Float) {
        if (toolState.value != EditorTool.MOVE) return
        val hit = hitTestLayer(layersState.value, nx, ny, previewSource.width, previewSource.height, typeface)
        selectedIdState.value = hit?.id
    }

    val preview by produceState<Bitmap?>(previewSource, layers, draft) {
        delay(45)
        value = withContext(Dispatchers.Default) {
            val current = layersState.value + listOfNotNull(draftState.value)
            if (current.isEmpty()) {
                previewSource
            } else {
                runCatching { renderLayers(previewSource, current, appContext) }.getOrNull() ?: previewSource
            }
        }
    }

    val hasVisibleContent = layers.any { layer ->
        when (layer) {
            is TextLayer -> layer.text.isNotBlank()
            is StrokeLayer -> layer.points.size > 1
            else -> true
        }
    }

    fun applyEdit() {
        if (applying || !hasVisibleContent) return
        applying = true
        error = null
        coroutineScope.launch {
            val snapshot = layersState.value
            val rendered = withContext(Dispatchers.Default) {
                runCatching { renderLayers(source, snapshot, appContext) }.getOrNull()
            }
            applying = false
            if (rendered == null) {
                error = "渲染失败，请重试。"
            } else {
                hapticTap()
                onApply(rendered)
            }
        }
    }

    BackHandler { onCancel() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Paper)
            .then(
                if (applySystemInsets) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier,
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
                modifier = Modifier.clickable { onCancel() }.padding(vertical = 10.dp),
            )
            Spacer(Modifier.weight(1f))
            PixelLabel(cn = "自由画布", en = "CANVAS")
        }
        InkRule()

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PixelLabel(cn = "画布", en = "CANVAS")
                Spacer(Modifier.weight(1f))
                Text("${source.width} × ${source.height} PX", style = PoemType.tinyCaption)
            }
            Spacer(Modifier.height(6.dp))
            PlateFrame(aspectRatio = source.width.toFloat() / source.height.toFloat()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .onSizeChanged { canvasSizeState.value = it }
                        .pointerInput(previewSource) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val start = down.position
                                var dragged = false
                                var session: EditorDragSession? = null
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    if (!dragged && (change.position - start).getDistance() > viewConfiguration.touchSlop) {
                                        dragged = true
                                        session = beginDrag(start)
                                    }
                                    if (dragged && session != null) {
                                        val cs = canvasSizeState.value
                                        if (cs.width > 0 && cs.height > 0) {
                                            val norm = Offset(
                                                (change.position.x / cs.width).coerceIn(0f, 1f),
                                                (change.position.y / cs.height).coerceIn(0f, 1f),
                                            )
                                            continueDrag(session, norm)
                                            change.consume()
                                        }
                                    }
                                }
                                val cs = canvasSizeState.value
                                if (dragged && session != null) {
                                    finishDrag(session)
                                } else if (!dragged && cs.width > 0 && cs.height > 0) {
                                    handleTap(
                                        (start.x / cs.width).coerceIn(0f, 1f),
                                        (start.y / cs.height).coerceIn(0f, 1f),
                                    )
                                }
                            }
                        },
                ) {
                    Image(
                        bitmap = (preview ?: previewSource).asImageBitmap(),
                        contentDescription = "自由编辑预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = when (tool) {
                    EditorTool.MOVE -> if (layers.isEmpty()) {
                        "从下方“+ 文字”或箭头/方框/画笔开始。"
                    } else {
                        "点选画布上的元素拖动；也可选图层后在画布上任意拖动。"
                    }
                    EditorTool.ARROW -> "在画布上拖动画箭头。"
                    EditorTool.RECT -> "在画布上拖动画方框。"
                    EditorTool.BRUSH -> "在画布上按住拖动画笔。"
                },
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
            )

            Spacer(Modifier.height(10.dp))
            Rule()
            Spacer(Modifier.height(10.dp))

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiniChip("移动", selected = tool == EditorTool.MOVE) { chooseTool(EditorTool.MOVE) }
                MiniChip("+ 文字") { addText() }
                MiniChip("箭头", selected = tool == EditorTool.ARROW) { chooseTool(EditorTool.ARROW) }
                MiniChip("方框", selected = tool == EditorTool.RECT) { chooseTool(EditorTool.RECT) }
                MiniChip("画笔", selected = tool == EditorTool.BRUSH) { chooseTool(EditorTool.BRUSH) }
                MiniChip("撤销", enabled = undoSize > 0) { undo() }
                MiniChip("删除", enabled = selectedId != null) { deleteSelected() }
            }

            if (layers.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelLabel(cn = "图层", en = "LAYERS")
                    Spacer(Modifier.width(2.dp))
                    layers.asReversed().forEach { layer ->
                        MiniChip(layer.name, selected = layer.id == selectedId) { pickLayer(layer) }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Rule()
            Spacer(Modifier.height(12.dp))

            if (selectedText != null) {
                UnderlineField(
                    label = "文字",
                    value = selectedText.text,
                    onValueChange = { next ->
                        if (next.length <= MAX_TEXT_CHARS) {
                            updateSelected { if (it is TextLayer) it.copy(text = next) else it }
                        }
                    },
                    placeholder = "输入文字，或用下方快捷文字…",
                    singleLine = false,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelLabel(cn = "快捷", en = "QUICK")
                    Spacer(Modifier.width(10.dp))
                    TextAction(text = "CQ", onClick = { appendText("CQ CQ DE") }, underlined = true)
                    Spacer(Modifier.width(12.dp))
                    TextAction(text = "73", onClick = { appendText("73") }, underlined = true)
                    Spacer(Modifier.width(12.dp))
                    TextAction(text = "QSL", onClick = { appendText("QSL") }, underlined = true)
                    Spacer(Modifier.width(12.dp))
                    TextAction(
                        text = "日期",
                        onClick = { appendText(dateStamp(System.currentTimeMillis())) },
                        underlined = true,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PixelLabel(cn = "字号", en = "SIZE")
                    Spacer(Modifier.weight(1f))
                    Text("${(selectedText.size * 100f).roundToInt()}%", style = PoemType.tinyCaption)
                }
                PixelSlider(
                    value = selectedText.size,
                    range = 0.045f..0.22f,
                    onChange = { value ->
                        updateSelected { if (it is TextLayer) it.copy(size = value) else it }
                        defaultTextSizeState.value = value
                    },
                )
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("文字底条", style = PoemType.listTitle)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "文字后加对比色底，亮图暗图上都清楚。",
                            style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    SwissSwitch(
                        checked = selectedText.plate,
                        onCheckedChange = { checked ->
                            updateSelected { if (it is TextLayer) it.copy(plate = checked) else it }
                            defaultPlateState.value = checked
                        },
                    )
                }
            } else if (selected != null) {
                val stroke = when (selected) {
                    is ArrowLayer -> selected.stroke
                    is RectLayer -> selected.stroke
                    is StrokeLayer -> selected.stroke
                    else -> null
                }
                if (stroke != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PixelLabel(cn = "线宽", en = "WIDTH")
                        Spacer(Modifier.weight(1f))
                        Text("${(stroke * 100f).roundToInt()}%", style = PoemType.tinyCaption)
                    }
                    PixelSlider(
                        value = stroke,
                        range = 0.004f..0.03f,
                        onChange = { value ->
                            updateSelected {
                                when (it) {
                                    is ArrowLayer -> it.copy(stroke = value)
                                    is RectLayer -> it.copy(stroke = value)
                                    is StrokeLayer -> it.copy(stroke = value)
                                    else -> it
                                }
                            }
                            defaultStrokeState.value = value
                        },
                    )
                }
            } else if (layers.isNotEmpty()) {
                Text(
                    "点选画布上的元素或上方图层来编辑；也可以继续添加文字/图形。",
                    style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                )
            }

            Spacer(Modifier.height(8.dp))
            Rule()
            Spacer(Modifier.height(10.dp))
            val activeColor = selected?.color ?: defaultColorState.value
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PixelLabel(cn = "颜色", en = "COLOR")
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    CaptionColor.entries.forEach { option ->
                        val active = activeColor == option
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                defaultColorState.value = option
                                updateSelected { setColor(it, option) }
                            },
                        ) {
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .background(swatch(option))
                                    .border(
                                        width = if (active) 2.dp else 1.dp,
                                        color = if (active) Ink else Rule,
                                    ),
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = colorLabel(option),
                                style = PoemType.tinyCaption.copy(color = if (active) Ink else Muted),
                            )
                        }
                    }
                }
            }

            if (error != null) {
                Spacer(Modifier.height(10.dp))
                NoticeStrip(message = error!!)
            }
            Spacer(Modifier.height(12.dp))
        }

        InkRule()
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 10.dp)) {
            PrimaryAction(
                text = if (applying) "正在生成…" else applyLabel,
                caption = "APPLY",
                active = false,
                enabled = hasVisibleContent && !applying,
                onClick = { applyEdit() },
            )
            if (!hasVisibleContent) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "先添加并输入文字，或添加箭头/方框/画笔。",
                    style = PoemType.meta.copy(fontSize = 11.sp),
                )
            }
        }
    }
}

@Composable
private fun MiniChip(
    text: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val background = if (selected) Ink else Paper
    val foreground = when {
        !enabled -> Faint
        selected -> Paper
        else -> Ink
    }
    Box(
        Modifier
            .height(34.dp)
            .background(background)
            .then(if (selected) Modifier else Modifier.border(1.dp, Rule))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = PoemType.action.copy(color = foreground, fontSize = 12.sp, lineHeight = 16.sp),
            maxLines = 1,
        )
    }
}

@Composable
private fun PixelSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnChange by rememberUpdatedState(onChange)
    val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(38.dp)
            .pointerInput(range) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat()
                    fun setFromX(x: Float) {
                        if (width > 0f) {
                            val f = (x / width).coerceIn(0f, 1f)
                            currentOnChange(range.start + f * (range.endInclusive - range.start))
                        }
                    }
                    setFromX(down.position.x)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        setFromX(change.position.x)
                        change.consume()
                    }
                }
            }
            .drawBehind {
                val y = size.height / 2f
                drawLine(Rule, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                drawLine(Ink, Offset(0f, y), Offset(size.width * fraction, y), 2.dp.toPx())
                val x = (size.width * fraction).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                drawRect(
                    color = Ink,
                    topLeft = Offset(x - 6.dp.toPx(), y - 12.dp.toPx()),
                    size = Size(12.dp.toPx(), 24.dp.toPx()),
                )
            },
    )
}

// ------------------------------------------------------------------ rendering

private fun captionTypeface(context: Context): Typeface =
    runCatching { ResourcesCompat.getFont(context, R.font.fusion_pixel) }.getOrNull() ?: Typeface.MONOSPACE

private fun scaleDownForPreview(source: Bitmap, maxDim: Int = 1024): Bitmap {
    val longest = max(source.width, source.height)
    if (longest <= maxDim) return source
    val scale = maxDim.toFloat() / longest.toFloat()
    val w = (source.width * scale).roundToInt().coerceAtLeast(1)
    val h = (source.height * scale).roundToInt().coerceAtLeast(1)
    return runCatching { Bitmap.createScaledBitmap(source, w, h, true) }.getOrDefault(source)
}

private fun layoutText(layer: TextLayer, w: Float, h: Float, typeface: Typeface): TextBlock? {
    val text = layer.text.trim()
    if (text.isEmpty()) return null
    val minDim = minOf(w, h)
    val sizePx = (minDim * layer.size).coerceIn(9f, 220f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = sizePx
        color = textArgb(layer.color)
    }
    val fm = paint.fontMetrics
    val lineHeight = (fm.descent - fm.ascent) + sizePx * 0.18f
    val margin = minDim * 0.015f
    val padX = if (layer.plate) sizePx * 0.5f else 0f
    val padY = if (layer.plate) sizePx * 0.30f else 0f
    val availableWidth = (w - 2f * margin - 2f * padX).coerceAtLeast(sizePx)
    val availableHeight = (h - 2f * margin - 2f * padY).coerceAtLeast(lineHeight)
    val maxLines = (availableHeight / lineHeight).toInt().coerceIn(1, 10)
    val lines = wrapCaption(text, paint, availableWidth, maxLines)
    val textWidth = lines.maxOfOrNull { paint.measureText(it) } ?: 0f
    val blockW = textWidth + 2f * padX
    val blockH = lines.size * lineHeight + 2f * padY
    val maxX = max(margin, w - margin - blockW)
    val maxY = max(margin, h - margin - blockH)
    val x = (layer.x * w - blockW / 2f).coerceIn(margin, maxX)
    val y = (layer.y * h - blockH / 2f).coerceIn(margin, maxY)
    return TextBlock(paint, fm, lines, lineHeight, padX, padY, blockW, blockH, x, y)
}

private fun drawTextLayer(canvas: Canvas, layer: TextLayer, w: Float, h: Float, typeface: Typeface) {
    val block = layoutText(layer, w, h, typeface) ?: return
    if (layer.plate) {
        val platePaint = Paint().apply {
            color = plateArgb(layer.color)
            style = Paint.Style.FILL
            isAntiAlias = false
        }
        canvas.drawRect(block.x, block.y, block.x + block.blockW, block.y + block.blockH, platePaint)
        val border = Paint().apply {
            color = 0xFF111111.toInt()
            style = Paint.Style.STROKE
            strokeWidth = max(1f, block.paint.textSize * 0.055f)
            isAntiAlias = false
        }
        canvas.drawRect(block.x, block.y, block.x + block.blockW, block.y + block.blockH, border)
    }
    for (index in block.lines.indices) {
        val baseline = block.y + block.padY - block.fm.ascent + index * block.lineHeight
        canvas.drawText(block.lines[index], block.x + block.padX, baseline, block.paint)
    }
}

private fun shapePaint(color: CaptionColor, strokePx: Float, round: Boolean = false): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = textArgb(color)
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.SQUARE
        strokeJoin = if (round) Paint.Join.ROUND else Paint.Join.MITER
    }

private fun drawArrowLayer(canvas: Canvas, layer: ArrowLayer, w: Float, h: Float) {
    val minDim = minOf(w, h)
    val strokePx = (layer.stroke * minDim).coerceAtLeast(1.5f)
    val paint = shapePaint(layer.color, strokePx)
    val x1 = layer.x1 * w
    val y1 = layer.y1 * h
    val x2 = layer.x2 * w
    val y2 = layer.y2 * h
    canvas.drawLine(x1, y1, x2, y2, paint)
    val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
    val head = max(strokePx * 4.2f, minDim * 0.035f)
    val spread = 0.48
    for (sign in listOf(-1.0, 1.0)) {
        val a = angle + sign * spread
        canvas.drawLine(x2, y2, x2 - head * cos(a).toFloat(), y2 - head * sin(a).toFloat(), paint)
    }
}

private fun drawRectLayer(canvas: Canvas, layer: RectLayer, w: Float, h: Float) {
    val minDim = minOf(w, h)
    val strokePx = (layer.stroke * minDim).coerceAtLeast(1.5f)
    val paint = shapePaint(layer.color, strokePx)
    val left = minOf(layer.x1, layer.x2) * w
    val right = maxOf(layer.x1, layer.x2) * w
    val top = minOf(layer.y1, layer.y2) * h
    val bottom = maxOf(layer.y1, layer.y2) * h
    canvas.drawRect(left, top, right, bottom, paint)
}

private fun drawStrokeLayer(canvas: Canvas, layer: StrokeLayer, w: Float, h: Float) {
    if (layer.points.size < 2) return
    val minDim = minOf(w, h)
    val strokePx = (layer.stroke * minDim).coerceAtLeast(1.5f)
    val paint = shapePaint(layer.color, strokePx, round = true)
    val path = Path()
    val first = layer.points.first()
    path.moveTo(first.x * w, first.y * h)
    for (point in layer.points.drop(1)) {
        path.lineTo(point.x * w, point.y * h)
    }
    canvas.drawPath(path, paint)
}

private fun textArgb(color: CaptionColor): Int = when (color) {
    CaptionColor.PAPER -> 0xFFFFFFFF.toInt()
    CaptionColor.INK -> 0xFF111111.toInt()
    CaptionColor.SIGNAL -> 0xFFE5322D.toInt()
    CaptionColor.YELLOW -> 0xFFF2C230.toInt()
    CaptionColor.BLUE -> 0xFF2F62C4.toInt()
    CaptionColor.GREEN -> 0xFF2E8B57.toInt()
}

private fun plateArgb(color: CaptionColor): Int = when (color) {
    CaptionColor.PAPER, CaptionColor.YELLOW -> 0xFF111111.toInt()
    else -> 0xFFFFFFFF.toInt()
}

private fun swatch(color: CaptionColor): Color = when (color) {
    CaptionColor.PAPER -> Paper
    CaptionColor.INK -> Ink
    CaptionColor.SIGNAL -> Signal
    CaptionColor.YELLOW -> Color(0xFFF2C230)
    CaptionColor.BLUE -> Color(0xFF2F62C4)
    CaptionColor.GREEN -> Color(0xFF2E8B57)
}

private fun colorLabel(color: CaptionColor): String = when (color) {
    CaptionColor.PAPER -> "白"
    CaptionColor.INK -> "黑"
    CaptionColor.SIGNAL -> "红"
    CaptionColor.YELLOW -> "黄"
    CaptionColor.BLUE -> "蓝"
    CaptionColor.GREEN -> "绿"
}

private fun setColor(layer: EditLayer, color: CaptionColor): EditLayer = when (layer) {
    is TextLayer -> layer.copy(color = color)
    is ArrowLayer -> layer.copy(color = color)
    is RectLayer -> layer.copy(color = color)
    is StrokeLayer -> layer.copy(color = color)
}

private fun clamp01(value: Float): Float = value.coerceIn(0f, 1f)

private fun translateLayer(layer: EditLayer, dx: Float, dy: Float): EditLayer = when (layer) {
    is TextLayer -> layer.copy(x = clamp01(layer.x + dx), y = clamp01(layer.y + dy))
    is ArrowLayer -> layer.copy(
        x1 = clamp01(layer.x1 + dx), y1 = clamp01(layer.y1 + dy),
        x2 = clamp01(layer.x2 + dx), y2 = clamp01(layer.y2 + dy),
    )
    is RectLayer -> layer.copy(
        x1 = clamp01(layer.x1 + dx), y1 = clamp01(layer.y1 + dy),
        x2 = clamp01(layer.x2 + dx), y2 = clamp01(layer.y2 + dy),
    )
    is StrokeLayer -> layer.copy(
        points = layer.points.map { Offset(clamp01(it.x + dx), clamp01(it.y + dy)) },
    )
}

private fun isMeaningful(layer: EditLayer): Boolean = when (layer) {
    is ArrowLayer -> Offset(layer.x2 - layer.x1, layer.y2 - layer.y1).getDistance() > 0.015f
    is RectLayer -> abs(layer.x2 - layer.x1) > 0.015f && abs(layer.y2 - layer.y1) > 0.015f
    is StrokeLayer -> layer.points.size > 1
    else -> false
}

private fun distanceToSegment(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
    val dx = x2 - x1
    val dy = y2 - y1
    val lenSq = dx * dx + dy * dy
    if (lenSq <= 0.000001f) {
        val ex = px - x1
        val ey = py - y1
        return kotlin.math.sqrt(ex * ex + ey * ey)
    }
    val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
    val cx = x1 + t * dx
    val cy = y1 + t * dy
    val ex = px - cx
    val ey = py - cy
    return kotlin.math.sqrt(ex * ex + ey * ey)
}

private fun hitTestLayer(
    layers: List<EditLayer>,
    nx: Float,
    ny: Float,
    w: Int,
    h: Int,
    typeface: Typeface,
): EditLayer? {
    if (w <= 0 || h <= 0) return null
    val x = nx * w
    val y = ny * h
    val minDim = minOf(w, h).toFloat()
    val tol = max(16f, minDim * 0.045f)
    for (layer in layers.asReversed()) {
        when (layer) {
            is TextLayer -> {
                val block = layoutText(layer, w.toFloat(), h.toFloat(), typeface) ?: continue
                val rect = RectF(block.x, block.y, block.x + block.blockW, block.y + block.blockH)
                rect.inset(-tol * 0.25f, -tol * 0.25f)
                if (rect.contains(x, y)) return layer
            }
            is ArrowLayer -> {
                val strokePx = layer.stroke * minDim
                val d = distanceToSegment(x, y, layer.x1 * w, layer.y1 * h, layer.x2 * w, layer.y2 * h)
                if (d <= tol + strokePx * 0.5f) return layer
            }
            is RectLayer -> {
                val left = minOf(layer.x1, layer.x2) * w
                val right = maxOf(layer.x1, layer.x2) * w
                val top = minOf(layer.y1, layer.y2) * h
                val bottom = maxOf(layer.y1, layer.y2) * h
                val half = tol + layer.stroke * minDim * 0.5f
                if (x >= left - half && x <= right + half && y >= top - half && y <= bottom + half) {
                    if (abs(x - left) <= half || abs(x - right) <= half || abs(y - top) <= half || abs(y - bottom) <= half) {
                        return layer
                    }
                }
            }
            is StrokeLayer -> {
                val strokePx = layer.stroke * minDim
                for (i in 0 until layer.points.size - 1) {
                    val a = layer.points[i]
                    val b = layer.points[i + 1]
                    val d = distanceToSegment(x, y, a.x * w, a.y * h, b.x * w, b.y * h)
                    if (d <= tol + strokePx * 0.5f) return layer
                }
            }
        }
    }
    return null
}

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
