package dev.dariondong.sstvpoem.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dariondong.sstvpoem.core.ArchiveStore
import dev.dariondong.sstvpoem.core.ReceivedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * In-memory gallery for every completed image in one listening/replay session.
 * It exists so a new VIS starts the next image without dropping the previous
 * one; the user can still archive any earlier (including incomplete) image.
 */
@Composable
fun SessionImagesSheet(
    images: List<ReceivedImage>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var savedSeqs by remember { mutableStateOf(setOf<Long>()) }
    var savingSeq by remember { mutableStateOf<Long?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    PoemBottomSheet(
        title = "本次接收",
        cnLabel = "本轮图像",
        enLabel = "THIS PASS",
        onDismiss = onDismiss,
        tall = true,
    ) {
        Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp).padding(top = 10.dp)) {
            Text(
                "从旧到新；新图开始时旧图不会丢，下次接收开始前都能回来保存。",
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp),
            )
            if (note != null) {
                Spacer(Modifier.height(6.dp))
                NoticeStrip(message = note!!)
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                itemsIndexed(images, key = { index, item -> "${item.frame.seq}-$index" }) { index, item ->
                    val thumbnail = remember(item.frame.seq) {
                        runCatching {
                            Bitmap.createBitmap(
                                item.frame.argb,
                                item.frame.width,
                                item.frame.height,
                                Bitmap.Config.ARGB_8888,
                            ).asImageBitmap()
                        }.getOrNull()
                    }
                    val isSaved = item.autoSaved || item.frame.seq in savedSeqs
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(92.dp)
                                .height(68.dp)
                                .background(Wash)
                                .border(1.dp, Rule),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (thumbnail != null) {
                                Image(
                                    bitmap = thumbnail,
                                    contentDescription = "本次接收第 ${index + 1} 张",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth().height(68.dp),
                                )
                            } else {
                                Text("无预览", style = PoemType.tinyCaption)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "${index + 1} / ${images.size} · ${item.modeName}",
                                style = PoemType.listTitle,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = buildString {
                                    append(if (item.complete) "完整" else "残缺")
                                    append(" · ")
                                    append(clockStamp(item.durationMs))
                                    append(" · ")
                                    append(
                                        when (item.source) {
                                            "FILE" -> "音频文件"
                                            "REPLAY" -> "回放"
                                            "DEMO" -> "演示"
                                            else -> "守听"
                                        },
                                    )
                                },
                                style = PoemType.tinyCaption,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        when {
                            isSaved && item.autoSaved -> Text("已自动存档", style = PoemType.tinyCaption)
                            isSaved -> Text("已保存", style = PoemType.tinyCaption)
                            savingSeq == item.frame.seq -> Text("保存中…", style = PoemType.tinyCaption)
                            else -> TextAction(
                                text = "保存",
                                underlined = true,
                                onClick = {
                                    if (savingSeq == null) {
                                        savingSeq = item.frame.seq
                                        note = null
                                        scope.launch {
                                            val saved = withContext(Dispatchers.IO) {
                                                ArchiveStore.saveImage(
                                                    context = context,
                                                    width = item.frame.width,
                                                    height = item.frame.height,
                                                    argb = item.frame.argb,
                                                    modeId = item.modeId,
                                                    modeName = item.modeName,
                                                    complete = item.complete,
                                                    durationMs = item.durationMs,
                                                    snrDb = item.snrDb,
                                                    source = item.source,
                                                )
                                            }
                                            savingSeq = null
                                            if (saved != null) {
                                                savedSeqs = savedSeqs + item.frame.seq
                                            } else {
                                                note = "保存失败，请稍后再试。"
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                    Rule()
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
