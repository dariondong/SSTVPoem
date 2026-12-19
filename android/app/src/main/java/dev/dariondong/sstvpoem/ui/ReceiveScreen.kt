package dev.dariondong.sstvpoem.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.core.ArchiveStore
import dev.dariondong.sstvpoem.core.AudioImport
import dev.dariondong.sstvpoem.core.ModeCatalog
import dev.dariondong.sstvpoem.core.ReceiverController
import dev.dariondong.sstvpoem.core.ReceiverState
import dev.dariondong.sstvpoem.core.RxPhase
import dev.dariondong.sstvpoem.core.SettingsStore
import dev.dariondong.sstvpoem.core.TransmitController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 01 / RECEIVER.
 *
 * The page is one editorial column: a pixel title, the image plate (or live
 * audio scope), an ink waterfall, mode + telemetry as plain data, then the
 * single black action. All live data comes from [ReceiverController]; this file
 * never touches JNI.
 */
@Composable
fun ReceiveScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by ReceiverController.state.collectAsStateWithLifecycle()
    val frame by ReceiverController.frame.collectAsStateWithLifecycle()
    val sessionImages by ReceiverController.sessionImages.collectAsStateWithLifecycle()
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val tx by TransmitController.state.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var showModeSheet by rememberSaveable { mutableStateOf(false) }
    var showSessionSheet by rememberSaveable { mutableStateOf(false) }
    var permissionMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingModeId by rememberSaveable { mutableIntStateOf(0) }
    var manualSavedFrameSeq by remember { mutableLongStateOf(-1L) }
    var savingManual by remember { mutableStateOf(false) }
    var manualSaveNote by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    val scrollState = rememberScrollState()

    fun hapticTap() {
        if (settings.haptics) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }
    }

    // Demo, recording replay and quick decode all show their result at the top
    // plate; pull the page back there when a playback session starts.
    LaunchedEffect(state.listening, state.fast, state.replay, state.demo) {
        if (state.listening && (state.fast || state.replay || state.demo)) {
            scrollState.animateScrollTo(0)
        }
    }

    fun importAudio(uri: Uri) {
        importError = null
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { AudioImport.importWav(context, uri) }
            }
            result.onSuccess { file ->
                // Keep a manually selected RX mode: weak-VIS audio must not fall
                // back to Auto just because it is imported rather than live.
                val mode = if (!state.auto && state.modeId in 1..21) state.modeId else 0
                ReceiverController.startFastDecode(context, file, mode)
                hapticTap()
            }.onFailure { t ->
                importError = t.message ?: "无法读取音频文件。"
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) importAudio(uri)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED || result[Manifest.permission.RECORD_AUDIO] == true
        if (granted) {
            permissionMessage = null
            ReceiverController.startRx(context, pendingModeId)
            hapticTap()
        } else {
            permissionMessage = "需要麦克风权限，才能开始守听。"
        }
    }

    fun openAppSettings() {
        runCatching {
            val intent = Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun startDemo() {
        permissionMessage = null
        importError = null
        if (tx.playing) TransmitController.stop()
        ReceiverController.startDemo(context)
        hapticTap()
    }

    fun toggleListening() {
        if (state.listening) {
            if (state.demo) ReceiverController.stopDemo(context) else ReceiverController.stopRx(context)
            hapticTap()
            return
        }
        permissionMessage = null
        val selection = if (state.auto) 0 else state.modeId
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ReceiverController.startRx(context, selection)
            hapticTap()
        } else {
            pendingModeId = selection
            val permissions = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            permissionLauncher.launch(permissions)
        }
    }

    // One gentle haptic when a new image is finished (never on every row).
    var lastCompleted by remember { mutableLongStateOf(state.completedSeq) }
    LaunchedEffect(state.completedSeq) {
        if (state.completedSeq != lastCompleted) {
            if (state.completedSeq > lastCompleted && settings.haptics) {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            }
            lastCompleted = state.completedSeq
            manualSaveNote = null
        }
    }

    // A new listening session gets fresh native frame counters; do not carry a
    // saved-frame marker over from the previous session.
    LaunchedEffect(state.listening) {
        if (state.listening) {
            manualSavedFrameSeq = -1L
            manualSaveNote = null
        }
    }

    fun saveCurrent() {
        if (savingManual) return
        val snapshotFrame = frame ?: return
        val snapshotState = state
        savingManual = true
        manualSaveNote = null
        coroutineScope.launch {
            val saved = withContext(Dispatchers.IO) {
                ArchiveStore.saveImage(
                    context = context,
                    width = snapshotFrame.width,
                    height = snapshotFrame.height,
                    argb = snapshotFrame.argb,
                    modeId = snapshotState.modeId,
                    modeName = snapshotState.modeName ?: ModeCatalog.name(snapshotState.modeId),
                    complete = snapshotState.lastComplete,
                    durationMs = snapshotState.elapsedMs,
                    snrDb = snapshotState.snrDb,
                    source = when {
                        snapshotState.fast -> "FILE"
                        snapshotState.replay -> "REPLAY"
                        snapshotState.demo -> "DEMO"
                        else -> "RX"
                    },
                )
            }
            savingManual = false
            if (saved != null) {
                manualSavedFrameSeq = snapshotFrame.seq
                manualSaveNote = "已存入档案"
                hapticTap()
            } else {
                manualSaveNote = "保存失败。"
            }
        }
    }

    val modeId = state.modeId
    val mode = if (modeId != 0) ModeCatalog.byId(modeId) else null
    val selectedModeId = if (state.auto) 0 else modeId
    val modeValue = when {
        mode != null && (state.phase != RxPhase.IDLE || !state.auto) -> mode.name
        state.auto -> "自动识别 · VIS"
        else -> "手动"
    }
    val plateMode = when {
        mode != null -> mode.name
        state.auto -> "AUTO"
        else -> "—"
    }
    val phaseLabel = when (state.phase) {
        RxPhase.IMAGE -> "LIVE"
        RxPhase.COMPLETE -> "DONE"
        RxPhase.INCOMPLETE -> "PARTIAL"
        RxPhase.IDLE -> null
    }
    val digital = ModeCatalog.isDigital(modeId)
    val captionRight = when {
        digital && phaseLabel != null -> "9K6 · $phaseLabel"
        digital -> "9K6 BPSK"
        mode != null && phaseLabel != null -> "VIS ${mode.visCode.toString().padStart(2, '0')} · $phaseLabel"
        mode != null -> "VIS ${mode.visCode.toString().padStart(2, '0')}"
        state.auto -> "AUTO · VIS"
        else -> "MANUAL"
    }
    val listening = state.listening
    val primaryText = when {
        listening && state.fast -> "停止解码"
        listening && state.replay -> "停止回放"
        listening && state.demo -> "停止演示"
        listening -> "停止守听"
        else -> "开始守听"
    }
    val primaryCaption = when {
        listening && state.fast -> "STOP DECODE"
        listening && state.replay -> "STOP REPLAY"
        listening && state.demo -> "STOP DEMO"
        listening -> "STOP"
        else -> "START LISTENING"
    }
    val dataActive = listening || state.phase != RxPhase.IDLE
    val receivedBitmap: ImageBitmap? = remember(frame?.seq) {
        val f = frame
        if (f == null) {
            null
        } else {
            runCatching {
                Bitmap.createBitmap(f.argb, f.width, f.height, Bitmap.Config.ARGB_8888).asImageBitmap()
            }.getOrNull()
        }
    }

    // A frame can be snapshotted even while it is still arriving; a complete or
    // partial final image uses the same bar. Saved state is tied to the frame
    // sequence, so live re-saves and session changes are tracked correctly.
    val imageReady = frame != null &&
        (state.phase == RxPhase.IMAGE || state.phase == RxPhase.COMPLETE || state.phase == RxPhase.INCOMPLETE)
    val frameSeq = frame?.seq ?: -1L
    val autoSaved = settings.autoSave &&
        (state.phase == RxPhase.COMPLETE || state.phase == RxPhase.INCOMPLETE)
    val savedManually = frameSeq >= 0L && manualSavedFrameSeq == frameSeq
    val saved = autoSaved || savedManually
    val saveStatus = when {
        savingManual -> "正在保存…"
        manualSaveNote == "保存失败。" -> "保存失败"
        state.phase == RxPhase.IMAGE && savedManually -> "已保存当前画面 · 继续接收"
        state.phase == RxPhase.IMAGE -> "接收中"
        savedManually -> "已保存"
        autoSaved -> "已自动保存"
        state.phase == RxPhase.INCOMPLETE -> "已收到 · 未完成"
        else -> "已收到"
    }
    val saveSource = when {
        state.fast -> "音频文件"
        state.replay -> "录音回放"
        state.demo -> "演示信号"
        else -> "守听接收"
    }

    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = if (imageReady) 96.dp else 24.dp),
        ) {
            PageHeader(
                index = "01",
                english = "RECEIVER",
                title = "接收",
                subtitle = "来自电台的音频，在本机解成图像。",
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
                aside = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (listening) {
                            SignalMark(size = 8.dp)
                        } else {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .border(1.dp, Ink),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                listening && state.fast -> "快速解码中"
                                listening && state.replay -> "回放中"
                                listening && state.demo -> "演示中"
                                listening -> "守听中"
                                else -> "待机"
                            },
                            style = PoemType.action.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    PixelLabel(
                        en = when {
                            listening && state.fast -> "AUDIO FILE"
                            listening && state.replay -> "AUDIO FILE"
                            listening && state.demo -> "DEMO FILE"
                            else -> "AUDIO IN"
                        },
                    )
                },
            )

            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(12.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("PLATE 01", style = PoemType.caption)
                    Text(
                        " / $plateMode",
                        style = PoemType.captionMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(captionRight, style = PoemType.captionMuted, maxLines = 1)
                }
                Spacer(Modifier.height(6.dp))

                PlateFrame {
                    if (receivedBitmap != null) {
                        Image(
                            bitmap = receivedBitmap,
                            contentDescription = if (digital) "收到的 SSDV 图像" else "收到的 SSTV 图像",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (state.phase == RxPhase.IMAGE) {
                            Canvas(Modifier.matchParentSize()) {
                                val imageAspect = if (frame != null && frame!!.height > 0) {
                                    frame!!.width.toFloat() / frame!!.height.toFloat()
                                } else {
                                    1f
                                }
                                val containerAspect = if (size.height > 0f) size.width / size.height else 1f
                                val drawW: Float
                                val drawH: Float
                                if (imageAspect > containerAspect) {
                                    drawW = size.width
                                    drawH = size.width / imageAspect
                                } else {
                                    drawH = size.height
                                    drawW = size.height * imageAspect
                                }
                                val left = (size.width - drawW) / 2f
                                val top = (size.height - drawH) / 2f
                                val y = top + state.progress.coerceIn(0f, 1f) * drawH
                                drawLine(
                                    color = Signal,
                                    start = Offset(left, y),
                                    end = Offset(left + drawW, y),
                                    strokeWidth = 1.5.dp.toPx(),
                                )
                            }
                        }
                    } else {
                        AudioScope(state = state)
                    }
                }

                Spacer(Modifier.height(8.dp))
                if (digital) {
                    DigitalPanel()
                } else {
                    SpectrumPanel(
                        spectrum = state.spectrum,
                        active = listening,
                    )
                }

                Spacer(Modifier.height(4.dp))
                Rule()
                ModeRow(value = modeValue, onClick = { showModeSheet = true })
                Rule()
                TelemetryRow(state = state, dataActive = dataActive, digital = digital)

                val errorText = permissionMessage ?: state.error
                if (errorText != null) {
                    Spacer(Modifier.height(8.dp))
                    NoticeStrip(
                        message = errorText,
                        actionLabel = if (permissionMessage != null) "打开系统设置" else null,
                        onAction = if (permissionMessage != null) {
                            { openAppSettings() }
                        } else {
                            null
                        },
                    )
                }

                Spacer(Modifier.height(12.dp))
                PrimaryAction(
                    text = primaryText,
                    caption = primaryCaption,
                    active = listening,
                    onClick = { toggleListening() },
                )

                if (sessionImages.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PixelLabel(cn = "本次接收", en = "THIS PASS")
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${sessionImages.size} 张",
                            style = PoemType.tinyCaption,
                        )
                        Spacer(Modifier.width(10.dp))
                        TextAction(
                            text = "查看",
                            underlined = true,
                            onClick = { showSessionSheet = true },
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!listening) {
                        TextAction(
                            text = "播放演示信号",
                            onClick = { startDemo() },
                            underlined = true,
                        )
                        Spacer(Modifier.width(14.dp))
                        TextAction(
                            text = "快速解码音频",
                            onClick = {
                                importError = null
                                audioPicker.launch(arrayOf("audio/*"))
                            },
                            underlined = true,
                        )
                        Spacer(Modifier.weight(1f))
                    } else {
                        Text(
                            when {
                                state.fast -> "音频文件 · 全速解码"
                                state.replay -> "录音回放 · 2× 速度"
                                state.demo -> "演示信号 · 2× 速度"
                                else -> "音频只在本机处理"
                            },
                            style = PoemType.meta.copy(fontSize = 11.sp),
                        )
                        Spacer(Modifier.weight(1f))
                        if (settings.autoRecord && !state.replay && !state.fast) {
                            Box(Modifier.size(5.dp).background(Signal))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "录音中",
                                style = PoemType.tinyCaption.copy(color = Signal),
                            )
                        } else {
                            Text(
                                if (state.fast) "PCM16" else "48 KHZ / PCM16",
                                style = PoemType.tinyCaption,
                            )
                        }
                    }
                }

                if (importError != null) {
                    Spacer(Modifier.height(8.dp))
                    NoticeStrip(message = importError!!)
                }

                Spacer(Modifier.height(18.dp))
                Epigraph()
                Spacer(Modifier.height(8.dp))
            }
        }

        if (imageReady) {
            ImageSaveBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                status = saveStatus,
                detail = "${state.modeName ?: ModeCatalog.name(state.modeId)} · $saveSource",
                actionLabel = when {
                    savingManual -> "保存中…"
                    saved -> "再存一份"
                    state.phase == RxPhase.IMAGE -> "保存当前"
                    else -> "保存图像"
                },
                primary = !saved,
                enabled = !savingManual,
                onSave = { saveCurrent() },
            )
        }

        if (showModeSheet) {
            ModePickerSheet(
                selectedModeId = selectedModeId,
                allowAuto = true,
                onSelect = { id ->
                    permissionMessage = null
                    ReceiverController.setMode(id)
                    showModeSheet = false
                    hapticTap()
                },
                onDismiss = { showModeSheet = false },
            )
        }

        if (showSessionSheet) {
            SessionImagesSheet(
                images = sessionImages,
                onDismiss = { showSessionSheet = false },
            )
        }
    }
}

