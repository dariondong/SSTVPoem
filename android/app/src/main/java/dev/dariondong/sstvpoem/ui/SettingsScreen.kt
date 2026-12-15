package dev.dariondong.sstvpoem.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.BuildConfig
import dev.dariondong.sstvpoem.core.ArchiveStore
import dev.dariondong.sstvpoem.core.AudioDevices
import dev.dariondong.sstvpoem.core.AudioDeviceOption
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
fun SettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val items by ArchiveStore.items.collectAsStateWithLifecycle()
    val storageBytes by ArchiveStore.storageBytes.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var inputDevices by remember { mutableStateOf<List<AudioDeviceOption>>(emptyList()) }
    var outputDevices by remember { mutableStateOf<List<AudioDeviceOption>>(emptyList()) }
    var inputsLoaded by remember { mutableStateOf(false) }
    var outputsLoaded by remember { mutableStateOf(false) }
    var showInputSheet by remember { mutableStateOf(false) }
    var showOutputSheet by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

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

    fun openRepo() {
        runCatching {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://github.com/dariondong/SSTVPoem"),
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(intent)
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
                    description = "用于守听。外接声卡、耳机或电台线路输入都在这里选择。",
                    onClick = { openInputSheet() },
                )
                SwitchRow(
                    label = "优先使用未处理音频",
                    description = "避开系统降噪与自动增益，适合电台音频；下次守听生效。",
                    checked = settings.preferUnprocessed,
                    onCheckedChange = { SettingsStore.setPreferUnprocessed(context, it) },
                )
                SwitchRow(
                    label = "保持屏幕常亮",
                    description = "守听或播放编码时不自动息屏。",
                    checked = settings.keepScreenOn,
                    onCheckedChange = { SettingsStore.setKeepScreenOn(context, it) },
                )
                SwitchRow(
                    label = "触感反馈",
                    description = "开始、停止与接收完成时轻震。",
                    checked = settings.haptics,
                    onCheckedChange = { SettingsStore.setHaptics(context, it) },
                )

                SettingsSection("02", "输出", "OUTPUT")
                LinkRow(
                    label = "音频输出设备",
                    value = outputName,
                    description = "播放编码音频时使用；连接电台请选择耳机或 USB 声卡。下次播放生效。",
                    onClick = { openOutputSheet() },
                )

                SettingsSection("03", "接收", "RECEPTION")
                SwitchRow(
                    label = "自动保存收到的图像",
                    description = "接收完成后自动存入档案。关闭后，可在接收页手动保存当前图像。",
                    checked = settings.autoSave,
                    onCheckedChange = { SettingsStore.setAutoSave(context, it) },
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

                SettingsSection("05", "关于", "ABOUT")
                ValueRow(label = "版本", value = BuildConfig.VERSION_NAME)
                LinkRow(
                    label = "源代码",
                    value = "github.com/dariondong/SSTVPoem",
                    description = "构建方式、协议说明与更新记录。",
                    actionLabel = "打开",
                    onClick = { openRepo() },
                )
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Wash)
                        .padding(14.dp),
                ) {
                    PixelLabel(cn = "说明", en = "NOTE")
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = "接收与编码都在本机完成，不联网，不上传音频或图像。应用不发射射频；编码只输出标准 SSTV 音频，需要由电台完成发射。",
                        style = PoemType.bodySmall.copy(color = Ink, lineHeight = 21.sp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "DSP · sstv (MIT)\n字体 · Instrument Sans / Silkscreen / Fusion Pixel (OFL)\n界面 · 自有像素控件与排版",
                    style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 17.sp),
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

@Composable
private fun ValueRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = PoemType.listTitle, modifier = Modifier.weight(1f))
            Text(value, style = PoemType.meta.copy(color = Ink), maxLines = 1)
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
