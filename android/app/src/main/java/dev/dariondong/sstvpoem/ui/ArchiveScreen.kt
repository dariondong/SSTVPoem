package dev.dariondong.sstvpoem.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.core.ArchiveItem
import dev.dariondong.sstvpoem.core.ArchiveStore
import dev.dariondong.sstvpoem.core.AudioClip
import dev.dariondong.sstvpoem.core.AudioImport
import dev.dariondong.sstvpoem.core.ExportUtils
import dev.dariondong.sstvpoem.core.ModeCatalog
import dev.dariondong.sstvpoem.core.ReceiverController
import dev.dariondong.sstvpoem.core.RecordingItem
import dev.dariondong.sstvpoem.core.RecordingStore
import dev.dariondong.sstvpoem.core.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 03 / ARCHIVE — a contact sheet of received images.
 *
 * Two columns, square-corner keylined plates, mode/date captions. The list is
 * lazy; images decode off the main thread through [rememberArchiveBitmap].
 * Filtering is text-first (全部 / 收藏), consistent with the rest of the UI.
 */
@Composable
fun ArchiveScreen(
    onOpen: (ArchiveItem) -> Unit,
    onGoReceive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val items by ArchiveStore.items.collectAsStateWithLifecycle()
    val recordings by RecordingStore.items.collectAsStateWithLifecycle()
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val decodeModeId = settings.decodeModeId
    val decodeModeLabel = if (decodeModeId == 0) "自动识别 · VIS" else ModeCatalog.name(decodeModeId)
    var showDecodeModeSheet by remember { mutableStateOf(false) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var recordingsMode by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteRecording by remember { mutableStateOf<RecordingItem?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var recordingNotice by remember { mutableStateOf<String?>(null) }
    var clipRecording by remember { mutableStateOf<RecordingItem?>(null) }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(recordingNotice) {
        if (recordingNotice != null) {
            delay(6500)
            recordingNotice = null
        }
    }

    fun exportRecording(item: RecordingItem) {
        coroutineScope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching { ExportUtils.saveWavToDownloads(context.applicationContext, item.file) }.getOrNull()
            }
            recordingNotice = if (path != null) "已导出到 $path" else "导出失败，请重试。"
        }
    }

    fun shareRecording(item: RecordingItem) {
        ExportUtils.shareFile(context, item.file, "audio/wav", "分享 SSTV 录音")
    }

    fun decodeClip(item: RecordingItem, startMs: Long, endMs: Long) {
        coroutineScope.launch {
            val trimmed = withContext(Dispatchers.IO) {
                runCatching { AudioClip.trimToCache(context.applicationContext, item.file, startMs, endMs) }.getOrNull()
            }
            if (trimmed == null) {
                recordingNotice = "无法生成选区 WAV，请调整范围后重试。"
            } else {
                clipRecording = null
                ReceiverController.startFastDecode(context, trimmed, decodeModeId)
                onGoReceive()
            }
        }
    }

    fun importAudio(uri: Uri) {
        importError = null
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { AudioImport.importWav(context, uri) }
            }
            result.onSuccess { file ->
                ReceiverController.startFastDecode(context, file, decodeModeId)
                onGoReceive()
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

    val filtered = remember(items, favoritesOnly) {
        if (favoritesOnly) items.filter { it.favorite } else items
    }
    val rows = remember(filtered) { filtered.chunked(2) }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "header") {
                PageHeader(
                    index = "03",
                    english = "ARCHIVE",
                    title = "档案",
                    subtitle = "从空中收到的，都在这里。",
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
                    aside = {
                        Text(
                            text = (if (recordingsMode) recordings.size else items.size).toString().padStart(2, '0'),
                            style = PoemType.asideValue,
                        )
                        Spacer(Modifier.height(3.dp))
                        PixelLabel(en = if (recordingsMode) "RECORDINGS" else "IMAGES")
                    },
                )
            }
            item(key = "tabs") {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Row(
                        Modifier.padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        TextChoice(
                            text = "图像",
                            selected = !recordingsMode,
                            onClick = { recordingsMode = false },
                        )
                        Spacer(Modifier.width(20.dp))
                        TextChoice(
                            text = "录音",
                            selected = recordingsMode,
                            onClick = { recordingsMode = true },
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = if (recordingsMode) "${recordings.size} 段" else "${items.size} 张",
                            style = PoemType.tinyCaption,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                    Rule(Modifier.padding(horizontal = 20.dp))
                    Spacer(Modifier.height(6.dp))
                }
            }

            if (recordingsMode) {
                item(key = "rec-decode-mode") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            PixelLabel(cn = "解码模式", en = "DECODE MODE")
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = decodeModeLabel,
                                style = PoemType.listTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            TextAction(
                                text = "更换",
                                onClick = { showDecodeModeSheet = true },
                                underlined = true,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "卫星弱信号/没有 VIS 时选具体模式；快速解码、回放、选段解码和导入都按它。",
                            style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        )
                    }
                }
                item(key = "rec-file") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("本地音频", style = PoemType.listTitle)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "选择 WAV，全速解码，不播放声音。",
                                    style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .background(Ink)
                                    .clickable {
                                        importError = null
                                        audioPicker.launch(arrayOf("audio/*"))
                                    }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "选择 WAV",
                                    style = PoemType.button.copy(
                                        color = Paper,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        }
                        if (importError != null) {
                            Spacer(Modifier.height(6.dp))
                            NoticeStrip(message = importError!!)
                        }
                    }
                }
                item(key = "rec-intro") {
                    Text(
                        text = "守听/演示音频按设置自动记录；可全速解码或 2× 回放，图像在接收页保存。",
                        style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 17.sp),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                if (recordings.isEmpty()) {
                    item(key = "rec-empty") {
                        RecordingsEmptyState(onGoReceive = onGoReceive)
                    }
                } else {
                    items(
                        items = recordings,
                        key = { "rec-${it.fileName}" },
                    ) { recording ->
                        RecordingRow(
                            item = recording,
                            onFast = {
                                ReceiverController.startFastDecode(context, recording.file, decodeModeId)
                                onGoReceive()
                            },
                            onReplay = {
                                ReceiverController.startReplay(context, recording.file, decodeModeId)
                                onGoReceive()
                            },
                            onClip = { clipRecording = recording },
                            onExport = { exportRecording(recording) },
                            onShare = { shareRecording(recording) },
                            onDelete = { pendingDeleteRecording = recording },
                        )
                    }
                    item(key = "rec-end") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                            Rule()
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                PixelLabel(cn = "到底", en = "END OF RECORDINGS")
                                Spacer(Modifier.weight(1f))
                                Text("${recordings.size} 段", style = PoemType.tinyCaption)
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            } else {
                item(key = "filters") {
                    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                        Row(
                            Modifier.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            TextChoice(
                                text = "全部",
                                selected = !favoritesOnly,
                                onClick = { favoritesOnly = false },
                            )
                            Spacer(Modifier.width(20.dp))
                            TextChoice(
                                text = "收藏",
                                selected = favoritesOnly,
                                onClick = { favoritesOnly = true },
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = if (favoritesOnly) "${items.count { it.favorite }} 张" else "${items.size} 张",
                                style = PoemType.tinyCaption,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                        Rule(Modifier.padding(horizontal = 20.dp))
                        Spacer(Modifier.height(14.dp))
                    }
                }

                if (rows.isEmpty()) {
                    item(key = "empty") {
                        ArchiveEmptyState(
                            favoritesOnly = favoritesOnly,
                            onGoReceive = onGoReceive,
                            onShowAll = { favoritesOnly = false },
                        )
                    }
                } else {
                    items(
                        items = rows,
                        key = { row -> row.joinToString("+") { it.id } },
                    ) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 0.dp)
                                .padding(bottom = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            row.forEach { item ->
                                ArchiveTile(
                                    item = item,
                                    onClick = { onOpen(item) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (row.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    item(key = "end") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                            Rule()
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                PixelLabel(cn = "到底", en = "END OF ARCHIVE")
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = if (favoritesOnly) "${filtered.size} 张收藏" else "${filtered.size} 张图像",
                                    style = PoemType.tinyCaption,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }

        if (recordingNotice != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                NoticeStrip(message = recordingNotice!!)
            }
        }

        clipRecording?.let { recording ->
            AudioClipSheet(
                recording = recording,
                decodeModeId = decodeModeId,
                onPickMode = { showDecodeModeSheet = true },
                onDismiss = { clipRecording = null },
                onDecode = { startMs, endMs -> decodeClip(recording, startMs, endMs) },
            )
        }

        if (showDecodeModeSheet) {
            ModePickerSheet(
                selectedModeId = decodeModeId,
                allowAuto = true,
                title = "解码模式",
                onSelect = { id ->
                    SettingsStore.setDecodeModeId(context, id)
                    showDecodeModeSheet = false
                },
                onDismiss = { showDecodeModeSheet = false },
            )
        }

        pendingDeleteRecording?.let { recording ->
            PoemConfirmDialog(
                title = "删除这段录音？",
                message = "WAV 文件会从本机删除，无法恢复。",
                confirmLabel = "删除",
                onConfirm = {
                    RecordingStore.delete(context, recording)
                    pendingDeleteRecording = null
                },
                onDismiss = { pendingDeleteRecording = null },
            )
        }
    }
}

@Composable
private fun RecordingRow(
    item: RecordingItem,
    onFast: () -> Unit,
    onReplay: () -> Unit,
    onClip: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = dateTimeStamp(item.createdAtMs),
                    style = PoemType.modeValue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${clockStamp(item.durationMs)} · ${formatBytes(item.sizeBytes)} · ${if (item.source == "DEMO") "演示" else "守听"}",
                    style = PoemType.listSubtitle.copy(fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            TextAction(
                text = "删除",
                onClick = onDelete,
                color = Signal,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextAction(
                text = "快速解码",
                onClick = onFast,
                underlined = true,
            )
            Spacer(Modifier.width(16.dp))
            TextAction(
                text = "回放 2×",
                onClick = onReplay,
                underlined = true,
            )
            Spacer(Modifier.width(12.dp))
            TextAction(
                text = "选段解码",
                onClick = onClip,
                underlined = true,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextAction(
                text = "导出",
                onClick = onExport,
                underlined = true,
            )
            Spacer(Modifier.width(16.dp))
            TextAction(
                text = "分享",
                onClick = onShare,
                underlined = true,
            )
        }
        Rule()
    }
}

@Composable
private fun RecordingsEmptyState(onGoReceive: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        PlateFrame {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.size(5.dp).background(Ink))
                    Box(Modifier.size(5.dp).background(Ink))
                    Box(Modifier.size(5.dp).background(Signal))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "还没有录音。",
                    style = PoemType.epigraph.copy(fontSize = 16.sp, lineHeight = 22.sp),
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    text = "守听或演示时，会自动保存可回放的 WAV。",
                    style = PoemType.subtitle,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        ArrowAction(text = "去守听", onClick = onGoReceive)
    }
}

@Composable
private fun ArchiveTile(
    item: ArchiveItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val file = remember(item.id, item.fileName) { ArchiveStore.file(context, item) }
    val bitmap = rememberArchiveBitmap(file, maxDimension = 440)
    Column(
        modifier = modifier
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "${item.modeName}，${dateStamp(item.createdAtEpochMs)}，点按查看" },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.25f)
                .background(Wash)
                .border(1.dp, Ink),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("NO IMAGE", style = PoemType.tinyCaption.copy(color = Faint))
                }
            }
            if (item.favorite) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .background(Paper)
                        .padding(3.dp),
                ) {
                    PixelGlyph(PixelGlyph.Star, size = 11.dp, tint = Signal)
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.modeName,
                    style = PoemType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = dateStamp(item.createdAtEpochMs),
                    style = PoemType.tinyCaption.copy(color = Muted),
                    maxLines = 1,
                )
            }
            if (!item.complete) {
                Spacer(Modifier.width(4.dp))
                Text("未完成", style = PoemType.tinyCaption.copy(color = Signal))
            }
        }
    }
}

@Composable
private fun ArchiveEmptyState(
    favoritesOnly: Boolean,
    onGoReceive: () -> Unit,
    onShowAll: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        PlateFrame {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.size(5.dp).background(Ink))
                    Box(Modifier.size(5.dp).background(Ink))
                    Box(Modifier.size(5.dp).background(Signal))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (favoritesOnly) "还没有收藏。" else "还没有收到图像。",
                    style = PoemType.epigraph.copy(fontSize = 16.sp, lineHeight = 22.sp),
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    text = if (favoritesOnly) {
                        "在图像详情里点亮收藏，它会出现在这里。"
                    } else {
                        "把电台音频接入，从一次守听开始。"
                    },
                    style = PoemType.subtitle,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (favoritesOnly) {
            ArrowAction(text = "查看全部", onClick = onShowAll)
        } else {
            ArrowAction(text = "去接收", onClick = onGoReceive)
        }
    }
}