/**
 * Sticky save strip at the bottom of the receive page. It is always present
 * after an image (even a partial one) finishes: with auto-save off it is the
 * manual "保存图像" action; once saved (automatically or manually) it becomes
 * "再存一份" so a second copy is still possible. It sits above the tab bar and
 * never covers the image.
 */
@Composable
private fun ImageSaveBar(
    status: String,
    detail: String,
    actionLabel: String,
    primary: Boolean,
    enabled: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().background(Paper)) {
        InkRule()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = status,
                    style = PoemType.action.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = detail,
                    style = PoemType.meta.copy(fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .height(40.dp)
                    .background(if (primary) Ink else Paper)
                    .then(if (primary) Modifier else Modifier.border(1.dp, Ink))
                    .clickable(enabled = enabled, onClick = onSave)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionLabel,
                    style = PoemType.button.copy(
                        color = if (primary) Paper else Ink,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ModeRow(value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            PixelLabel(cn = "模式", en = "MODE")
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = PoemType.modeValue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text("更换", style = PoemType.action)
        Spacer(Modifier.width(7.dp))
        PixelGlyph(PixelGlyph.ArrowRight, size = 10.dp)
    }
}

/**
 * The digital receiver has no 600–2800 Hz SSTV waterfall. This strip keeps the
 * same footprint and typography as [SpectrumPanel] but shows only honest SSDV
 * information: 9k6 BPSK/CCSDS, 48 kHz audio and the 12 kHz IF contract.
 */
@Composable
private fun DigitalPanel() {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelLabel(cn = "数字", en = "DIGITAL")
            Spacer(Modifier.weight(1f))
            Text("9K6 BPSK / CCSDS", style = PoemType.tinyCaption.copy(letterSpacing = 0.3.sp))
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink))
        Box(
            Modifier.fillMaxWidth().height(58.dp).background(Paper),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                "SSDV 数字图像 · 缺包处显示灰块 · EOI 后标 DONE",
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                modifier = Modifier.padding(horizontal = 10.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Rule))
        Row(
            Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("48 kHz", style = PoemType.tinyCaption)
            Spacer(Modifier.weight(1f))
            Text("12 kHz IF", style = PoemType.tinyCaption)
            Spacer(Modifier.weight(1f))
            Text("SSDV · ASRTU-1", style = PoemType.tinyCaption)
        }
    }
}

