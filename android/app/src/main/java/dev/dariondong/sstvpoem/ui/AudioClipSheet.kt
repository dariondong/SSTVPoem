package dev.dariondong.sstvpoem.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dariondong.sstvpoem.core.AudioClip
import dev.dariondong.sstvpoem.core.ClipWaveform
import dev.dariondong.sstvpoem.core.RecordingItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/**
 * Waveform range picker for a recording. The user drags either edge handle to
 * choose a range; the chosen PCM is later copied to a temporary WAV and fed to
 * the normal fast-decode path. The recording itself is never modified.
 */
@Composable
fun AudioClipSheet(
    recording: RecordingItem,
    onDismiss: () -> Unit,
    onDecode: (startMs: Long, endMs: Long) -> Unit,
) {
    var waveform by remember { mutableStateOf<ClipWaveform?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var startFraction by remember { mutableFloatStateOf(0f) }
    var endFraction by remember { mutableFloatStateOf(1f) }
    var canvasWidth by remember { mutableIntStateOf(0) }
    var draggingHandle by remember { mutableIntStateOf(0) }

    LaunchedEffect(recording.fileName) {
        loading = true
        error = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching { AudioClip.waveform(recording.file) }.getOrNull()
        }
        waveform = loaded
        loading = false
        if (loaded == null) {
            error = "无法读取这段录音的波形。"
        } else {
            startFraction = 0f
            endFraction = 1f
        }
    }

    val durationMs = waveform?.info?.durationMs?.takeIf { it > 0L } ?: recording.durationMs
    val minGap = if (durationMs <= 0L) 0.1f else (1000f / durationMs.toFloat()).coerceIn(0.005f, 0.4f)

    PoemBottomSheet(
        title = "选段解码",
        cnLabel = "解码",
        enLabel = "CLIP DECODE",
        onDismiss = onDismiss,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
            Text(
                text = "${dateTimeStamp(recording.createdAtMs)} · ${clockStamp(durationMs)} · ${formatBytes(recording.sizeBytes)}",
                style = PoemType.meta.copy(fontSize = 11.sp),
                maxLines = 1,
            )
            Spacer(Modifier.height(8.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .background(Wash)
                    .border(1.dp, Ink),
            ) {
                if (loading) {
                    Text(
                        text = "正在读取波形…",
                        style = PoemType.meta,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else if (waveform != null) {
                    val data = waveform!!
                    val peaks = data.peaks
                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .onSizeChanged { canvasWidth = it.width }
                            .pointerInput(durationMs, minGap) {
                                detectDragGestures(
                                    onDragStart = { position ->
                                        if (canvasWidth > 0) {
                                            val fraction = (position.x / canvasWidth.toFloat()).coerceIn(0f, 1f)
                                            draggingHandle = if (
                                                abs(fraction - startFraction) <= abs(fraction - endFraction)
                                            ) 1 else 2
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        if (canvasWidth > 0) {
                                            val fraction = (change.position.x / canvasWidth.toFloat()).coerceIn(0f, 1f)
                                            if (draggingHandle == 1) {
                                                startFraction = fraction.coerceIn(0f, endFraction - minGap)
                                            } else {
                                                endFraction = fraction.coerceIn(startFraction + minGap, 1f)
                                            }
                                            change.consume()
                                        }
                                    },
                                )
                            },
                    ) {
                        val top = 10.dp.toPx()
                        val bottom = size.height - 18.dp.toPx()
                        val waveHeight = (bottom - top).coerceAtLeast(1f)
                        val barWidth = size.width / peaks.size.coerceAtLeast(1)
                        val startX = size.width * startFraction
                        val endX = size.width * endFraction
                        // Outside the selection: quiet neutral bars.
                        for (index in peaks.indices) {
                            val x = (index + 0.5f) * barWidth
                            val level = peaks[index].coerceIn(0f, 1f)
                            val height = max(2.dp.toPx(), level * waveHeight)
                            val color = if (x in startX..endX) Ink else Rule
                            drawLine(
                                color = color,
                                start = Offset(x, bottom - height),
                                end = Offset(x, bottom),
                                strokeWidth = barWidth.coerceAtLeast(1f),
                            )
                        }
                        // Selection frame and edge handles.
                        drawRect(
                            color = Signal,
                            topLeft = Offset(startX, top),
                            size = Size((endX - startX).coerceAtLeast(1f), waveHeight),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
                        )
                        for (handleX in listOf(startX, endX)) {
                            drawRect(
                                color = Signal,
                                topLeft = Offset(handleX - 3.dp.toPx(), top - 6.dp.toPx()),
                                size = Size(6.dp.toPx(), 12.dp.toPx()),
                            )
                            drawRect(
                                color = Signal,
                                topLeft = Offset(handleX - 3.dp.toPx(), bottom - 6.dp.toPx()),
                                size = Size(6.dp.toPx(), 12.dp.toPx()),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(clockStamp((startFraction * durationMs).toLong()), style = PoemType.tinyCaption)
                Spacer(Modifier.weight(1f))
                Text(
                    text = "选区 ${clockStamp(((endFraction - startFraction) * durationMs).toLong())}",
                    style = PoemType.tinyCaption,
                )
                Spacer(Modifier.weight(1f))
                Text(clockStamp((endFraction * durationMs).toLong()), style = PoemType.tinyCaption)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "拖两端手柄选区间（≥1 秒）；自动模式从选区下一个 VIS 开始。",
                    style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    modifier = Modifier.weight(1f),
                )
                TextAction(
                    text = "全选",
                    onClick = {
                        startFraction = 0f
                        endFraction = 1f
                    },
                    underlined = true,
                )
            }
            if (error != null) {
                Spacer(Modifier.height(6.dp))
                NoticeStrip(message = error!!)
            }
            }
            Spacer(Modifier.height(8.dp))
            PrimaryAction(
                text = "解码选区",
                caption = "DECODE CLIP",
                active = false,
                enabled = waveform != null && durationMs > 0L,
                onClick = {
                    val startMs = (startFraction * durationMs).toLong().coerceAtLeast(0L)
                    val endMs = (endFraction * durationMs).toLong().coerceAtMost(durationMs)
                    onDecode(startMs, endMs)
                },
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}
