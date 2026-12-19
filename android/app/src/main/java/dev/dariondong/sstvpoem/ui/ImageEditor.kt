package dev.dariondong.sstvpoem.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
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
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class CaptionColor { PAPER, INK, SIGNAL, YELLOW, BLUE, GREEN }

enum class EditorTool { MOVE, ARROW, RECT, BRUSH, ERASE }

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
    /** Clockwise text rotation in degrees around the text block centre. */
    val rotation: Float = 0f,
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
private const val MAX_HISTORY = 20

/** One undoable editor state: the working base image and editable annotation layers. */
private data class EditorSnapshot(val base: Bitmap, val layers: List<EditLayer>)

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
 * Standard canvas editor: pinch-zoom/pan the image, tap an element to show a
 * bounding box with drag handles, drag to move/resize, edit text in a sheet,
 * adjust colour/size/width in a fixed bottom toolbar. All annotations are in
 * image-normalised coordinates so zoom and preview resolution never change the
 * result.
 */
@Composable
fun ImageEditorScreen(
    source: Bitmap,
    applyLabel: String,
    onCancel: () -> Unit,
    onApply: (Bitmap, List<EditLayer>, Bitmap) -> Unit,
    modifier: Modifier = Modifier,
    applySystemInsets: Boolean = false,
    initialLayers: List<EditLayer> = emptyList(),
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val handleHitPx = with(density) { 30.dp.toPx() }
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val typeface = remember(appContext) { captionTypeface(appContext) }
    val originalBase = source
    val baseState = remember(source) { mutableStateOf(source) }
    val previewSource = remember(baseState.value) { scaleDownForPreview(baseState.value) }

    val layersState = remember { mutableStateOf(initialLayers) }
    val selectedIdState = remember { mutableStateOf<Long?>(null) }
    val toolState = remember { mutableStateOf(EditorTool.MOVE) }
    val draftState = remember { mutableStateOf<EditLayer?>(null) }
    val undoState = remember { mutableStateOf<List<EditorSnapshot>>(emptyList()) }
    val redoState = remember { mutableStateOf<List<EditorSnapshot>>(emptyList()) }
    val nextIdState = remember { mutableLongStateOf((initialLayers.maxOfOrNull { it.id } ?: 0L) + 1L) }
    val defaultColorState = remember { mutableStateOf(CaptionColor.INK) }
    val defaultTextSizeState = remember { mutableFloatStateOf(0.085f) }
    val defaultStrokeState = remember { mutableFloatStateOf(0.012f) }
    val defaultPlateState = remember { mutableStateOf(true) }
    val zoomState = remember { mutableFloatStateOf(1f) }
    val panState = remember { mutableStateOf(Offset.Zero) }
    val canvasSizeState = remember { mutableStateOf(IntSize.Zero) }
    val textFocus = remember { FocusRequester() }
    var composingText by remember { mutableStateOf(false) }
    var editingTextId by remember { mutableStateOf<Long?>(null) }
    var textEditBaseLayers by remember { mutableStateOf<List<EditLayer>?>(null) }
    var textDraft by remember { mutableStateOf("") }
    var applying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var geometryBusy by remember { mutableStateOf(false) }
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var showCropDialog by remember { mutableStateOf(false) }
    var showRotateSheet by remember { mutableStateOf(false) }

    val layers = layersState.value
    val selectedId = selectedIdState.value
    val selected = layers.firstOrNull { it.id == selectedId }
    val selectedText = selected as? TextLayer
    val tool = toolState.value
    val draft = draftState.value

    fun hapticTap() {
        if (settings.haptics) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }
    }

    fun currentSnapshot(): EditorSnapshot = EditorSnapshot(baseState.value, layersState.value)

    fun pushHistory(snapshot: EditorSnapshot = currentSnapshot()) {
        undoState.value = (undoState.value + listOf(snapshot)).takeLast(MAX_HISTORY)
        redoState.value = emptyList()
    }

    fun syncDefaults(layer: EditLayer) {
        defaultColorState.value = layer.color
        when (layer) {
            is TextLayer -> {
                defaultTextSizeState.value = layer.size
                defaultPlateState.value = layer.plate
            }
            is ArrowLayer -> defaultStrokeState.value = layer.stroke
            is RectLayer -> defaultStrokeState.value = layer.stroke
            is StrokeLayer -> defaultStrokeState.value = layer.stroke
        }
    }

    fun selectLayer(layer: EditLayer) {
        selectedIdState.value = layer.id
        syncDefaults(layer)
    }

    fun restoreSnapshot(snapshot: EditorSnapshot) {
        val baseChanged = baseState.value !== snapshot.base
        baseState.value = snapshot.base
        layersState.value = snapshot.layers
        val sel = snapshot.layers.firstOrNull { it.id == selectedIdState.value }
        if (sel == null) selectedIdState.value = null else syncDefaults(sel)
        draftState.value = null
        composingText = false
        editingTextId = null
        textEditBaseLayers = null
        textDraft = ""
        error = null
        if (baseChanged) {
            zoomState.value = 1f
            panState.value = Offset.Zero
        }
        focusManager.clearFocus()
    }

    fun undo() {
        val previous = undoState.value.lastOrNull() ?: return
        redoState.value = (redoState.value + listOf(currentSnapshot())).takeLast(MAX_HISTORY)
        undoState.value = undoState.value.dropLast(1)
        restoreSnapshot(previous)
    }

    fun redo() {
        val next = redoState.value.lastOrNull() ?: return
        undoState.value = (undoState.value + listOf(currentSnapshot())).takeLast(MAX_HISTORY)
        redoState.value = redoState.value.dropLast(1)
        restoreSnapshot(next)
    }

    fun chooseTool(next: EditorTool) {
        if (geometryBusy) return
        focusManager.clearFocus()
        // Every drawing/eraser tool is a mode. Tapping the active tool again
        // returns to selection; it no longer jumps back after one element.
        val resolved = if (next != EditorTool.MOVE && toolState.value == next) EditorTool.MOVE else next
        toolState.value = resolved
        draftState.value = null
        if (resolved != EditorTool.MOVE) selectedIdState.value = null
        error = null
    }

    // ----------------------------------------------------------- view + hit tests

    val fitFactor: Float = if (previewSource.width <= 0 || previewSource.height <= 0) 1f else {
        val cs = canvasSizeState.value
        if (cs.width <= 0 || cs.height <= 0) 1f else min(
            cs.width.toFloat() / previewSource.width.toFloat(),
            cs.height.toFloat() / previewSource.height.toFloat(),
        )
    }

    fun fitScale(cs: IntSize, zoom: Float): Float {
        if (cs.width <= 0 || cs.height <= 0) return 1f
        return min(
            cs.width.toFloat() / previewSource.width.toFloat(),
            cs.height.toFloat() / previewSource.height.toFloat(),
        ) * zoom
    }

    fun imageSize(cs: IntSize, zoom: Float): Size {
        val scale = fitScale(cs, zoom)
        return Size(previewSource.width * scale, previewSource.height * scale)
    }

    fun imageOrigin(cs: IntSize, zoom: Float, pan: Offset): Offset {
        val disp = imageSize(cs, zoom)
        return Offset((cs.width - disp.width) / 2f + pan.x, (cs.height - disp.height) / 2f + pan.y)
    }

    fun normToScreen(norm: Offset, cs: IntSize, zoom: Float, pan: Offset): Offset {
        val disp = imageSize(cs, zoom)
        val origin = imageOrigin(cs, zoom, pan)
        return Offset(origin.x + norm.x * disp.width, origin.y + norm.y * disp.height)
    }

    fun screenToNorm(screen: Offset, cs: IntSize, zoom: Float, pan: Offset): Offset {
        val disp = imageSize(cs, zoom)
        val origin = imageOrigin(cs, zoom, pan)
        return Offset(
            ((screen.x - origin.x) / disp.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
            ((screen.y - origin.y) / disp.height.coerceAtLeast(1f)).coerceIn(0f, 1f),
        )
    }

    fun clampPan(pan: Offset, cs: IntSize, zoom: Float): Offset {
        val disp = imageSize(cs, zoom)
        val maxX = max(0f, (disp.width - cs.width) / 2f)
        val maxY = max(0f, (disp.height - cs.height) / 2f)
        return Offset(pan.x.coerceIn(-maxX, maxX), pan.y.coerceIn(-maxY, maxY))
    }

    fun currentHandlesScreen(): List<Pair<EditHandle, Offset>> {
        val layer = layersState.value.firstOrNull { it.id == selectedIdState.value } ?: return emptyList()
        val cs = canvasSizeState.value
        if (cs.width <= 0 || cs.height <= 0) return emptyList()
        if (layer is TextLayer) {
            val selection = textSelection(layer, previewSource.width, previewSource.height, typeface) ?: return emptyList()
            val points = ArrayList<Pair<EditHandle, Offset>>()
            selection.corners.forEachIndexed { index, point ->
                points += EditHandle.Corner(index) to point
            }
            points += EditHandle.Rotate to selection.rotationHandle
            return points.map { (handle, point) ->
                handle to normToScreen(point, cs, zoomState.value, panState.value)
            }
        }
        val bounds = layerBoundsNorm(layer, previewSource.width, previewSource.height, typeface) ?: return emptyList()
        return handlesFor(layer, bounds).map { (handle, point) ->
            handle to normToScreen(point, cs, zoomState.value, panState.value)
        }
    }

    fun zoomBy(factor: Float) {
        val cs = canvasSizeState.value
        if (cs.width <= 0 || cs.height <= 0) return
        val old = zoomState.value
        val next = (old * factor).coerceIn(1f, 8f)
        val k = next / old
        zoomState.value = next
        panState.value = clampPan(panState.value * k, cs, next)
    }

    fun resetView() {
        zoomState.value = 1f
        panState.value = Offset.Zero
    }

    fun setTextDraft(next: String) {
        textDraft = next.take(MAX_TEXT_CHARS)
        val draftLayer = draftState.value as? TextLayer
        if (draftLayer != null) {
            draftState.value = draftLayer.copy(text = textDraft)
        }
    }

    fun openAddText() {
        focusManager.clearFocus()
        val cs = canvasSizeState.value
        val at = if (cs.width > 0 && cs.height > 0) {
            screenToNorm(Offset(cs.width / 2f, cs.height / 2f), cs, zoomState.value, panState.value)
        } else {
            Offset(0.5f, 0.5f)
        }
        val count = layersState.value.count { it is TextLayer } + 1
        val id = nextIdState.value
        nextIdState.value += 1L
        editingTextId = null
        textEditBaseLayers = null
        textDraft = ""
        selectedIdState.value = null
        toolState.value = EditorTool.MOVE
        draftState.value = TextLayer(
            id = id,
            name = "文字 $count",
            text = "",
            color = defaultColorState.value,
            size = defaultTextSizeState.value,
            x = at.x.coerceIn(0.1f, 0.9f),
            y = at.y.coerceIn(0.1f, 0.9f),
            plate = defaultPlateState.value,
        )
        composingText = true
    }

    fun openEditText(layer: TextLayer) {
        focusManager.clearFocus()
        editingTextId = layer.id
        textDraft = layer.text
        textEditBaseLayers = layersState.value
        layersState.value = layersState.value.filterNot { it.id == layer.id }
        selectedIdState.value = null
        draftState.value = layer
        composingText = true
    }

    fun appendTextDraft(snippet: String) {
        val next = if (textDraft.isBlank()) snippet else "${textDraft.trimEnd()} $snippet"
        setTextDraft(next)
    }

    fun confirmText() {
        val content = textDraft.trim()
        if (content.isEmpty()) return
        val editId = editingTextId
        val draftLayer = draftState.value as? TextLayer
        if (editId != null) {
            val base = textEditBaseLayers ?: layersState.value
            val current = base.firstOrNull { it.id == editId } as? TextLayer
            if (current != null) {
                val updated = current.copy(text = content.take(MAX_TEXT_CHARS))
                if (current.text != updated.text) {
                    pushHistory(EditorSnapshot(baseState.value, base))
                    layersState.value = base.map { if (it.id == editId) updated else it }
                } else {
                    layersState.value = base
                }
                selectedIdState.value = editId
                syncDefaults(updated)
            } else {
                layersState.value = base
            }
        } else if (draftLayer != null) {
            val layer = draftLayer.copy(text = content.take(MAX_TEXT_CHARS))
            pushHistory()
            layersState.value = layersState.value + layer
            selectedIdState.value = layer.id
            syncDefaults(layer)
            toolState.value = EditorTool.MOVE
        }
        composingText = false
        editingTextId = null
        textEditBaseLayers = null
        textDraft = ""
        draftState.value = null
        focusManager.clearFocus()
        hapticTap()
    }

    fun cancelTextEdit() {
        val base = textEditBaseLayers
        if (base != null) {
            layersState.value = base
            selectedIdState.value = editingTextId
        } else {
            selectedIdState.value = null
        }
        composingText = false
        editingTextId = null
        textEditBaseLayers = null
        textDraft = ""
        draftState.value = null
        focusManager.clearFocus()
        hapticTap()
    }

    fun deleteSelected() {
        val id = selectedIdState.value ?: return
        pushHistory()
        layersState.value = layersState.value.filterNot { it.id == id }
        selectedIdState.value = null
        draftState.value = null
        focusManager.clearFocus()
        hapticTap()
    }

    // ------------------------------------------------------- crop / rotate

    /** Flatten current annotations into the base for a geometry operation. */
    fun flattenCurrent(): Bitmap {
        val base = baseState.value
        val currentLayers = layersState.value
        if (currentLayers.isEmpty()) return base
        return renderLayers(base, currentLayers, appContext)
    }

    fun openCrop() {
        if (geometryBusy || applying || composingText) return
        focusManager.clearFocus()
        toolState.value = EditorTool.MOVE
        selectedIdState.value = null
        draftState.value = null
        error = null
        geometryBusy = true
        coroutineScope.launch {
            val flat = withContext(Dispatchers.Default) {
                runCatching { flattenCurrent() }.getOrNull()
            }
            geometryBusy = false
            if (flat == null) {
                error = "无法准备裁剪画面，请重试。"
            } else {
                cropSource = flat
                showCropDialog = true
            }
        }
    }

    fun applyCropRegion(region: CropRegion) {
        if (geometryBusy) return
        val flat = cropSource ?: return
        val sw = flat.width
        val sh = flat.height
        if (sw <= 0 || sh <= 0) return
        val left = (region.left * sw).roundToInt().coerceIn(0, sw - 1)
        val top = (region.top * sh).roundToInt().coerceIn(0, sh - 1)
        val right = ((region.left + region.width) * sw).roundToInt().coerceIn(left + 1, sw)
        val bottom = ((region.top + region.height) * sh).roundToInt().coerceIn(top + 1, sh)
        val cw = right - left
        val ch = bottom - top
        val snapshot = currentSnapshot()
        if (cw == sw && ch == sh) {
            showCropDialog = false
            cropSource = null
            return
        }
        geometryBusy = true
        coroutineScope.launch {
            val cropped = withContext(Dispatchers.Default) {
                runCatching { Bitmap.createBitmap(flat, left, top, cw, ch) }.getOrNull()
            }
            geometryBusy = false
            if (cropped == null) {
                error = "裁剪失败，请重试。"
                return@launch
            }
            if (flat !== baseState.value) runCatching { flat.recycle() }
            pushHistory(snapshot)
            baseState.value = cropped
            layersState.value = emptyList()
            selectedIdState.value = null
            draftState.value = null
            cropSource = null
            showCropDialog = false
            zoomState.value = 1f
            panState.value = Offset.Zero
            toolState.value = EditorTool.MOVE
            hapticTap()
        }
    }

    fun openRotateChooser() {
        if (geometryBusy || applying || composingText) return
        focusManager.clearFocus()
        toolState.value = EditorTool.MOVE
        selectedIdState.value = null
        draftState.value = null
        error = null
        showRotateSheet = true
    }

    fun rotateCurrent(clockwise: Boolean) {
        showRotateSheet = false
        if (geometryBusy || applying) return
        val snapshot = currentSnapshot()
        geometryBusy = true
        coroutineScope.launch {
            val flat = withContext(Dispatchers.Default) {
                runCatching { flattenCurrent() }.getOrNull()
            }
            val rotated = if (flat == null) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    runCatching {
                        val matrix = Matrix().apply { postRotate(if (clockwise) 90f else -90f) }
                        Bitmap.createBitmap(flat, 0, 0, flat.width, flat.height, matrix, true)
                    }.getOrNull()
                }
            }
            geometryBusy = false
            if (rotated == null) {
                error = "旋转失败，请重试。"
                return@launch
            }
            if (flat != null && flat !== baseState.value) runCatching { flat.recycle() }
            pushHistory(snapshot)
            baseState.value = rotated
            layersState.value = emptyList()
            selectedIdState.value = null
            draftState.value = null
            zoomState.value = 1f
            panState.value = Offset.Zero
            toolState.value = EditorTool.MOVE
            hapticTap()
        }
    }

    // ----------------------------------------------------------- gestures

    fun eraseAt(norm: Offset, session: EraseDrag?) {
        val hit = hitTestLayer(layersState.value, norm.x, norm.y, previewSource.width, previewSource.height, typeface) ?: return
        if (session != null) {
            if (!session.historyPushed) {
                pushHistory(EditorSnapshot(baseState.value, session.originalLayers))
                session.historyPushed = true
            }
        } else {
            pushHistory()
        }
        layersState.value = layersState.value.filterNot { it.id == hit.id }
        selectedIdState.value = null
        draftState.value = null
        hapticTap()
    }

    fun beginSingle(startScreen: Offset): CanvasDrag? {
        if (composingText || geometryBusy) return null
        val cs = canvasSizeState.value
        if (cs.width <= 0 || cs.height <= 0) return null
        val startNorm = screenToNorm(startScreen, cs, zoomState.value, panState.value)
        val currentTool = toolState.value
        if (currentTool == EditorTool.MOVE) {
            val selectedLayer = layersState.value.firstOrNull { it.id == selectedIdState.value }
            if (selectedLayer != null) {
                val hitHandle = currentHandlesScreen().firstOrNull { (_, pos) ->
                    (pos - startScreen).getDistance() <= handleHitPx
                }
                if (hitHandle != null) {
                    if (hitHandle.first == EditHandle.Rotate && selectedLayer is TextLayer) {
                        val selection = textSelection(selectedLayer, previewSource.width, previewSource.height, typeface)
                        if (selection != null) {
                            val centerScreen = normToScreen(selection.center, cs, zoomState.value, panState.value)
                            val startAngle = Math.toDegrees(
                                atan2(
                                    (startScreen.y - centerScreen.y).toDouble(),
                                    (startScreen.x - centerScreen.x).toDouble(),
                                ),
                            ).toFloat()
                            return RotateDrag(
                                id = selectedLayer.id,
                                base = layersState.value,
                                center = selection.center,
                                startAngle = startAngle,
                                baseRotation = selectedLayer.rotation,
                            )
                        }
                    }
                    return ResizeDrag(selectedLayer.id, hitHandle.first, layersState.value)
                }
            }
            val hit = hitTestLayer(layersState.value, startNorm.x, startNorm.y, previewSource.width, previewSource.height, typeface)
            if (hit != null) {
                selectLayer(hit)
                return MoveDrag(hit.id, layersState.value, startNorm)
            }
            return PanDrag(startScreen, panState.value)
        }
        if (currentTool == EditorTool.ERASE) {
            val session = EraseDrag(layersState.value)
            eraseAt(startNorm, session)
            return session
        }
        val id = nextIdState.value
        nextIdState.value += 1L
        val color = defaultColorState.value
        val stroke = defaultStrokeState.value
        val layer = when (currentTool) {
            EditorTool.ARROW -> ArrowLayer(
                id, "箭头 ${layersState.value.count { it is ArrowLayer } + 1}", color, stroke, startNorm.x, startNorm.y, startNorm.x, startNorm.y,
            )
            EditorTool.RECT -> RectLayer(
                id, "方框 ${layersState.value.count { it is RectLayer } + 1}", color, stroke, startNorm.x, startNorm.y, startNorm.x, startNorm.y,
            )
            EditorTool.BRUSH -> StrokeLayer(
                id, "画笔 ${layersState.value.count { it is StrokeLayer } + 1}", color, stroke, listOf(startNorm),
            )
            else -> return null
        }
        draftState.value = layer
        return DrawDrag(currentTool)
    }

    fun continueSingle(session: CanvasDrag, screen: Offset) {
        val cs = canvasSizeState.value
        if (cs.width <= 0 || cs.height <= 0) return
        val norm = screenToNorm(screen, cs, zoomState.value, panState.value)
        when (session) {
            is MoveDrag -> {
                val dx = norm.x - session.start.x
                val dy = norm.y - session.start.y
                layersState.value = session.base.map { if (it.id == session.id) translateLayer(it, dx, dy) else it }
            }
            is PanDrag -> {
                panState.value = clampPan(session.basePan + (screen - session.startScreen), cs, zoomState.value)
            }
            is ResizeDrag -> {
                layersState.value = session.base.map {
                    if (it.id == session.id) resizeLayer(it, session.handle, norm, previewSource.width, previewSource.height, typeface) else it
                }
            }
            is EraseDrag -> eraseAt(norm, session)
            is RotateDrag -> {
                val centerScreen = normToScreen(session.center, cs, zoomState.value, panState.value)
                val angle = Math.toDegrees(
                    atan2(
                        (screen.y - centerScreen.y).toDouble(),
                        (screen.x - centerScreen.x).toDouble(),
                    ),
                ).toFloat()
                val degrees = ((session.baseRotation + angle - session.startAngle) % 360f + 360f) % 360f
                layersState.value = session.base.map {
                    if (it.id == session.id && it is TextLayer) it.copy(rotation = degrees) else it
                }
            }
            is DrawDrag -> {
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
        }
    }

    fun finishSingle(session: CanvasDrag) {
        when (session) {
            is MoveDrag -> {
                if (layersState.value != session.base) {
                    pushHistory(EditorSnapshot(baseState.value, session.base))
                    val sel = layersState.value.firstOrNull { it.id == selectedIdState.value }
                    if (sel != null) syncDefaults(sel)
                }
            }
            is ResizeDrag -> {
                if (layersState.value != session.base) {
                    pushHistory(EditorSnapshot(baseState.value, session.base))
                    val sel = layersState.value.firstOrNull { it.id == selectedIdState.value }
                    if (sel != null) syncDefaults(sel)
                }
            }
            is RotateDrag -> {
                if (layersState.value != session.base) {
                    pushHistory(EditorSnapshot(baseState.value, session.base))
                    val sel = layersState.value.firstOrNull { it.id == selectedIdState.value }
                    if (sel != null) syncDefaults(sel)
                }
            }
            is DrawDrag -> {
                val drawn = draftState.value
                if (drawn != null && isMeaningful(drawn)) {
                    pushHistory()
                    layersState.value = layersState.value + drawn
                    selectedIdState.value = null
                    syncDefaults(drawn)
                    hapticTap()
                }
                draftState.value = null
            }
            is PanDrag -> Unit
            is EraseDrag -> Unit
        }
    }

    fun handleTapScreen(screen: Offset) {
        if (composingText || geometryBusy) return
        val cs = canvasSizeState.value
        if (cs.width <= 0 || cs.height <= 0) return
        val norm = screenToNorm(screen, cs, zoomState.value, panState.value)
        if (toolState.value == EditorTool.ERASE) {
            eraseAt(norm, null)
            return
        }
        if (toolState.value != EditorTool.MOVE) return
        val hit = hitTestLayer(layersState.value, norm.x, norm.y, previewSource.width, previewSource.height, typeface)
        if (hit == null) {
            selectedIdState.value = null
        } else {
            selectLayer(hit)
        }
    }

    val preview by produceState<Bitmap?>(previewSource, layers, draft) {
        delay(35)
        value = withContext(Dispatchers.Default) {
            val current = layersState.value + listOfNotNull(draftState.value)
            if (current.isEmpty()) previewSource else {
                runCatching { renderLayers(previewSource, current, appContext) }.getOrNull() ?: previewSource
            }
        }
    }

    val previewBitmap = preview ?: previewSource
    val previewImage = remember(previewBitmap) { previewBitmap.asImageBitmap() }

    val baseChanged = baseState.value !== originalBase
    val hasVisibleContent = layers.any { layer ->
        when (layer) {
            is TextLayer -> layer.text.isNotBlank()
            is StrokeLayer -> layer.points.size > 1
            else -> true
        }
    }

    val focusedSelectedBounds = selected?.let { layerBoundsNorm(it, previewSource.width, previewSource.height, typeface) }

    LaunchedEffect(composingText) {
        if (composingText) {
            delay(180)
            runCatching { textFocus.requestFocus() }
        }
    }

    fun applyEdit() {
        if (applying || geometryBusy) return
        if (!hasVisibleContent && !baseChanged) return
        applying = true
        error = null
        coroutineScope.launch {
            val base = baseState.value
            val snapshot = layersState.value
            val rendered = withContext(Dispatchers.Default) {
                runCatching { renderLayers(base, snapshot, appContext) }.getOrNull()
            }
            applying = false
            if (rendered == null) {
                error = "渲染失败，请重试。"
            } else {
                hapticTap()
                onApply(rendered, snapshot, base)
            }
        }
    }

    BackHandler(enabled = composingText) { cancelTextEdit() }
    BackHandler(enabled = !composingText) { onCancel() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Paper)
            .then(if (applySystemInsets) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier)
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(48.dp).padding(start = 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EditorIconButton(
                    glyph = PixelGlyph.Close,
                    description = if (composingText) "取消文字" else "取消",
                    onClick = { if (composingText) cancelTextEdit() else onCancel() },
                )
                Spacer(Modifier.weight(1f))
                EditorIconButton(
                    glyph = PixelGlyph.ArrowLeft,
                    description = "撤销",
                    enabled = !composingText && undoState.value.isNotEmpty(),
                    onClick = { undo() },
                )
                EditorIconButton(
                    glyph = PixelGlyph.ArrowRight,
                    description = "重做",
                    enabled = !composingText && redoState.value.isNotEmpty(),
                    onClick = { redo() },
                )
                Spacer(Modifier.width(6.dp))
                EditorIconButton(
                    glyph = PixelGlyph.Check,
                    description = when {
                        applying -> "正在生成…"
                        composingText -> "完成文字"
                        else -> applyLabel
                    },
                    enabled = if (composingText) {
                        textDraft.isNotBlank()
                    } else {
                        (hasVisibleContent || baseChanged) && !applying && !geometryBusy
                    },
                    prominent = true,
                    onClick = {
                        if (composingText) {
                            confirmText()
                        } else {
                            applyEdit()
                        }
                    },
                )
            }
            InkRule()

            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Ink),
            ) {
                ComposeCanvas(
                    Modifier
                        .fillMaxSize()
                        .onSizeChanged { canvasSizeState.value = it }
                        .pointerInput(previewSource) {
                            awaitEachGesture {
                                val first = awaitFirstDown(requireUnconsumed = false)
                                val firstPosition = first.position
                                var dragged = false
                                var multi = false
                                var session: CanvasDrag? = null
                                var pinch: PinchStart? = null

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break

                                    if (pressed.size >= 2) {
                                        if (!multi) {
                                            multi = true
                                            // A second finger always takes over as a pinch,
                                            // even if the first finger already started a
                                            // pan, a shape drag or a stroke.
                                            when (val active = session) {
                                                is DrawDrag -> draftState.value = null
                                                is MoveDrag -> layersState.value = active.base
                                                is ResizeDrag -> layersState.value = active.base
                                                is RotateDrag -> layersState.value = active.base
                                                is EraseDrag -> {
                                                    layersState.value = active.originalLayers
                                                    if (active.historyPushed) {
                                                        undoState.value = undoState.value.dropLast(1)
                                                    }
                                                }
                                                else -> Unit
                                            }
                                            session = null
                                            val c = Offset(
                                                pressed.sumOf { it.position.x.toDouble() }.toFloat() / pressed.size,
                                                pressed.sumOf { it.position.y.toDouble() }.toFloat() / pressed.size,
                                            )
                                            val d = (pressed[0].position - pressed[1].position).getDistance()
                                            if (d > 1f) {
                                                pinch = PinchStart(c, d, zoomState.value, panState.value)
                                            }
                                        }
                                        val start = pinch
                                        if (start != null) {
                                            val c = Offset(
                                                pressed.sumOf { it.position.x.toDouble() }.toFloat() / pressed.size,
                                                pressed.sumOf { it.position.y.toDouble() }.toFloat() / pressed.size,
                                            )
                                            val d = (pressed[0].position - pressed[1].position).getDistance()
                                            if (d > 1f) {
                                                val cs = canvasSizeState.value
                                                if (cs.width > 0 && cs.height > 0) {
                                                    val center = Offset(cs.width / 2f, cs.height / 2f)
                                                    val newZoom = (start.zoom * (d / start.distance)).coerceIn(1f, 8f)
                                                    val k = newZoom / start.zoom
                                                    val newPan = c - center - (start.centroid - center - start.pan) * k
                                                    zoomState.value = newZoom
                                                    panState.value = clampPan(newPan, cs, newZoom)
                                                }
                                            }
                                        }
                                        pressed.forEach { it.consume() }
                                        continue
                                    }

                                    if (multi) {
                                        if (pressed.size < 2) break
                                        continue
                                    }

                                    val change = pressed.firstOrNull { it.id == first.id } ?: pressed.first()
                                    if (!dragged) {
                                        if ((change.position - firstPosition).getDistance() <= viewConfiguration.touchSlop) {
                                            continue
                                        }
                                        dragged = true
                                        session = beginSingle(firstPosition)
                                    }
                                    if (session != null) {
                                        continueSingle(session, change.position)
                                        change.consume()
                                    }
                                }
                                if (!multi) {
                                    if (dragged && session != null) {
                                        finishSingle(session)
                                    } else if (!dragged) {
                                        handleTapScreen(firstPosition)
                                    }
                                }
                            }
                        },
                ) {
                    val cs = IntSize(size.width.toInt(), size.height.toInt())
                    if (cs.width > 0 && cs.height > 0) {
                        val disp = imageSize(cs, zoomState.value)
                        val origin = imageOrigin(cs, zoomState.value, panState.value)
                        drawImage(
                            image = previewImage,
                            dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                            dstSize = IntSize(disp.width.roundToInt(), disp.height.roundToInt()),
                            filterQuality = FilterQuality.Medium,
                        )
                        if (selected != null) {
                            val handles = currentHandlesScreen()
                            var outlined = false
                            if (selected is TextLayer) {
                                val selection = textSelection(selected, previewSource.width, previewSource.height, typeface)
                                if (selection != null) {
                                    val pts = selection.corners.map {
                                        normToScreen(it, cs, zoomState.value, panState.value)
                                    }
                                    for (i in 0 until 4) {
                                        drawLine(
                                            Signal,
                                            pts[i],
                                            pts[(i + 1) % 4],
                                            strokeWidth = 1.5.dp.toPx(),
                                        )
                                    }
                                    val rotationScreen = handles.firstOrNull { it.first == EditHandle.Rotate }?.second
                                    if (rotationScreen != null) {
                                        val topMid = Offset(
                                            (pts[0].x + pts[1].x) / 2f,
                                            (pts[0].y + pts[1].y) / 2f,
                                        )
                                        drawLine(
                                            Signal.copy(alpha = 0.55f),
                                            topMid,
                                            rotationScreen,
                                            strokeWidth = 1.dp.toPx(),
                                        )
                                    }
                                    outlined = true
                                }
                            } else if (focusedSelectedBounds != null) {
                                val tl = normToScreen(Offset(focusedSelectedBounds.left, focusedSelectedBounds.top), cs, zoomState.value, panState.value)
                                val br = normToScreen(Offset(focusedSelectedBounds.right, focusedSelectedBounds.bottom), cs, zoomState.value, panState.value)
                                drawRect(
                                    color = Signal,
                                    topLeft = tl,
                                    size = Size((br.x - tl.x).coerceAtLeast(1f), (br.y - tl.y).coerceAtLeast(1f)),
                                    style = Stroke(width = 1.5.dp.toPx()),
                                )
                                outlined = true
                            }
                            if (outlined) {
                                handles.forEach { (handle, sp) ->
                                    if (handle == EditHandle.Rotate) {
                                        val radius = 7.dp.toPx()
                                        drawCircle(Paper, radius, sp)
                                        drawCircle(Signal, radius, sp, style = Stroke(width = 2.dp.toPx()))
                                    } else {
                                        val half = 6.dp.toPx()
                                        drawRect(Paper, topLeft = Offset(sp.x - half, sp.y - half), size = Size(half * 2, half * 2))
                                        drawRect(
                                            Signal,
                                            topLeft = Offset(sp.x - half, sp.y - half),
                                            size = Size(half * 2, half * 2),
                                            style = Stroke(width = 2.dp.toPx()),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                        .background(Paper)
                        .border(1.dp, Ink)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ZoomButton(
                        text = "-",
                        enabled = zoomState.value > 1.001f,
                        onClick = { zoomBy(1f / 1.25f) },
                    )
                    Text(
                        text = "${(zoomState.value * 100f).roundToInt()}%",
                        style = PoemType.tinyCaption,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    ZoomButton(
                        text = "+",
                        enabled = zoomState.value < 7.99f,
                        onClick = { zoomBy(1.25f) },
                    )
                    ZoomButton(
                        text = "适应",
                        enabled = zoomState.value > 1.001f || panState.value != Offset.Zero,
                        onClick = { resetView() },
                    )
                }
            }

            Column(Modifier.fillMaxWidth().background(Paper)) {
                InkRule()
                if (composingText) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        UnderlineField(
                            label = if (editingTextId != null) "编辑文字" else "添加文字",
                            value = textDraft,
                            onValueChange = { setTextDraft(it) },
                            placeholder = "输入文字，或用快捷文字…",
                            singleLine = false,
                            focusRequester = textFocus,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextAction(text = "CQ", onClick = { appendTextDraft("CQ CQ DE") }, underlined = true)
                            Spacer(Modifier.width(10.dp))
                            TextAction(text = "73", onClick = { appendTextDraft("73") }, underlined = true)
                            Spacer(Modifier.width(10.dp))
                            TextAction(text = "QSL", onClick = { appendTextDraft("QSL") }, underlined = true)
                            Spacer(Modifier.width(10.dp))
                            TextAction(
                                text = "日期",
                                onClick = { appendTextDraft(dateStamp(System.currentTimeMillis())) },
                                underlined = true,
                            )
                            Spacer(Modifier.weight(1f))
                            TextAction(text = "取消", onClick = { cancelTextEdit() })
                            Spacer(Modifier.width(8.dp))
                            TextAction(
                                text = "完成",
                                onClick = { confirmText() },
                                underlined = true,
                                enabled = textDraft.isNotBlank(),
                            )
                        }
                    }
                } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EditorToolButton(
                        modifier = Modifier.weight(1f),
                        glyph = PixelGlyph.Move,
                        label = "选择",
                        active = tool == EditorTool.MOVE,
                        onClick = { chooseTool(EditorTool.MOVE) },
                    )
                    EditorToolButton(
                        modifier = Modifier.weight(1f),
                        glyph = PixelGlyph.Brush,
                        label = "涂鸦",
                        active = tool == EditorTool.BRUSH,
                        onClick = { chooseTool(EditorTool.BRUSH) },
                    )
                    EditorToolButton(
                        modifier = Modifier.weight(1f),
                        glyph = PixelGlyph.Text,
                        label = "文字",
                        active = false,
                        onClick = { openAddText() },
                    )
                    EditorToolButton(
                        modifier = Modifier.weight(1f),
                        glyph = PixelGlyph.ArrowRight,
                        label = "箭头",
                        active = tool == EditorTool.ARROW,
                        onClick = { chooseTool(EditorTool.ARROW) },
                    )
                    EditorToolButton(
                        modifier = Modifier.weight(1f),
                        glyph = PixelGlyph.Square,
                        label = "方框",
                        active = tool == EditorTool.RECT,
                        onClick = { chooseTool(EditorTool.RECT) },
                    )
                    EditorToolButton(
                        modifier = Modifier.weight(1f),
                        glyph = PixelGlyph.Eraser,
                        label = "橡皮",
                        active = tool == EditorTool.ERASE,
                        onClick = { chooseTool(EditorTool.ERASE) },
                    )
                    EditorToolButton(
                        modifier = Modifier.weight(1f),
                        glyph = PixelGlyph.Crop,
                        label = "裁剪",
                        active = false,
                        onClick = { openCrop() },
                    )
                    EditorToolButton(
                        modifier = Modifier.weight(1f),
                        glyph = PixelGlyph.Rotate,
                        label = "旋转",
                        active = false,
                        onClick = { openRotateChooser() },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CaptionColor.entries.forEach { option ->
                            val active = (selected?.color ?: defaultColorState.value) == option
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .background(swatch(option))
                                    .border(if (active) 2.dp else 1.dp, if (active) Ink else Rule)
                                    .clickable {
                                        defaultColorState.value = option
                                        val id = selectedIdState.value
                                        if (id != null) {
                                            val current = layersState.value.firstOrNull { it.id == id }
                                            if (current != null && current.color != option) {
                                                pushHistory()
                                                layersState.value = layersState.value.map {
                                                    if (it.id == id) setColor(it, option) else it
                                                }
                                            }
                                        }
                                    },
                            )
                        }
                    }
                    if (selectedText != null) {
                        TextAction(
                            text = "改字",
                            onClick = { openEditText(selectedText) },
                            underlined = true,
                        )
                    }
                    if (selected != null) {
                        TextAction(
                            text = "删除",
                            onClick = { deleteSelected() },
                            color = Signal,
                            underlined = true,
                        )
                    }
                }
                if (selectedText != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PixelLabel(cn = "字号", en = "SIZE")
                        Spacer(Modifier.width(8.dp))
                        Text("${(selectedText.size * 100f).roundToInt()}%", style = PoemType.tinyCaption)
                        Spacer(Modifier.weight(1f))
                        TextAction(
                            text = if (selectedText.plate) "底条 开" else "底条 关",
                            onClick = {
                                val next = !selectedText.plate
                                pushHistory()
                                layersState.value = layersState.value.map {
                                    if (it.id == selectedText.id && it is TextLayer) it.copy(plate = next) else it
                                }
                                defaultPlateState.value = next
                            },
                            underlined = true,
                        )
                    }
                    PixelSlider(
                        value = selectedText.size,
                        range = 0.03f..0.30f,
                        onStart = { pushHistory() },
                        onChange = { value ->
                            layersState.value = layersState.value.map {
                                if (it.id == selectedText.id && it is TextLayer) it.copy(size = value) else it
                            }
                            defaultTextSizeState.value = value
                        },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                } else if (selected != null) {
                    val stroke = when (selected) {
                        is ArrowLayer -> selected.stroke
                        is RectLayer -> selected.stroke
                        is StrokeLayer -> selected.stroke
                        else -> null
                    }
                    if (stroke != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PixelLabel(cn = "线宽", en = "WIDTH")
                            Spacer(Modifier.width(8.dp))
                            Text("${(stroke * 100f).roundToInt()}%", style = PoemType.tinyCaption)
                        }
                        PixelSlider(
                            value = stroke,
                            range = 0.004f..0.03f,
                            onStart = { pushHistory() },
                            onChange = { value ->
                                layersState.value = layersState.value.map {
                                    when {
                                        it.id != selected.id -> it
                                        it is ArrowLayer -> it.copy(stroke = value)
                                        it is RectLayer -> it.copy(stroke = value)
                                        it is StrokeLayer -> it.copy(stroke = value)
                                        else -> it
                                    }
                                }
                                defaultStrokeState.value = value
                            },
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                } else if (tool == EditorTool.ARROW || tool == EditorTool.RECT || tool == EditorTool.BRUSH) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PixelLabel(cn = "线宽", en = "WIDTH")
                        Spacer(Modifier.width(8.dp))
                        Text("${(defaultStrokeState.value * 100f).roundToInt()}%", style = PoemType.tinyCaption)
                    }
                    PixelSlider(
                        value = defaultStrokeState.value,
                        range = 0.004f..0.03f,
                        onStart = {},
                        onChange = { value -> defaultStrokeState.value = value },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                } else if (tool == EditorTool.ERASE) {
                    Text(
                        "点按或划过标注，把它擦掉；再点一次“橡皮”返回选择。",
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                } else {
                    Text(
                        text = if (layers.isEmpty()) {
                            "点“文字”添加文字，或用箭头 / 方框 / 涂鸦在图上画；双指缩放底图。"
                        } else {
                            "点选对象显示控制框；拖动角柄缩放、拖空白平移；再点已选工具可返回选择。"
                        },
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                }
                if (error != null) {
                    NoticeStrip(
                        message = error!!,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }


    }

    if (showCropDialog) {
        cropSource?.let { src ->
            ImageCropDialog(
                source = src,
                onDismiss = {
                    showCropDialog = false
                    cropSource = null
                },
                onApply = { region -> applyCropRegion(region) },
            )
        }
    }

    if (showRotateSheet) {
        PoemBottomSheet(
            title = "旋转",
            cnLabel = "旋转",
            enLabel = "ROTATE",
            onDismiss = { showRotateSheet = false },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text(
                    "旋转会先把当前标注合并进底图；可撤销。之后仍可继续添加标注。",
                    style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                )
                Spacer(Modifier.height(8.dp))
                TextAction(
                    text = "向左旋转 90°",
                    onClick = { rotateCurrent(false) },
                    underlined = true,
                )
                Spacer(Modifier.height(8.dp))
                TextAction(
                    text = "向右旋转 90°",
                    onClick = { rotateCurrent(true) },
                    underlined = true,
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun EditorIconButton(
    glyph: PixelGlyph,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    prominent: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .then(if (prominent) Modifier.background(if (enabled) Ink else Rule) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            PixelGlyph(
                glyph = glyph,
                size = 18.dp,
                tint = when {
                    !enabled -> Faint
                    prominent -> Paper
                    else -> Ink
                },
            )
        }
    }
}

@Composable
private fun EditorToolButton(
    glyph: PixelGlyph,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .background(if (active) Ink else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            PixelGlyph(glyph = glyph, size = 18.dp, tint = if (active) Paper else Ink)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = PoemType.tinyCaption.copy(color = if (active) Ink else Muted),
            maxLines = 1,
        )
    }
}

private sealed interface EditHandle {
    data class Corner(val index: Int) : EditHandle
    data object ArrowStart : EditHandle
    data object ArrowEnd : EditHandle
    data object Rotate : EditHandle
}

private data class TextSelection(
    val corners: List<Offset>,
    val center: Offset,
    val rotationHandle: Offset,
)

private fun textSelection(layer: TextLayer, w: Int, h: Int, typeface: Typeface): TextSelection? {
    if (w <= 0 || h <= 0) return null
    val block = layoutText(layer, w.toFloat(), h.toFloat(), typeface) ?: return null
    val cx = block.x + block.blockW / 2f
    val cy = block.y + block.blockH / 2f
    val rad = Math.toRadians(layer.rotation.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    fun rotate(px: Float, py: Float): Offset {
        val dx = px - cx
        val dy = py - cy
        return Offset(cx + dx * c - dy * s, cy + dx * s + dy * c)
    }
    // Clockwise order around the box, so the selection outline can be drawn
    // as four perimeter edges (TL, TR, BR, BL) without crossing diagonals.
    val blockCorners = listOf(
        rotate(block.x, block.y),
        rotate(block.x + block.blockW, block.y),
        rotate(block.x + block.blockW, block.y + block.blockH),
        rotate(block.x, block.y + block.blockH),
    )
    val handleOffset = max(22f, block.paint.textSize * 0.85f)
    val handle = rotate(cx, block.y - handleOffset)
    return TextSelection(
        corners = blockCorners.map { Offset(it.x / w, it.y / h) },
        center = Offset(cx / w, cy / h),
        rotationHandle = Offset(handle.x / w, handle.y / h),
    )
}

private data class NormalBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

private data class PinchStart(val centroid: Offset, val distance: Float, val zoom: Float, val pan: Offset)

private sealed interface CanvasDrag
private data class MoveDrag(val id: Long, val base: List<EditLayer>, val start: Offset) : CanvasDrag
private data class PanDrag(val startScreen: Offset, val basePan: Offset) : CanvasDrag
private data class ResizeDrag(val id: Long, val handle: EditHandle, val base: List<EditLayer>) : CanvasDrag
private data class DrawDrag(val tool: EditorTool) : CanvasDrag
private data class RotateDrag(
    val id: Long,
    val base: List<EditLayer>,
    val center: Offset,
    val startAngle: Float,
    val baseRotation: Float,
) : CanvasDrag
private class EraseDrag(val originalLayers: List<EditLayer>) : CanvasDrag {
    var historyPushed: Boolean = false
}

private fun layerBoundsNorm(layer: EditLayer, w: Int, h: Int, typeface: Typeface): NormalBounds? {
    if (w <= 0 || h <= 0) return null
    val fw = w.toFloat()
    val fh = h.toFloat()
    return when (layer) {
        is TextLayer -> layoutText(layer, fw, fh, typeface)?.let {
            NormalBounds(it.x / fw, it.y / fh, (it.x + it.blockW) / fw, (it.y + it.blockH) / fh)
        }
        is ArrowLayer -> NormalBounds(
            minOf(layer.x1, layer.x2), minOf(layer.y1, layer.y2),
            maxOf(layer.x1, layer.x2), maxOf(layer.y1, layer.y2),
        )
        is RectLayer -> NormalBounds(
            minOf(layer.x1, layer.x2), minOf(layer.y1, layer.y2),
            maxOf(layer.x1, layer.x2), maxOf(layer.y1, layer.y2),
        )
        is StrokeLayer -> if (layer.points.isEmpty()) null else NormalBounds(
            layer.points.minOf { it.x }, layer.points.minOf { it.y },
            layer.points.maxOf { it.x }, layer.points.maxOf { it.y },
        )
    }
}

private fun handlesFor(layer: EditLayer, bounds: NormalBounds): List<Pair<EditHandle, Offset>> = when (layer) {
    is ArrowLayer -> listOf(
        EditHandle.ArrowStart to Offset(layer.x1, layer.y1),
        EditHandle.ArrowEnd to Offset(layer.x2, layer.y2),
    )
    else -> listOf(
        EditHandle.Corner(0) to Offset(bounds.left, bounds.top),
        EditHandle.Corner(1) to Offset(bounds.right, bounds.top),
        EditHandle.Corner(2) to Offset(bounds.left, bounds.bottom),
        EditHandle.Corner(3) to Offset(bounds.right, bounds.bottom),
    )
}

private fun resizeLayer(
    base: EditLayer,
    handle: EditHandle,
    target: Offset,
    w: Int,
    h: Int,
    typeface: Typeface,
): EditLayer {
    val tx = target.x.coerceIn(0f, 1f)
    val ty = target.y.coerceIn(0f, 1f)
    return when (base) {
        is TextLayer -> {
            if (handle !is EditHandle.Corner) return base
            val selection = textSelection(base, w, h, typeface) ?: return base
            val block = layoutText(base, w.toFloat(), h.toFloat(), typeface) ?: return base
            val cx = block.x + block.blockW / 2f
            val cy = block.y + block.blockH / 2f
            val corner = selection.corners.getOrNull(handle.index) ?: return base
            val oldDistance = Offset(corner.x * w - cx, corner.y * h - cy).getDistance()
            if (oldDistance <= 1f) return base
            val newDistance = Offset(tx * w - cx, ty * h - cy).getDistance()
            base.copy(size = (base.size * (newDistance / oldDistance)).coerceIn(0.03f, 0.30f))
        }
        is ArrowLayer -> when (handle) {
            EditHandle.ArrowStart -> base.copy(x1 = tx, y1 = ty)
            EditHandle.ArrowEnd -> base.copy(x2 = tx, y2 = ty)
            else -> base
        }
        is RectLayer -> {
            if (handle !is EditHandle.Corner) return base
            val left = minOf(base.x1, base.x2)
            val right = maxOf(base.x1, base.x2)
            val top = minOf(base.y1, base.y2)
            val bottom = maxOf(base.y1, base.y2)
            val newLeft = if (handle.index == 0 || handle.index == 2) tx else left
            val newRight = if (handle.index == 1 || handle.index == 3) tx else right
            val newTop = if (handle.index == 0 || handle.index == 1) ty else top
            val newBottom = if (handle.index == 2 || handle.index == 3) ty else bottom
            base.copy(
                x1 = minOf(newLeft, newRight),
                y1 = minOf(newTop, newBottom),
                x2 = maxOf(newLeft, newRight),
                y2 = maxOf(newTop, newBottom),
            )
        }
        is StrokeLayer -> {
            if (handle !is EditHandle.Corner || base.points.isEmpty()) return base
            val left = base.points.minOf { it.x }
            val right = base.points.maxOf { it.x }
            val top = base.points.minOf { it.y }
            val bottom = base.points.maxOf { it.y }
            val newLeft = if (handle.index == 0 || handle.index == 2) tx else left
            val newRight = if (handle.index == 1 || handle.index == 3) tx else right
            val newTop = if (handle.index == 0 || handle.index == 1) ty else top
            val newBottom = if (handle.index == 2 || handle.index == 3) ty else bottom
            val newWidth = (newRight - newLeft).coerceAtLeast(0.004f)
            val newHeight = (newBottom - newTop).coerceAtLeast(0.004f)
            val sx = newWidth / (right - left).coerceAtLeast(0.001f)
            val sy = newHeight / (bottom - top).coerceAtLeast(0.001f)
            base.copy(
                points = base.points.map {
                    Offset(
                        (newLeft + (it.x - left) * sx).coerceIn(0f, 1f),
                        (newTop + (it.y - top) * sy).coerceIn(0f, 1f),
                    )
                },
            )
        }
    }
}

@Composable
private fun ZoomButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(36.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = PoemType.action.copy(
                color = if (enabled) Ink else Faint,
                fontSize = 14.sp,
                lineHeight = 18.sp,
            ),
            maxLines = 1,
        )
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
    onStart: (() -> Unit)? = null,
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
                    onStart?.invoke()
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
    val centerX = block.x + block.blockW / 2f
    val centerY = block.y + block.blockH / 2f
    val rotated = layer.rotation % 360f != 0f
    if (rotated) {
        canvas.save()
        canvas.rotate(layer.rotation, centerX, centerY)
    }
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
    if (rotated) canvas.restore()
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
                val cx = block.x + block.blockW / 2f
                val cy = block.y + block.blockH / 2f
                val rad = Math.toRadians(-layer.rotation.toDouble())
                val dx = x - cx
                val dy = y - cy
                val lx = cx + dx * cos(rad).toFloat() - dy * sin(rad).toFloat()
                val ly = cy + dx * sin(rad).toFloat() + dy * cos(rad).toFloat()
                val rect = RectF(block.x, block.y, block.x + block.blockW, block.y + block.blockH)
                rect.inset(-tol * 0.25f, -tol * 0.25f)
                if (rect.contains(lx, ly)) return layer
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
