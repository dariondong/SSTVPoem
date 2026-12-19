package dev.dariondong.sstvpoem.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.BuildConfig
import dev.dariondong.sstvpoem.core.ArchiveStore
import dev.dariondong.sstvpoem.core.AudioDevices
import dev.dariondong.sstvpoem.core.AudioDeviceOption
import dev.dariondong.sstvpoem.core.RecordingStore
import dev.dariondong.sstvpoem.core.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 04 / SETTINGS. Plain rows, hairline section rules, custom block switches.
 * Device rows open a bottom sheet; the rest persist through SettingsStore.
 * Everything here is a real setting consumed by the receiver/encoder; there
 * are no decorative toggles.
 */
@Composable
fun SettingsScreen(onOpenAbout: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val items by ArchiveStore.items.collectAsStateWithLifecycle()
    val storageBytes by ArchiveStore.storageBytes.collectAsStateWithLifecycle()
    val recordings by RecordingStore.items.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var inputDevices by remember { mutableStateOf<List<AudioDeviceOption>>(emptyList()) }
    var outputDevices by remember { mutableStateOf<List<AudioDeviceOption>>(emptyList()) }
    var inputsLoaded by remember { mutableStateOf(false) }
    var outputsLoaded by remember { mutableStateOf(false) }
    var showInputSheet by remember { mutableStateOf(false) }
    var showOutputSheet by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showClearRecordings by remember { mutableStateOf(false) }

    fun hapticTap() {
        if (settings.haptics) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        }
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            val ins = runCatching { AudioDevices.inputs(context.applicationContext) }.getOrDefault(emptyList())
            val outs = runCatching { AudioDevices.outputs(context.applicationContext) }.getOrDefault(emptyList())
            ins to outs
        }
        inputDevices = loaded.first
        outputDevices = loaded.second
        inputsLoaded = true
        outputsLoaded = true
    }

    fun openInputSheet() {
        coroutineScope.launch {
            inputDevices = withContext(Dispatchers.IO) {
                runCatching { AudioDevices.inputs(context.applicationContext) }.getOrDefault(emptyList())
            }
            inputsLoaded = true
            showInputSheet = true
        }
    }

    fun openOutputSheet() {
        coroutineScope.launch {
            outputDevices = withContext(Dispatchers.IO) {
                runCatching { AudioDevices.outputs(context.applicationContext) }.getOrDefault(emptyList())
            }
            outputsLoaded = true
            showOutputSheet = true
        }
    }

    val effectiveInputId = if (settings.rxInputDeviceId == 0 || inputDevices.any { it.id == settings.rxInputDeviceId }) {
        settings.rxInputDeviceId
    } else {
        0
    }
    val effectiveOutputId = if (settings.txOutputDeviceId == 0 || outputDevices.any { it.id == settings.txOutputDeviceId }) {
        settings.txOutputDeviceId
    } else {
        0
    }
    val inputName = when {
        !inputsLoaded -> "读取中…"
        effectiveInputId == 0 -> "系统默认"
        else -> inputDevices.firstOrNull { it.id == effectiveInputId }?.name ?: "系统默认"
    }
    val outputName = when {
        !outputsLoaded -> "读取中…"
        effectiveOutputId == 0 -> "系统默认"
        else -> outputDevices.firstOrNull { it.id == effectiveOutputId }?.name ?: "系统默认"
    }

    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            PageHeader(
                index = "04",
                english = "SETTINGS",
                title = "设置",
                subtitle = "输入、输出与偏好。",
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
            )

            Column(Modifier.padding(horizontal = 20.dp)) {
                SettingsSection("01", "输入", "INPUT")
                LinkRow(
                    label = "接收设备",
                    value = inputName,
                    description = "守听输入；可选耳机、USB 声卡或线路输入。",
                    onClick = { openInputSheet() },
                )
                SwitchRow(
                    label = "优先使用未处理音频",
                    description = "关闭系统降噪/AGC，适合电台音频；下次守听生效。",
                    checked = settings.preferUnprocessed,
                    onCheckedChange = { SettingsStore.setPreferUnprocessed(context, it) },
                )
                SwitchRow(
                    label = "保持屏幕常亮",
                    description = "守听/播放时保持常亮。",
                    checked = settings.keepScreenOn,
                    onCheckedChange = { SettingsStore.setKeepScreenOn(context, it) },
                )
                SwitchRow(
                    label = "触感反馈",
                    description = "开始、停止和接收完成时轻震。",
                    checked = settings.haptics,
                    onCheckedChange = { SettingsStore.setHaptics(context, it) },
                )

                SettingsSection("02", "输出", "OUTPUT")
                LinkRow(
                    label = "音频输出设备",
                    value = outputName,
                    description = "播放编码时使用；接电台可选耳机或 USB 声卡。下次播放生效。",
                    onClick = { openOutputSheet() },
                )

                SettingsSection("03", "接收", "RECEPTION")
                SwitchRow(
                    label = "自动保存收到的图像",
                    description = "完成即存档；关闭后在接收页手动保存。",
                    checked = settings.autoSave,
                    onCheckedChange = { SettingsStore.setAutoSave(context, it) },
                )
                SwitchRow(
                    label = "接收时自动录音",
                    description = "守听时保存 WAV（未解出图像也保留），可在档案→录音回放；演示解出图像才保留。下次会话生效。",
                    checked = settings.autoRecord,
                    onCheckedChange = { SettingsStore.setAutoRecord(context, it) },
                )

                SettingsSection("04", "档案", "ARCHIVE")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = items.isNotEmpty(), onClick = { showClearDialog = true })
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "清空档案",
                            style = PoemType.listTitle.copy(
                                color = if (items.isNotEmpty()) Signal else Faint,
                            ),
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${items.size} 张图像 · ${formatStorage(storageBytes)}。删除后无法恢复。",
                            style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    PixelGlyph(
                        PixelGlyph.Close,
                        size = 10.dp,
                        tint = if (items.isNotEmpty()) Signal else Faint,
                    )
                }
                Rule()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = recordings.isNotEmpty(), onClick = { showClearRecordings = true })
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "清空录音",
                            style = PoemType.listTitle.copy(
                                color = if (recordings.isNotEmpty()) Signal else Faint,
                            ),
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${recordings.size} 段 · ${formatBytes(recordings.sumOf { it.sizeBytes })}。删除后无法恢复。",
                            style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    PixelGlyph(
                        PixelGlyph.Close,
                        size = 10.dp,
                        tint = if (recordings.isNotEmpty()) Signal else Faint,
                    )
                }
                Rule()

                SettingsSection("05", "关于", "ABOUT")
                LinkRow(
                    label = "关于 SITV Poem",
                    value = "版本 v${BuildConfig.VERSION_NAME}",
                    description = "检查更新、开源许可、致谢与隐私。",
                    actionLabel = "打开",
                    onClick = onOpenAbout,
                )
                Spacer(Modifier.height(10.dp))
            }
        }

        if (showInputSheet) {
            DevicePickerSheet(
                title = "接收设备",
                cnLabel = "输入",
                enLabel = "INPUT",
                devices = inputDevices,
                selectedId = effectiveInputId,
                onSelect = { id ->
                    SettingsStore.setRxInputDevice(context, id)
                    showInputSheet = false
                    hapticTap()
                },
                onDismiss = { showInputSheet = false },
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
        if (showClearDialog) {
            PoemConfirmDialog(
                title = "清空全部档案？",
                message = "将删除 ${items.size} 张图像及其备注，无法恢复。",
                confirmLabel = "清空",
                onConfirm = {
                    showClearDialog = false
                    ArchiveStore.clear(context)
                    hapticTap()
                },
                onDismiss = { showClearDialog = false },
            )
        }
        if (showClearRecordings) {
            PoemConfirmDialog(
                title = "清空全部录音？",
                message = "将删除 ${recordings.size} 段 WAV，无法恢复。",
                confirmLabel = "清空",
                onConfirm = {
                    showClearRecordings = false
                    RecordingStore.clear(context)
                    hapticTap()
                },
                onDismiss = { showClearRecordings = false },
            )
        }
    }
}

@Composable
private fun SettingsSection(number: String, cn: String, en: String) {
    Spacer(Modifier.height(22.dp))
    Rule()
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(number, style = PoemType.pixelLabel.copy(color = Signal))
        Spacer(Modifier.width(8.dp))
        Text(cn, style = PoemType.cjkLabelInk)
        Spacer(Modifier.width(6.dp))
        Text(en, style = PoemType.pixelLabel)
    }
    Spacer(Modifier.height(2.dp))
}

@Composable
private fun LinkRow(
    label: String,
    value: String,
    description: String?,
    onClick: () -> Unit,
    actionLabel: String = "更换",
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = PoemType.listTitle)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = value,
                    style = PoemType.listSubtitle.copy(color = Ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (description != null) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = description,
                        style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 17.sp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(actionLabel, style = PoemType.action, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            PixelGlyph(PixelGlyph.ArrowRight, size = 10.dp)
        }
        Rule()
    }
}

@Composable
private fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(label, style = PoemType.listTitle)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = description,
                    style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 17.sp),
                )
            }
            Spacer(Modifier.width(10.dp))
            SwissSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
        Rule()
    }
}


private fun formatStorage(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    if (bytes < 1024L * 1024L) {
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
    return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
