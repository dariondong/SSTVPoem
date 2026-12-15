package dev.dariondong.sstvpoem.ui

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import kotlinx.coroutines.Dispatchers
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
    val items by ArchiveStore.items.collectAsStateWithLifecycle()
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val filtered = remember(items, favoritesOnly) {
        if (favoritesOnly) items.filter { it.favorite } else items
    }
    val rows = remember(filtered) { filtered.chunked(2) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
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
                        text = items.size.toString().padStart(2, '0'),
                        style = PoemType.asideValue,
                    )
                    Spacer(Modifier.height(3.dp))
                    PixelLabel(en = "IMAGES")
                },
            )
        }
        item(key = "filters") {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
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