/**
 * Four plain data columns separated by hairlines: input level, SNR, progress,
 * time. Values are pixel numerals; units sit in the label or as small suffixes.
 */
@Composable
private fun TelemetryRow(state: ReceiverState, dataActive: Boolean, digital: Boolean = false) {
    val level = dbValue(state.levelDb, dataActive)
    val snr = snrValue(state.snrDb, dataActive)
    val hasImage = state.phase != RxPhase.IDLE
    val progress = if (hasImage) percentValue(state.progress) else "—"
    val elapsed = if (dataActive || hasImage) clockStamp(state.elapsedMs) else "00:00"
    val levelFraction = if (dataActive) ((state.levelDb + 60f) / 60f).coerceIn(0f, 1f) else 0f
    val snrFraction = if (dataActive) (state.snrDb / 40f).coerceIn(0f, 1f) else 0f
    val stateLabel = when (state.phase) {
        RxPhase.IMAGE -> "LIVE"
        RxPhase.COMPLETE -> "DONE"
        RxPhase.INCOMPLETE -> "PARTIAL"
        RxPhase.IDLE -> "—"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        TelemetryCell(
            modifier = Modifier.weight(1f),
            cn = "输入",
            en = "dBFS",
            value = level,
            unit = null,
            meter = levelFraction,
            meterTint = Ink,
        )
        TelemetryDivider()
        if (digital) {
            TelemetryCell(
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                cn = "数字",
                en = "DIGITAL",
                value = "9K6",
                unit = null,
                meter = null,
            )
            TelemetryDivider()
            TelemetryCell(
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                cn = "状态",
                en = "STATE",
                value = stateLabel,
                unit = null,
                meter = null,
            )
        } else {
            TelemetryCell(
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                cn = "信噪",
                en = "SNR",
                value = snr,
                unit = "dB",
                meter = snrFraction,
                meterTint = Signal,
            )
            TelemetryDivider()
            TelemetryCell(
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                cn = "进度",
                en = "RX",
                value = progress,
                unit = "%",
                meter = null,
            )
        }
        TelemetryDivider()
        TelemetryCell(
            modifier = Modifier.weight(1f).padding(start = 10.dp),
            cn = "已用",
            en = "TIME",
            value = elapsed,
            unit = null,
            meter = null,
        )
    }
}

