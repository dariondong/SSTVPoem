package dev.dariondong.sstvpoem.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.remember
import dev.dariondong.sstvpoem.core.ArchiveStore
import dev.dariondong.sstvpoem.core.PendingAudioOpen
import dev.dariondong.sstvpoem.core.ReceiverController
import dev.dariondong.sstvpoem.core.SettingsStore
import dev.dariondong.sstvpoem.core.TransmitController

/**
 * The app root. Keeps the top-level states (tab, open archive plate, About
 * page, keep-screen-on) and the fixed white masthead + four-index tab bar.
 * Every tab is a sibling in the same column; archive detail and About are
 * full-screen replacements with their own back handling.
 */
@Composable
fun SstvPoemRoot() {
    val context = LocalContext.current
    val rx by ReceiverController.state.collectAsStateWithLifecycle()
    val tx by TransmitController.state.collectAsStateWithLifecycle()
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val items by ArchiveStore.items.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val detail = detailId?.let { id -> items.firstOrNull { it.id == id } }
    val pendingAudio by PendingAudioOpen.uri.collectAsStateWithLifecycle()

    // An MP3 opened from another app always lands on Receive; ReceiveScreen
    // consumes the URI and starts the import + decode + auto-save pipeline.
    LaunchedEffect(pendingAudio) {
        if (pendingAudio != null) {
            tab = 0
            detailId = null
            aboutOpen = false
        }
    }

    // Keep the display awake while actually listening or playing encoded audio.
    DisposableEffect(settings.keepScreenOn, rx.listening, tx.playing) {
        val window = context.findActivity()?.window
        if (window != null) {
            if (settings.keepScreenOn && (rx.listening || tx.playing)) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // A detail page whose item vanished (deleted, index rewritten) falls back.
    LaunchedEffect(detailId, items) {
        if (detailId != null && items.none { it.id == detailId }) {
            detailId = null
        }
    }

    BackHandler(enabled = detailId == null && !aboutOpen && tab != 0) {
        tab = 0
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ink,
            onPrimary = Paper,
            background = Paper,
            onBackground = Ink,
            surface = Paper,
            onSurface = Ink,
            surfaceVariant = Wash,
            onSurfaceVariant = Muted,
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) {
            Box(Modifier.fillMaxSize().background(Paper)) {
                if (detailId != null) {
                    if (detail != null) {
                        ArchiveDetailScreen(
                            item = detail,
                            onBack = { detailId = null },
                            onOpenEdited = { newId -> detailId = newId },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else if (aboutOpen) {
                    AboutScreen(
                        onBack = { aboutOpen = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        Masthead(onWordmarkClick = { tab = 0 })
                        Box(Modifier.weight(1f)) {
                            when (tab) {
                                0 -> ReceiveScreen()
                                1 -> EncodeScreen()
                                2 -> ArchiveScreen(
                                    onOpen = { detailId = it.id },
                                    onGoReceive = { tab = 0 },
                                )
                                else -> SettingsScreen(onOpenAbout = { aboutOpen = true })
                            }
                        }
                        TabBar(selected = tab, onSelect = { tab = it })
                    }
                }
            }
        }
    }
}

@Composable
private fun Masthead(onWordmarkClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onWordmarkClick,
                )
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("SSTVPOEM", style = PoemType.wordmark, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(8.dp).background(Signal))
        }
        Spacer(Modifier.weight(1f))
        Text(todayStamp(), style = PoemType.date, maxLines = 1)
    }
    InkRule()
}

private val TAB_LABELS = listOf("接收", "编码", "档案", "设置")

@Composable
private fun TabBar(selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Paper).navigationBarsPadding()) {
        InkRule()
        Row(Modifier.fillMaxWidth().height(60.dp)) {
            TAB_LABELS.forEachIndexed { index, label ->
                val active = selected == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = active,
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        ),
                ) {
                    if (active) {
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(Signal),
                        )
                    }
                    Column(Modifier.padding(start = 20.dp, top = 10.dp)) {
                        Text(
                            text = (index + 1).toString().padStart(2, '0'),
                            style = if (active) PoemType.tabIndexActive else PoemType.tabIndex,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = label,
                            style = if (active) PoemType.tabLabelActive else PoemType.tabLabel,
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
