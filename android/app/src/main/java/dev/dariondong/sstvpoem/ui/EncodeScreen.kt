package dev.dariondong.sstvpoem.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.core.AudioDevices
import dev.dariondong.sstvpoem.core.AudioDeviceOption
import dev.dariondong.sstvpoem.core.EncodePreset
import dev.dariondong.sstvpoem.core.ExportUtils
import dev.dariondong.sstvpoem.core.ModeCatalog
import dev.dariondong.sstvpoem.core.SettingsStore
import dev.dariondong.sstvpoem.core.SstvMode
import dev.dariondong.sstvpoem.core.SstvNative
import dev.dariondong.sstvpoem.core.TransmitController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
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

    var selectedModeId by rememberSaveable { mutableIntStateOf(settings.encodeModeId) }
    var useFit by rememberSaveable { mutableStateOf(settings.encodeUseFit) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var sourceLabel by remember { mutableStateOf("") }
    var showEditor by remember { mutableStateOf(false) }
    var editorBase by remember { mutableStateOf<Bitmap?>(null) }
    var editorLayers by remember { mutableStateOf<List<EditLayer>>(emptyList()) }
    var editorProjectId by remember { mutableStateOf<String?>(null) }
    var editorOriginLabel by remember { mutableStateOf("") }
    var editProjects by remember { mutableStateOf<List<EditProjectMeta>>(emptyList()) }
    var showEditsSheet by remember { mutableStateOf(false) }
    var loadingSource by remember { mutableStateOf(true) }
    var sourceProblem by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showModeSheet by rememberSaveable { mutableStateOf(false) }
    var showOutputSheet by remember { mutableStateOf(false) }
    var showPresetSheet by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var outputDevices by remember { mutableStateOf<List<AudioDeviceOption>>(emptyList()) }
    var exporting by remember { mutableStateOf(false) }
    var showSsdvSheet by remember { mutableStateOf(false) }
    var ssdvCallsign by rememberSaveable { mutableStateOf("SITVPO") }
    var ssdvImageIdText by rememberSaveable { mutableStateOf("1") }
    var ssdvQuality by rememberSaveable { mutableIntStateOf(4) }
    var ssdvLarge by rememberSaveable { mutableStateOf(false) }
    var ssdvBusy by remember { mutableStateOf(false) }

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

    LaunchedEffect(Unit) {
        editProjects = withContext(Dispatchers.IO) {
            runCatching { EditProjectStore.list(context.applicationContext) }.getOrDefault(emptyList())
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
                    editorBase = null
                    editorLayers = emptyList()
                    editorProjectId = null
                    editorOriginLabel = ""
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
                    editorBase = null
                editorLayers = emptyList()
                editorProjectId = null
                editorOriginLabel = ""
            } else {
                sourceProblem = "内置测试卡缺失，请从相册选择一张图像。"
            }
        }
    }

    fun openEditor() {
        val current = sourceBitmap ?: return
        stopPlaybackIfNeeded()
        notice = null
        sourceProblem = null
        if (editorBase == null) {
            editorBase = current
            editorLayers = emptyList()
            editorOriginLabel = sourceLabel
            editorProjectId = null
        }
        showEditor = true
    }

    fun openEditsSheet() {
        stopPlaybackIfNeeded()
        notice = null
        coroutineScope.launch {
            editProjects = withContext(Dispatchers.IO) {
                runCatching { EditProjectStore.list(context.applicationContext) }.getOrDefault(emptyList())
            }
            showEditsSheet = true
        }
    }

    fun openSavedEdit(meta: EditProjectMeta) {
        stopPlaybackIfNeeded()
        notice = null
        coroutineScope.launch {
            val project = withContext(Dispatchers.IO) {
                runCatching { EditProjectStore.load(context.applicationContext, meta.id) }.getOrNull()
            }
            if (project == null) {
                notice = "无法打开这条编辑记录。"
                return@launch
            }
            val flattened = withContext(Dispatchers.Default) {
                runCatching { renderLayers(project.base, project.layers, context.applicationContext) }.getOrNull()
            } ?: project.base
            sourceBitmap = flattened
            sourceLabel = "已编辑图像"
            sourceProblem = null
            editorBase = project.base
            editorLayers = project.layers
            editorOriginLabel = project.meta.sourceLabel.ifBlank { "图像" }
            editorProjectId = project.meta.id
            showEditsSheet = false
            showEditor = true
        }
    }

    fun deleteSavedEdit(meta: EditProjectMeta) {
        coroutineScope.launch {
            withContext(Dispatchers.IO) { EditProjectStore.delete(context.applicationContext, meta.id) }
            editProjects = withContext(Dispatchers.IO) {
                runCatching { EditProjectStore.list(context.applicationContext) }.getOrDefault(emptyList())
            }
            if (editorProjectId == meta.id) editorProjectId = null
            notice = "已删除编辑记录：${meta.name}"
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

    fun saveWav() {
        val image = prepared ?: return
        if (exporting || tx.playing) return
        exporting = true
        notice = null
        coroutineScope.launch {
            val file = runCatching { TransmitController.exportWav(context, mode.id, image.argb) }.getOrNull()
            val savedPath = if (file != null) {
                withContext(Dispatchers.IO) { ExportUtils.saveWavToDownloads(context, file) }
            } else {
                null
            }
            exporting = false
            if (savedPath != null) {
                notice = "WAV 已保存到 $savedPath"
                hapticTap()
            } else {
                notice = "保存 WAV 失败，请重试。"
            }
        }
    }

    fun runSsdvExport(share: Boolean) {
        val src = sourceBitmap ?: return
        if (ssdvBusy || exporting || tx.playing) return
        val callsign = ssdvCallsign.uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }.take(6).ifBlank { "SITVPO" }
        val imageId = ssdvImageIdText.toIntOrNull()?.coerceIn(0, 255) ?: 0
        val quality = ssdvQuality.coerceIn(0, 7)
        val targetW = if (ssdvLarge) 640 else 320
        val targetH = if (ssdvLarge) 480 else 240
        ssdvBusy = true
        notice = null
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val target = makeTargetBitmap(src, targetW, targetH, fit = true)
                    val jpeg = ByteArrayOutputStream().use { out ->
                        if (!target.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                            error("无法压缩 JPEG")
                        }
                        out.toByteArray()
                    }
                    val packets = SstvNative.encodeSsdvJpeg(jpeg, callsign, imageId, quality)
                        ?: error("SSDV 编码失败")
                    val jpg = SstvNative.decodeSsdvPackets(packets)
                        ?: error("SSDV JPEG 解码失败")
                    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                    val stamp = System.currentTimeMillis()
                    val ssdvFile = File(dir, "SITVPoem_SSDV_${imageId}_$stamp.ssdv")
                    val jpgFile = File(dir, "SITVPoem_SSDV_${imageId}_$stamp.jpg")
                    ssdvFile.writeBytes(packets)
                    jpgFile.writeBytes(jpg)
                    Triple(ssdvFile, jpgFile, packets.size)
                }
            }
            ssdvBusy = false
            result.onSuccess { (ssdvFile, jpgFile, bytes) ->
                if (share) {
                    ExportUtils.shareFile(context, ssdvFile, "application/octet-stream", "分享 SSDV 包")
                    notice = "SSDV 包已生成 · ${bytes} 字节（${targetW}×${targetH}，呼号 ${callsign}）"
                    showSsdvSheet = false
                } else {
                    val saved = withContext(Dispatchers.IO) {
                        val p1 = ExportUtils.saveBytesToDownloads(
                            context, ssdvFile.readBytes(), ssdvFile.name, "application/octet-stream",
                        )
                        val p2 = ExportUtils.saveBytesToDownloads(
                            context, jpgFile.readBytes(), jpgFile.name, "image/jpeg",
                        )
                        p1 to p2
                    }
                    if (saved.first != null) {
                        notice = "SSDV 已保存到 ${saved.first}（含 JPEG）"
                        hapticTap()
                        showSsdvSheet = false
                    } else {
                        notice = "保存 SSDV 失败，请重试。"
                    }
                }
            }.onFailure { t ->
                notice = "SSDV 编码失败：${t.message ?: "未知错误"}"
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
    val encodePresets = settings.encodePresets
    val activePreset = encodePresets.firstOrNull {
        it.modeId == selectedModeId && it.useFit == useFit && it.outputDeviceId == effectiveOutputId
    }

    fun presetOutputLabel(id: Int): String =
        if (id == 0) "系统默认" else outputDevices.firstOrNull { it.id == id }?.name ?: "系统默认"

    fun openPresetSheet() {
        stopPlaybackIfNeeded()
        presetName = nextPresetName(settings.encodePresets)
        notice = null
        showPresetSheet = true
    }

    fun applyPreset(preset: EncodePreset) {
        stopPlaybackIfNeeded()
        selectedModeId = preset.modeId
        SettingsStore.setEncodeModeId(context, preset.modeId)
        useFit = preset.useFit
        SettingsStore.setEncodeUseFit(context, preset.useFit)
        SettingsStore.setTxOutputDevice(context, preset.outputDeviceId)
        showPresetSheet = false
        notice = "已载入预设：${preset.name}"
        hapticTap()
    }

    fun savePreset() {
        val trimmed = presetName.trim().take(24)
        if (trimmed.isEmpty()) return
        val existing = settings.encodePresets.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        if (existing == null && settings.encodePresets.size >= 20) {
            notice = "最多保存 20 套预设，请先删除旧预设。"
            return
        }
        val fresh = EncodePreset(
            id = existing?.id ?: System.currentTimeMillis().toString(),
            name = trimmed,
            modeId = selectedModeId,
            useFit = useFit,
            outputDeviceId = effectiveOutputId,
        )
        val next = if (existing != null) {
            settings.encodePresets.map { if (it.id == existing.id) fresh else it }
        } else {
            settings.encodePresets + fresh
        }
        SettingsStore.setEncodePresets(context, next)
        notice = if (existing != null) "已更新预设：$trimmed" else "已保存预设：$trimmed"
        showPresetSheet = false
        hapticTap()
    }

    fun deletePreset(preset: EncodePreset) {
        SettingsStore.setEncodePresets(context, settings.encodePresets.filterNot { it.id == preset.id })
        notice = "已删除预设：${preset.name}"
        hapticTap()
    }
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
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PixelLabel(cn = "预设", en = "PRESETS")
                    Spacer(Modifier.weight(1f))
                    TextAction(
                        text = if (encodePresets.isEmpty()) "存为预设" else "管理预设",
                        onClick = { openPresetSheet() },
                        underlined = true,
                    )
                }
                if (encodePresets.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        encodePresets.forEach { preset ->
                            PresetChip(preset.name, selected = preset.id == activePreset?.id) {
                                applyPreset(preset)
                            }
                        }
                        PresetChip("+ 存为预设", selected = false) { openPresetSheet() }
                    }
                } else {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "保存当前模式、构图与输出；下次一键切回。",
                        style = PoemType.meta.copy(fontSize = 11.sp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Rule()
            }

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
                        text = "编辑图像",
                        onClick = { openEditor() },
                        underlined = true,
                        enabled = !loadingSource && sourceBitmap != null,
                    )
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextAction(
                        text = "编辑记录",
                        onClick = { openEditsSheet() },
                        underlined = true,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (editProjects.isEmpty()) "完成后自动保存，可反复打开继续编辑"
                        else "${editProjects.size} 条已保存编辑，可反复打开",
                        style = PoemType.meta.copy(fontSize = 11.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                                SettingsStore.setEncodeUseFit(context, true)
                            }
                        },
                    )
                    Spacer(Modifier.width(16.dp))
                    TextChoice(
                        text = "裁切",
                        selected = !useFit,
                        onClick = {
                            if (useFit) {
                                stopPlaybackIfNeeded()
                                useFit = false
                                SettingsStore.setEncodeUseFit(context, false)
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
                        text = if (exporting) "正在生成 WAV…" else "保存 WAV",
                        onClick = { saveWav() },
                        underlined = true,
                        enabled = !exporting && prepared != null && !tx.playing,
                    )
                    Spacer(Modifier.width(16.dp))
                    TextAction(
                        text = "分享 WAV",
                        onClick = { exportWav() },
                        underlined = true,
                        enabled = !exporting && prepared != null && !tx.playing,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "~ $estimatedWavMb MB",
                        style = PoemType.meta.copy(fontSize = 11.sp),
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextAction(
                        text = if (ssdvBusy) "正在生成 SSDV…" else "SSDV 包 / JPEG",
                        onClick = {
                            stopPlaybackIfNeeded()
                            showSsdvSheet = true
                        },
                        underlined = true,
                        enabled = sourceBitmap != null && !loadingSource && !ssdvBusy && !exporting && !tx.playing,
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = "通用 SSDV · 256 B 包",
                        style = PoemType.meta.copy(fontSize = 11.sp),
                    )
                }
                Spacer(Modifier.height(8.dp))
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

        if (showSsdvSheet) {
            PoemBottomSheet(
                title = "SSDV 编码",
                cnLabel = "编码",
                enLabel = "SSDV",
                onDismiss = { if (!ssdvBusy) showSsdvSheet = false },
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Text(
                        "把当前图像编成标准 256 字节 SSDV 包（含 Reed-Solomon），可交给 SSDV 接收端或外部工具；同时写出内嵌 JPEG。这是图像/包编码，不含射频调制。",
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    )
                    Spacer(Modifier.height(10.dp))
                    UnderlineField(
                        label = "呼号 / CALLSIGN",
                        value = ssdvCallsign,
                        onValueChange = { raw ->
                            ssdvCallsign = raw.uppercase(Locale.ROOT)
                                .filter { it.isLetterOrDigit() }
                                .take(6)
                        },
                        placeholder = "最多 6 位字母数字",
                        singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    UnderlineField(
                        label = "图像编号 / IMAGE ID",
                        value = ssdvImageIdText,
                        onValueChange = { raw ->
                            ssdvImageIdText = raw.filter { it.isDigit() }.take(3)
                        },
                        placeholder = "0–255",
                        singleLine = true,
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PixelLabel(cn = "图像尺寸", en = "SIZE")
                        Spacer(Modifier.weight(1f))
                        TextAction(
                            text = "320 × 240",
                            onClick = { ssdvLarge = false },
                            color = if (!ssdvLarge) Signal else Muted,
                            underlined = !ssdvLarge,
                        )
                        Spacer(Modifier.width(12.dp))
                        TextAction(
                            text = "640 × 480",
                            onClick = { ssdvLarge = true },
                            color = if (ssdvLarge) Signal else Muted,
                            underlined = ssdvLarge,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PixelLabel(cn = "质量", en = "QUALITY")
                        Spacer(Modifier.width(10.dp))
                        Text("$ssdvQuality", style = PoemType.modeValue)
                        Spacer(Modifier.weight(1f))
                        TextAction(
                            text = "−",
                            onClick = { ssdvQuality = (ssdvQuality - 1).coerceIn(0, 7) },
                            enabled = ssdvQuality > 0,
                        )
                        Spacer(Modifier.width(10.dp))
                        TextAction(
                            text = "+",
                            onClick = { ssdvQuality = (ssdvQuality + 1).coerceIn(0, 7) },
                            enabled = ssdvQuality < 7,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    PrimaryAction(
                        text = if (ssdvBusy) "正在生成…" else "保存 .ssdv",
                        caption = "SAVE PACKETS",
                        active = false,
                        enabled = !ssdvBusy && sourceBitmap != null && !exporting && !tx.playing,
                        onClick = { runSsdvExport(share = false) },
                    )
                    Spacer(Modifier.height(8.dp))
                    TextAction(
                        text = "分享 .ssdv",
                        onClick = { runSsdvExport(share = true) },
                        underlined = true,
                        enabled = !ssdvBusy && sourceBitmap != null && !exporting && !tx.playing,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "SSDV 包保存到 Download/SITVPoem；JPEG 为 SSDV 重建图。图像先按当前源图居中适配到所选尺寸（黑边）。",
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        if (showModeSheet) {
            ModePickerSheet(
                selectedModeId = selectedModeId,
                allowAuto = false,
                onSelect = { id ->
                    stopPlaybackIfNeeded()
                    selectedModeId = id
                    SettingsStore.setEncodeModeId(context, id)
                    showModeSheet = false
                    notice = null
                    hapticTap()
                },
                onDismiss = { showModeSheet = false },
            )
        }

        if (showPresetSheet) {
            PoemBottomSheet(
                title = "编码预设",
                cnLabel = "预设",
                enLabel = "PRESETS",
                onDismiss = { showPresetSheet = false },
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Text("当前配置", style = PoemType.action)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${mode.name} · ${if (useFit) "留边" else "裁切"} · $outputName",
                        style = PoemType.meta.copy(fontSize = 11.sp),
                    )
                    Spacer(Modifier.height(8.dp))
                    UnderlineField(
                        label = "名称",
                        value = presetName,
                        onValueChange = { if (it.length <= 24) presetName = it },
                        placeholder = "如 卫星过境 Robot36",
                        singleLine = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    PrimaryAction(
                        text = "保存为预设",
                        caption = "SAVE PRESET",
                        active = false,
                        enabled = presetName.isNotBlank(),
                        onClick = { savePreset() },
                    )
                    if (encodePresets.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Rule()
                        Spacer(Modifier.height(8.dp))
                        PixelLabel(cn = "已保存", en = "SAVED")
                        Spacer(Modifier.height(4.dp))
                        encodePresets.forEach { preset ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = preset.name + if (preset.id == activePreset?.id) " · 当前" else "",
                                        style = PoemType.listTitle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${ModeCatalog.name(preset.modeId)} · ${if (preset.useFit) "留边" else "裁切"} · ${presetOutputLabel(preset.outputDeviceId)}",
                                        style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextAction(text = "载入", onClick = { applyPreset(preset) }, underlined = true)
                                Spacer(Modifier.width(10.dp))
                                TextAction(text = "删除", onClick = { deletePreset(preset) }, color = Signal)
                            }
                            Rule()
                        }
                    } else {
                        Spacer(Modifier.height(10.dp))
                        Text("还没有保存的预设。", style = PoemType.meta)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        if (showEditsSheet) {
            PoemBottomSheet(
                title = "之前的编辑",
                cnLabel = "编辑",
                enLabel = "EDIT RECORDS",
                onDismiss = { showEditsSheet = false },
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(
                        "这里保存的是可编辑文档：底图 + 文字/图形层。打开后可继续修改，完成时再次自动保存。",
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    )
                    Spacer(Modifier.height(8.dp))
                    if (editProjects.isEmpty()) {
                        Text(
                            "还没有保存的编辑。在编码页点“编辑图像”添加文字/图形，完成后就会出现在这里。",
                            style = PoemType.meta.copy(fontSize = 12.sp),
                        )
                    } else {
                        editProjects.forEach { meta ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(meta.name, style = PoemType.listTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${meta.sourceLabel.ifBlank { "图像" }} · ${editProjectStamp(meta.createdAtEpochMs)} · ${meta.layerCount} 层",
                                        style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextAction(
                                    text = "打开",
                                    onClick = { openSavedEdit(meta) },
                                    underlined = true,
                                )
                                Spacer(Modifier.width(10.dp))
                                TextAction(
                                    text = "删除",
                                    onClick = { deleteSavedEdit(meta) },
                                    color = Signal,
                                )
                            }
                            Rule()
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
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

        if (showEditor) {
            val base = editorBase ?: sourceBitmap
            if (base != null) {
                Dialog(
                    onDismissRequest = { showEditor = false },
                    properties = DialogProperties(
                        usePlatformDefaultWidth = false,
                        decorFitsSystemWindows = false,
                    ),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        ImageEditorScreen(
                            source = base,
                            applyLabel = "用于编码",
                            onCancel = { showEditor = false },
                            onApply = { edited, newLayers, newBase ->
                                sourceBitmap = edited
                                sourceLabel = "已编辑图像"
                                sourceProblem = null
                                notice = "已写入编码图像；编辑已保存，可再次打开"
                                editorLayers = newLayers
                                editorBase = newBase
                                showEditor = false
                                val origin = editorOriginLabel.ifBlank { "图像" }
                                val existingId = editorProjectId
                                coroutineScope.launch {
                                    val meta = withContext(Dispatchers.IO) {
                                        runCatching {
                                            EditProjectStore.save(context.applicationContext, newBase, newLayers, origin, existingId)
                                        }.getOrNull()
                                    }
                                    if (meta != null) {
                                        editorProjectId = meta.id
                                        editProjects = withContext(Dispatchers.IO) {
                                            runCatching { EditProjectStore.list(context.applicationContext) }.getOrDefault(emptyList())
                                        }
                                    } else {
                                        notice = "编辑已应用，但编辑记录保存失败。"
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                            applySystemInsets = true,
                            initialLayers = editorLayers,
                        )
                    }
                }
            }
        }
    }
}

/** Small pure helper kept outside composition for readability. */
private fun withContextlessFormat(value: Double): String =
    String.format(Locale.US, "%.1f", value)


@Composable
private fun PresetChip(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .height(34.dp)
            .background(if (selected) Ink else Paper)
            .then(if (selected) Modifier else Modifier.border(1.dp, Rule))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = PoemType.action.copy(color = if (selected) Paper else Ink, fontSize = 12.sp, lineHeight = 16.sp),
            maxLines = 1,
        )
    }
}

private fun nextPresetName(presets: List<EncodePreset>): String {
    val names = presets.map { it.name }.toSet()
    var index = 1
    while ("预设 $index" in names) index++
    return "预设 $index"
}