@Composable
private fun TelemetryDivider() {
    Box(
        Modifier
            .padding(top = 2.dp)
            .width(1.dp)
            .height(44.dp)
            .background(Rule),
    )
}

@Composable
private fun TelemetryCell(
    modifier: Modifier,
    cn: String,
    en: String,
    value: String,
    unit: String?,
    meter: Float?,
    meterTint: Color = Ink,
) {
    Column(modifier) {
        PixelLabel(cn = cn, en = en)
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = PoemType.telemetryValue,
                maxLines = 1,
                softWrap = false,
            )
            if (unit != null) {
                Spacer(Modifier.width(2.dp))
                Text(
                    text = unit,
                    style = PoemType.telemetryUnit,
                    modifier = Modifier.padding(bottom = 3.dp),
                    maxLines = 1,
                )
            }
        }
        if (meter != null) {
            Spacer(Modifier.height(5.dp))
            PixelMeter(
                value = meter,
                modifier = Modifier.fillMaxWidth(),
                blocks = 12,
                tint = meterTint,
            )
        }
    }
}

/**
 * Idle / listening scope. A dotted graph-paper grid, a dashed centre line and a
 * stepped dot-matrix trace. The newest two samples are signal red. When the
 * receiver is not listening the centre carries the quiet "air is quiet" copy.
 */
