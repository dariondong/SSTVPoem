package dev.dariondong.sstvpoem.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.core.ArchiveItem
import dev.dariondong.sstvpoem.core.ArchiveStore
import dev.dariondong.sstvpoem.core.ExportUtils
import dev.dariondong.sstvpoem.core.ModeCatalog
import dev.dariondong.sstvpoem.core.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Archive detail. The image is the hero; below it, metadata as a plain table,
 * editable notes as underlined fields, and four actions. Edits are saved
 * explicitly with 保存修改, or automatically when leaving the page, so a
 * system back never loses a callsign or note.
 */
@Composable
fun ArchiveDetailScreen(
    item: ArchiveItem,
    onBack: () -> Unit,
    onOpenEdited: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    var callsign by remember(item.id) { mutableStateOf(item.callsign) }
    var frequencyMhz by remember(item.id) { mutableStateOf(item.frequencyMhz) }
    var notes by remember(item.id) { mutableStateOf(item.notes) }
    var showDelete by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeError by remember { mutableStateOf(false) }
    var savingGallery by remember { mutableStateOf(false) }
    var editorSource by remember { mutableStateOf<Bitmap?>(null) }

    val file = remember(item.id, item.fileName) { ArchiveStore.file(context, item) }
    val bitmap = rememberArchiveBitmap(file, maxDimension = 1600, full = true)
    val dirty = callsign.trim() != item.callsign ||
        frequencyMhz.trim() != item.frequencyMhz ||
        notes.trim() != item.notes

    fun hapticTap() {
        if (settings.haptics) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }
    }

    fun saveEdits() {
        if (!dirty) return
        val nextCallsign = callsign.trim()
        val nextMhz = frequencyMhz.trim()
        val nextNotes = notes.trim()
        callsign = nextCallsign
        frequencyMhz = nextMhz
        notes = nextNotes
        ArchiveStore.update(
            context,
            item.copy(
                callsign = nextCallsign,
                frequencyMhz = nextMhz,
                notes = nextNotes,
            ),
        )
        notice = "已保存"
        noticeError = false
    }

    fun saveAndBack() {
        saveEdits()
        onBack()
    }

    fun openEditor() {
        val current = bitmap
        if (current == null) {
            notice = "图像文件缺失，无法编辑。"
            noticeError = true
            return
        }
        if (dirty) saveEdits()
        notice = null
        editorSource = current.asAndroidBitmap()
    }

    BackHandler(enabled = editorSource == null) { saveAndBack() }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2200)
            notice = null
        }
    }

    fun toggleFavorite() {
        ArchiveStore.update(context, item.copy(favorite = !item.favorite))
        if (settings.haptics) hapticTap()
    }

    fun saveToGallery() {
        if (savingGallery) return
        savingGallery = true
        coroutineScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ExportUtils.saveImageToGallery(context, item) }.getOrDefault(false)
            }
            savingGallery = false
            notice = if (ok) "已保存到相册 · Pictures/SITVPoem" else "保存到相册失败。"
            noticeError = !ok
            if (ok && settings.haptics) hapticTap()
        }
    }

    val digital = ModeCatalog.isDigital(item.modeId)
    val vis = ModeCatalog.byId(item.modeId)?.visCode?.takeIf { !digital }
    val heading = callsign.ifBlank { item.modeName }
    val subtitle = buildString {
        append(item.modeName)
        append(" · ")
        append(dateTimeStamp(item.createdAtEpochMs))
    }
    val snrText = if (item.snrDb.isFinite() && item.snrDb > 0f) {
        "${item.snrDb.roundToInt()} dB"
    } else {
        "—"
    }
    val sourceText = when (item.source) {
        "RX" -> "守听接收"
        "DEMO" -> "演示信号"
        "REPLAY" -> "录音回放"
        "FILE" -> "音频文件"
        "EDIT" -> "图像编辑"
        else -> item.source
    }
    val galleryNotice = notice

    val editing = editorSource
    if (editing != null) {
        ImageEditorScreen(
            source = editing,
            applyLabel = "存为新档案",
            onCancel = { editorSource = null },
            onApply = { edited, _, _ ->
                editorSource = null
                coroutineScope.launch {
                    val newItem = withContext(Dispatchers.IO) {
                        runCatching {
                            ArchiveStore.saveEdited(
                                context = context,
                                source = item,
                                width = edited.width,
                                height = edited.height,
                                argb = bitmapToArgb(edited),
                            )
                        }.getOrNull()
                    }
                    if (newItem != null) {
                        notice = "已存为新档案"
                        noticeError = false
                        onOpenEdited(newItem.id)
                    } else {
                        notice = "另存失败。"
                        noticeError = true
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
            applySystemInsets = true,
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Paper)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(start = 6.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphButton(
                glyph = PixelGlyph.ArrowLeft,
                onClick = { saveAndBack() },
                size = 13.dp,
                contentDescription = "返回档案",
            )
            Text(
                text = "档案",
                style = PoemType.action,
                modifier = Modifier
                    .clickable { saveAndBack() }
                    .padding(vertical = 10.dp),
            )
            Spacer(Modifier.weight(1f))
            PixelLabel(en = "PLATE", cn = "图像")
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
                Text("PLATE 03", style = PoemType.caption)
                Text(
                    " / ${item.modeName}",
                    style = PoemType.captionMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        digital -> "9K6 BPSK"
                        vis != null -> "VIS ${vis.toString().padStart(2, '0')}"
                        else -> "SSTV"
                    },
                    style = PoemType.captionMuted,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(6.dp))

            PlateFrame {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "${item.modeName} 收到的图像",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("图像文件缺失", style = PoemType.meta)
                    }
                }
                if (!item.complete) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .background(Paper)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "未完成",
                            style = PoemType.tinyCaption.copy(color = Signal),
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = heading,
                        style = PoemType.sectionTitle.copy(fontSize = 22.sp, lineHeight = 28.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = PoemType.meta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Row(
                    modifier = Modifier
                        .clickable { toggleFavorite() }
                        .padding(vertical = 10.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelGlyph(
                        glyph = PixelGlyph.Star,
                        size = 11.dp,
                        tint = if (item.favorite) Signal else Muted,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (item.favorite) "已收藏" else "收藏",
                        style = PoemType.action.copy(
                            color = if (item.favorite) Signal else Ink,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "图像与备注保存在本机；保存到相册会复制到 Pictures/SITVPoem。",
                    style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(16.dp))
            Rule()
            MetaRow(label = "收到时间", value = dateTimeStamp(item.createdAtEpochMs))
            MetaRow(
                label = "模式",
                value = if (vis != null) "${item.modeName} · VIS ${vis.toString().padStart(2, '0')}" else item.modeName,
            )
            MetaRow(label = "尺寸", value = "${item.width} × ${item.height}")
            MetaRow(
                label = "时长",
                value = if (item.durationMs > 0L) clockStamp(item.durationMs) else "—",
            )
            MetaRow(label = "信噪比", value = snrText)
            MetaRow(label = "来源", value = sourceText)
            MetaRow(
                label = "状态",
                value = if (item.complete) "完整" else "未完成",
                valueColor = if (item.complete) Ink else Signal,
            )

            Spacer(Modifier.height(20.dp))
            PixelLabel(cn = "备注", en = "NOTES")
            Spacer(Modifier.height(12.dp))

            UnderlineField(
                label = "呼号",
                value = callsign,
                onValueChange = { callsign = it.uppercase() },
                placeholder = "如 BA1ABC",
                singleLine = true,
                capitalization = KeyboardCapitalization.Characters,
                imeAction = ImeAction.Next,
            )
            Spacer(Modifier.height(14.dp))
            UnderlineField(
                label = "频率 (MHz)",
                value = frequencyMhz,
                onValueChange = { frequencyMhz = it },
                placeholder = "如 14.230",
                singleLine = true,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
            )
            Spacer(Modifier.height(14.dp))
            UnderlineField(
                label = "备注",
                value = notes,
                onValueChange = { notes = it },
                placeholder = "信号、设备、通联记录……",
                singleLine = false,
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Default,
            )

            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextAction(
                    text = if (dirty) "保存修改" else "已保存",
                    onClick = { saveEdits() },
                    underlined = dirty,
                    enabled = dirty,
                )
                if (notice != null) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = notice ?: "",
                        style = PoemType.meta.copy(color = if (noticeError) Signal else Ink),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Rule()
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextAction(
                    text = "编辑图像",
                    onClick = { openEditor() },
                    enabled = bitmap != null,
                )
                Spacer(Modifier.width(18.dp))
                TextAction(
                    text = if (savingGallery) "正在保存…" else "保存到相册",
                    onClick = { saveToGallery() },
                    enabled = !savingGallery,
                )
                Spacer(Modifier.width(18.dp))
                TextAction(
                    text = "分享",
                    onClick = { ExportUtils.shareImage(context, item) },
                )
                Spacer(Modifier.weight(1f))
                TextAction(
                    text = "删除",
                    onClick = { showDelete = true },
                    color = Signal,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDelete) {
        PoemConfirmDialog(
            title = "删除这张图像？",
            message = "它会从档案中移除，PNG 文件也会被删除。此操作无法撤销。",
            confirmLabel = "删除",
            onConfirm = {
                showDelete = false
                ArchiveStore.delete(context, item)
                if (settings.haptics) hapticTap()
                onBack()
            },
            onDismiss = { showDelete = false },
        )
    }
}

@Composable
private fun MetaRow(
    label: String,
    value: String,
    valueColor: Color = Ink,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 9.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = label,
                style = PoemType.cjkLabel.copy(color = Muted),
                modifier = Modifier.width(88.dp),
            )
            Text(
                text = value,
                style = PoemType.bodySmall.copy(color = valueColor),
                modifier = Modifier.weight(1f),
            )
        }
        Rule()
    }
}
