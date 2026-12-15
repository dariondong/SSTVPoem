package dev.dariondong.sstvpoem.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.core.AudioDevices
import dev.dariondong.sstvpoem.core.AudioDeviceOption
import dev.dariondong.sstvpoem.core.ExportUtils
import dev.dariondong.sstvpoem.core.ModeCatalog
import dev.dariondong.sstvpoem.core.SettingsStore
import dev.dariondong.sstvpoem.core.SstvMode
import dev.dariondong.sstvpoem.core.TransmitController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 02 / ENCODER — image to standard SSTV audio.
 *
 * The app never transmits RF. This screen prepares the image at the mode's
 * exact dimensions, lets the user frame it (letterbox or crop), plays the
 * synthesized audio through AudioTrack and can export a WAV for sharing.
 * Playback stops listening first; both controllers enforce that.
 */
@Composable
fun EncodeScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val tx by TransmitController.state.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var selectedModeId by rememberSaveable { mutableIntStateOf(6) }
    var useFit by rememberSaveable { mutableStateOf(true) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var sourceLabel by remember { mutableStateOf("") }
    var editorSource by remember { mutableStateOf<Bitmap?>(null) }
    var loadingSource by remember { mutableStateOf(true) }
    var sourceProblem by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showModeSheet by rememberSaveable { mutableStateOf(false) }
    var showOutputSheet by remember { mutableStateOf(false) }
    var outputDevices by remember { mutableStateOf<List<AudioDeviceOption>>(emptyList()) }
    var exporting by remember { mutableStateOf(false) }

    fun hapticTap() {
        if (settings.haptics) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }
    }

    val mode: SstvMode = ModeCatalog.byId(selectedModeId) ?: ModeCatalog.byId(6) ?: ModeCatalog.all.first()

    fun stopPlaybackIfNeeded() {
        if (tx.playing) TransmitController.stop()
    }

    LaunchedEffect(Unit) {
        val bmp = withContext(Dispatchers.IO) {
            runCatching { loadAssetBitmap(context.applicationContext, "test_card.png") }.getOrNull()
        }
        sourceBitmap = bmp
        loadingSource = false
        sourceLabel = if (bmp != null) "内置测试卡" else ""
        if (bmp == null) sourceProblem = "内置测试卡缺失，请从相册选择一张图像。"
    }

    LaunchedEffect(Unit) {
        outputDevices = withContext(Dispatchers.IO) {
            runCatching { AudioDevices.outputs(context.applicationContext) }.getOrDefault(emptyList())
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            loadingSource = true
            sourceProblem = null
            notice = null
            coroutineScope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching { loadUriBitmap(context.applicationContext, uri) }.getOrNull()
                }
                loadingSource = false
                if (bmp != null) {
                    sourceBitmap = bmp
                    sourceLabel = "来自相册"
                } else {
                    sourceProblem = "无法读取这张图像，请换一张试试。"
                }
            }
        }
    }

    fun pickImage() {
        stopPlaybackIfNeeded()
        notice = null
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun loadTestCard() {
        stopPlaybackIfNeeded()
        sourceProblem = null
        notice = null
        loadingSource = true
        coroutineScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching { loadAssetBitmap(context.applicationContext, "test_card.png") }.getOrNull()
            }
            loadingSource = false
            if (bmp != null) {
                sourceBitmap = bmp
                sourceLabel = "内置测试卡"
            } else {
                sourceProblem = "内置测试卡缺失，请从相册选择一张图像。"
            }
        }
    }

    val prepared by produceState<TxImage?>(
        null,
        sourceBitmap,
        mode.id,
        useFit,
    ) {
        val src = sourceBitmap
        value = if (src == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                runCatching { prepareTxImage(src, mode, useFit) }.getOrNull()
            }
        }
    }

    // Haptic only on natural completion: progress reaches 1 while playing flips off.
    var wasPlaying by remember { mutableStateOf(tx.playing) }
    LaunchedEffect(tx.playing, tx.progress) {
        if (wasPlaying && !tx.playing && tx.progress >= 0.999f && settings.haptics) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }
        wasPlaying = tx.playing
    }

    fun togglePlayback() {
        if (tx.playing) {
            TransmitController.stop()
            hapticTap()
            return
        }
        val image = prepared ?: return
        notice = null
        TransmitController.play(context, mode.id, image.argb)
        hapticTap()
    }

    fun exportWav() {
        val image = prepared ?: return
        if (exporting || tx.playing) return
        exporting = true
        notice = null
        coroutineScope.launch {
            val file = runCatching { TransmitController.exportWav(context, mode.id, image.argb) }.getOrNull()
            exporting = false
            if (file != null) {
                ExportUtils.shareFile(context, file, "audio/wav", "分享 SSTV 编码")
                notice = "WAV 已生成，可在分享面板中保存或发送。"
            } else {
                notice = "导出 WAV 失败，请重试。"
            }
        }
    }

    fun openOutputSheet() {
        stopPlaybackIfNeeded()
        coroutineScope.launch {
            outputDevices = withContext(Dispatchers.IO) {
                runCatching { AudioDevices.outputs(context.applicationContext) }.getOrDefault(emptyList())
            }
            showOutputSheet = true
        }
    }

    val effectiveOutputId = if (settings.txOutputDeviceId == 0 || outputDevices.any { it.id == settings.txOutputDeviceId }) {
        settings.txOutputDeviceId
    } else {
        0
    }
    val outputName = outputDevices.firstOrNull { it.id == effectiveOutputId }?.name ?: "系统默认"
    val preparing = sourceBitmap != null && prepared == null && !loadingSource
    val showProgress = tx.playing || (tx.progress > 0f && tx.totalMs > 0L)
    val estimatedWavMb = withContextlessFormat(
        ((if (tx.totalMs > 0L) tx.totalMs else mode.seconds * 1000L) / 1000.0) * 48_000.0 * 2.0 / (1024.0 * 1024.0),
    )
    val problem = sourceProblem ?: tx.error?.takeIf { it.isNotBlank() }

    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            PageHeader(
                index = "02",
                english = "ENCODER",
                title = "编码",
                subtitle = "把一张图像，交给空气。",
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
                aside = {
                    Text(mode.seconds.toString(), style = PoemType.asideValue)
                    Spacer(Modifier.height(3.dp))
                    PixelLabel(en = "SECONDS")
                },
            )

            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(12.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("PLATE 02", style = PoemType.caption)
                    Text(
                        " / ${mode.name}",
                        style = PoemType.captionMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "VIS ${mode.visCode.toString().padStart(2, '0')} · ${mode.width} × ${mode.height}",
                        style = PoemType.captionMuted,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(6.dp))

                PlateFrame {
                    when {
                        loadingSource || preparing -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("正在准备图像…", style = PoemType.meta)
                            }
                        }
                        prepared != null -> {
                            Image(
                                bitmap = prepared!!.bitmap.asImageBitmap(),
                                contentDescription = "SSTV 编码预览",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        else -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                PixelGlyph(PixelGlyph.Plus, size = 18.dp, tint = Muted)
                                Spacer(Modifier.height(10.dp))
                                Text("选择一张图像", style = PoemType.action)
                                Spacer(Modifier.height(4.dp))
                                Text("或使用内置测试卡", style = PoemType.meta)
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelLabel(cn = "图像", en = "IMAGE")
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            loadingSource -> "读取中…"
                            sourceLabel.isNotEmpty() -> sourceLabel
                            else -> "未选择"
                        },
                        style = PoemType.meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextAction(
                        text = "选择图像",
                        onClick = { pickImage() },
                        underlined = true,
                        enabled = !loadingSource,
                    )
                    Text(
                        text = "·",
                        style = PoemType.meta.copy(fontSize = 15.sp, color = Faint),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                    )
                    TextAction(
                        text = "用测试卡",
                        onClick = { loadTestCard() },
                        underlined = true,
                        enabled = !loadingSource,
                    )
                    Text(
                        text = "·",
                        style = PoemType.meta.copy(fontSize = 15.sp, color = Faint),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                    )
                    TextAction(
                        text = "加文字",
                        onClick = {
                            val current = sourceBitmap
                            if (current != null) {
                                stopPlaybackIfNeeded()
                                notice = null
                                sourceProblem = null
                                editorSource = current
                            }
                        },
                        underlined = true,
                        enabled = !loadingSource && sourceBitmap != null,
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelLabel(cn = "构图", en = "FRAMING")
                    Spacer(Modifier.weight(1f))
                    TextChoice(
                        text = "留边",
                        selected = useFit,
                        onClick = {
                            if (!useFit) {
                                stopPlaybackIfNeeded()
                                useFit = true
                            }
                        },
                    )
                    Spacer(Modifier.width(18.dp))
                    TextChoice(
                        text = "裁切",
                        selected = !useFit,
                        onClick = {
                            if (useFit) {
                                stopPlaybackIfNeeded()
                                useFit = false
                            }
                        },
                    )
                }

                Rule()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clickable { showModeSheet = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        PixelLabel(cn = "模式", en = "MODE")
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = mode.name,
                            style = PoemType.modeValue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text("更换", style = PoemType.action)
                    Spacer(Modifier.width(7.dp))
                    PixelGlyph(PixelGlyph.ArrowRight, size = 10.dp)
                }
                Rule()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable { openOutputSheet() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelLabel(cn = "输出", en = "AUDIO OUT")
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = outputName,
                        style = PoemType.meta.copy(color = Ink),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text("更换", style = PoemType.action)
                    Spacer(Modifier.width(7.dp))
                    PixelGlyph(PixelGlyph.ArrowRight, size = 10.dp)
                }
                Rule()

                if (problem != null) {
                    Spacer(Modifier.height(10.dp))
                    NoticeStrip(message = problem)
                }

                Spacer(Modifier.height(12.dp))
                PrimaryAction(
                    text = if (tx.playing) "停止播放" else "播放编码音频",
                    caption = if (tx.playing) "STOP" else "PLAY SSTV AUDIO",
                    active = tx.playing,
                    enabled = tx.playing || prepared != null,
                    onClick = { togglePlayback() },
                )

                if (showProgress) {
                    Spacer(Modifier.height(10.dp))
                    PixelProgressBar(
                        progress = tx.progress,
                        blocks = 32,
                        height = 4.dp,
                        activeColor = Signal,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (tx.playing) "正在播放" else "播放结束",
                            style = PoemType.meta,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${clockStamp(tx.elapsedMs)} / ${clockStamp(tx.totalMs)}",
                            style = PoemType.tinyCaption,
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextAction(
                        text = if (exporting) "正在生成 WAV…" else "导出 WAV",
                        onClick = { exportWav() },
                        underlined = true,
                        enabled = !exporting && prepared != null && !tx.playing,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "~ $estimatedWavMb MB · 不发射射频",
                        style = PoemType.meta.copy(fontSize = 11.sp),
                    )
                }

                if (notice != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(notice!!, style = PoemType.meta.copy(color = Muted))
                }

                Spacer(Modifier.height(10.dp))
                Rule()
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "应用不发射射频。把音频输出接到电台的 MIC 输入，由电台完成发射；也可以导出 WAV（48 kHz / 16-bit / 单声道）后使用。",
                    style = PoemType.meta.copy(fontSize = 12.sp, lineHeight = 18.sp),
                )
                Spacer(Modifier.height(8.dp))
            }
        }

        if (showModeSheet) {
            ModePickerSheet(
                selectedModeId = selectedModeId,
                allowAuto = false,
                onSelect = { id ->
                    stopPlaybackIfNeeded()
                    selectedModeId = id
                    showModeSheet = false
                    notice = null
                    hapticTap()
                },
                onDismiss = { showModeSheet = false },
            )
        }

        if (showOutputSheet) {
            DevicePickerSheet(
                title = "音频输出",
                cnLabel = "输出",
                enLabel = "OUTPUT",
                devices = outputDevices,
                selectedId = effectiveOutputId,
                onSelect = { id ->
                    SettingsStore.setTxOutputDevice(context, id)
                    showOutputSheet = false
                    hapticTap()
                },
                onDismiss = { showOutputSheet = false },
            )
        }

        val editing = editorSource
        if (editing != null) {
            ImageEditorScreen(
                source = editing,
                applyLabel = "用于编码",
                onCancel = { editorSource = null },
                onApply = { edited ->
                    sourceBitmap = edited
                    sourceLabel = "已加文字"
                    sourceProblem = null
                    notice = "已把文字写入编码图像"
                    editorSource = null
                },
                modifier = Modifier.fillMaxSize(),
                applySystemInsets = false,
            )
        }
    }
}

/** Small pure helper kept outside composition for readability. */
private fun withContextlessFormat(value: Double): String =
    String.format(Locale.US, "%.1f", value)