@Composable
private fun AudioScope(state: ReceiverState) {
    val listening = state.listening
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val spacing = 14.dp.toPx()
            val dotRadius = 0.8.dp.toPx()
            val dotColor = Rule.copy(alpha = 0.55f)
            var x = spacing / 2f
            while (x < size.width) {
                var y = spacing / 2f
                while (y < size.height) {
                    drawCircle(dotColor, dotRadius, Offset(x, y))
                    y += spacing
                }
                x += spacing
            }
            val centerY = size.height / 2f
            drawLine(
                color = Rule,
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 5.dp.toPx())),
            )
            if (listening && state.waveform.isNotEmpty()) {
                val points = state.waveform
                val cellW = size.width / (points.size - 1).coerceAtLeast(1)
                val amp = size.height * 0.36f
                val sq = 2.4.dp.toPx()
                points.forEachIndexed { index, raw ->
                    val v = if (raw.isFinite()) raw.coerceIn(-1.5f, 1.5f) else 0f
                    val px = index * cellW
                    val py = (centerY - v * amp).coerceIn(sq, size.height - sq)
                    val color = if (index >= points.size - 2) Signal else Ink
                    drawRect(
                        color = color,
                        topLeft = Offset(px - sq / 2f, py - sq / 2f),
                        size = Size(sq, sq),
                    )
                }
            }
        }
        if (!listening) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(5.dp).background(Ink))
                    Box(Modifier.size(5.dp).background(Ink))
                    Box(Modifier.size(5.dp).background(Signal))
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "空中暂时安静。",
                    style = PoemType.epigraph.copy(fontSize = 16.sp, lineHeight = 22.sp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "STANDBY / START LISTENING",
                    style = PoemType.tinyCaption.copy(letterSpacing = 0.35.sp, color = Muted),
                )
            }
        }
    }
}
