package dev.dariondong.sstvpoem.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dariondong.sstvpoem.core.AudioDeviceOption
import dev.dariondong.sstvpoem.core.ModeCatalog
import dev.dariondong.sstvpoem.core.SstvMode

/**
 * Mode picker. For RX it includes the Auto/VIS row; for TX it does not.
 * Rows are text-first: mode name (human), specs/VIS (pixel), a short blurb.
 * Auto is the first row and is selected with the same red block as everything
 * else. The list is a lazy column with the bottom hint pinned inside the sheet.
 */
@Composable
fun ModePickerSheet(
    selectedModeId: Int,
    allowAuto: Boolean,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
) {
    PoemBottomSheet(
        title = title ?: if (allowAuto) "接收模式" else "编码模式",
        cnLabel = "模式",
        enLabel = "MODE",
        onDismiss = onDismiss,
        tall = true,
    ) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            if (allowAuto) {
                item(key = "auto") {
                    ModeListRow(
                        mode = ModeCatalog.auto,
                        displayName = "自动识别 · VIS",
                        specs = "AUTO / VIS",
                        visLabel = "AUTO",
                        selected = selectedModeId == 0,
                        onClick = { onSelect(0) },
                    )
                }
            }
            if (allowAuto) {
                item(key = "digital-head") { SheetSectionHeading(cn = "数字", en = "DIGITAL") }
                item(key = "ssdv") {
                    ModeListRow(
                        mode = ModeCatalog.ssdv,
                        displayName = "SSDV · ASRTU-1",
                        specs = "9k6 BPSK / CCSDS  /  48 kHz · 12 kHz IF",
                        visLabel = "SSDV",
                        selected = selectedModeId == ModeCatalog.ssdv.id,
                        onClick = { onSelect(ModeCatalog.ssdv.id) },
                    )
                }
            }
            item(key = "common-head") { SheetSectionHeading(cn = "常用", en = "COMMON") }
            items(
                items = ModeCatalog.all.filter { it.featured },
                key = { "m-${it.id}" },
            ) { mode ->
                ModeListRow(
                    mode = mode,
                    displayName = mode.name,
                    specs = "${mode.width} × ${mode.height}  /  ${clockStamp(mode.seconds * 1000L)}",
                    visLabel = "VIS ${mode.visCode.toString().padStart(2, '0')}",
                    selected = selectedModeId == mode.id,
                    onClick = { onSelect(mode.id) },
                )
            }
            item(key = "more-head") { SheetSectionHeading(cn = "扩展", en = "MORE") }
            items(
                items = ModeCatalog.all.filterNot { it.featured },
                key = { "m-${it.id}" },
            ) { mode ->
                ModeListRow(
                    mode = mode,
                    displayName = mode.name,
                    specs = "${mode.width} × ${mode.height}  /  ${clockStamp(mode.seconds * 1000L)}",
                    visLabel = "VIS ${mode.visCode.toString().padStart(2, '0')}",
                    selected = selectedModeId == mode.id,
                    onClick = { onSelect(mode.id) },
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(Wash)
                .padding(horizontal = 20.dp, vertical = 11.dp),
        ) {
            Text(
                text = if (allowAuto) {
                    "SSDV 仅接收：48 kHz 音频、9k6 BPSK 信号在 12 kHz IF；需从 SDR/电台的 12 kHz IF 输出接入。VIS — Vertical Interval Signaling；手动锁定用于校准头被噪声淹没的情况。"
                } else {
                    "VIS — Vertical Interval Signaling. 接收时由 8 位码识别模式；手动锁定用于校准头被噪声淹没的情况。"
                },
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
            )
        }
    }
}

@Composable
private fun SheetSectionHeading(cn: String, en: String) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Rule(Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(10.dp))
        PixelLabel(
            cn = cn,
            en = en,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun ModeListRow(
    mode: SstvMode,
    displayName: String,
    specs: String,
    visLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (selected) Modifier.background(Wash) else Modifier)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                Modifier
                    .padding(top = 4.dp)
                    .size(9.dp)
                    .background(if (selected) Signal else Color.Transparent),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = PoemType.modeValue.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(text = specs, style = PoemType.tinyCaption.copy(letterSpacing = 0.2.sp))
                if (mode.id != 0) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = mode.blurb,
                        style = PoemType.listSubtitle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = mode.blurb,
                        style = PoemType.listSubtitle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = visLabel,
                    style = PoemType.tinyCaption.copy(color = if (selected) Signal else Muted),
                )
                if (selected) {
                    Spacer(Modifier.height(5.dp))
                    PixelGlyph(PixelGlyph.Check, size = 10.dp, tint = Signal)
                }
            }
        }
        Rule(Modifier.padding(horizontal = 20.dp))
    }
}

/**
 * Device picker for input or output. The system-default row is always present;
 * a list of [devices] from [AudioDevices] follows. Empty lists still render a
 * useful explanation instead of a blank sheet.
 */
@Composable
fun DevicePickerSheet(
    title: String,
    cnLabel: String,
    enLabel: String,
    devices: List<AudioDeviceOption>,
    selectedId: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    PoemBottomSheet(
        title = title,
        cnLabel = cnLabel,
        enLabel = enLabel,
        onDismiss = onDismiss,
    ) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
            item(key = "default") {
                DeviceListRow(
                    name = "系统默认",
                    detail = "跟随 Android 当前选择的音频设备",
                    selected = selectedId == 0,
                    onClick = { onSelect(0) },
                )
            }
            items(devices, key = { it.id }) { device ->
                DeviceListRow(
                    name = device.name,
                    detail = device.typeLabel,
                    selected = selectedId == device.id,
                    onClick = { onSelect(device.id) },
                )
            }
            if (devices.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = "没有发现其他输入/输出设备。把 USB 声卡或耳机插上后再打开这个列表，或直接使用系统默认。",
                        style = PoemType.listSubtitle,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(Wash)
                .padding(horizontal = 20.dp, vertical = 11.dp),
        ) {
            Text(
                text = "音频设备由 Android 枚举；插拔后重新打开本列表即可刷新。",
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
            )
        }
    }
}

@Composable
private fun DeviceListRow(
    name: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (selected) Modifier.background(Wash) else Modifier)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    .background(if (selected) Signal else Color.Transparent),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = PoemType.modeValue.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(text = detail, style = PoemType.listSubtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (selected) {
                Spacer(Modifier.width(10.dp))
                PixelGlyph(PixelGlyph.Check, size = 10.dp, tint = Signal)
            }
        }
        Rule(Modifier.padding(horizontal = 20.dp))
    }
}
