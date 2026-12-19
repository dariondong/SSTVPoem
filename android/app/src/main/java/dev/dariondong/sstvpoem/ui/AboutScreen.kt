package dev.dariondong.sstvpoem.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dariondong.sstvpoem.BuildConfig
import dev.dariondong.sstvpoem.R
import dev.dariondong.sstvpoem.core.InstallOutcome
import dev.dariondong.sstvpoem.core.UpdateManager
import dev.dariondong.sstvpoem.core.UpdatePhase
import dev.dariondong.sstvpoem.core.UpdateRelease
import dev.dariondong.sstvpoem.core.UpdateState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 05 / ABOUT — identity, in-app update, build info, privacy, licences, links.
 *
 * The updater talks only to this project's GitHub Releases. Opening the page
 * checks once; "download and install" requires an explicit tap, verifies the
 * release's SHA-256, then hands the APK to Android's package installer. The
 * page does not hide a background auto-installer.
 */
@Composable
fun AboutScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by UpdateManager.state.collectAsStateWithLifecycle()
    val release = state.release

    var showNotes by remember { mutableStateOf(false) }
    var installNotice by remember { mutableStateOf<String?>(null) }
    var installNoticeIsError by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    LaunchedEffect(Unit) {
        if (UpdateManager.state.value.phase == UpdatePhase.IDLE) {
            UpdateManager.checkForUpdates(context)
        }
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun copyDiagnostics() {
        val text = buildString {
            appendLine("SSTVpoem v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("Package: ${context.packageName}")
            appendLine("Update: ${state.phase}${release?.versionName?.let { " (latest v$it)" } ?: ""}")
            append("Archive: ${context.filesDir}/archive")
        }
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("SSTVpoem diagnostics", text))
        }
        copied = true
    }

    fun launchInstall() {
        installNotice = null
        installNoticeIsError = false
        when (UpdateManager.install(context)) {
            InstallOutcome.LAUNCHED -> {
                installNotice = "已交给系统安装器，按提示确认更新。"
            }
            InstallOutcome.NEEDS_PERMISSION -> {
                installNotice = "请允许「安装未知应用」，返回后再点“安装更新”。"
            }
            InstallOutcome.FAILED -> {
                installNotice = "无法打开系统安装器，请稍后重试。"
                installNoticeIsError = true
            }
        }
    }

    fun primaryAction() {
        installNotice = null
        installNoticeIsError = false
        val retryDownload = state.phase == UpdatePhase.ERROR && release != null
        when {
            state.phase == UpdatePhase.AVAILABLE || retryDownload -> UpdateManager.downloadUpdate(context)
            state.phase == UpdatePhase.READY -> launchInstall()
            state.phase == UpdatePhase.CHECKING ||
                state.phase == UpdatePhase.DOWNLOADING ||
                state.phase == UpdatePhase.VERIFYING -> Unit
            else -> UpdateManager.checkForUpdates(context)
        }
    }

    val downloading = state.phase == UpdatePhase.DOWNLOADING
    val verifying = state.phase == UpdatePhase.VERIFYING
    val busy = state.phase == UpdatePhase.CHECKING || downloading || verifying
    val progress = when {
        verifying -> 1f
        state.totalBytes > 0L -> (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }
    val percent = (progress * 100f).roundToInt()

    val statusTitle = when (state.phase) {
        UpdatePhase.IDLE -> "尚未检查"
        UpdatePhase.CHECKING -> "正在检查更新…"
        UpdatePhase.UP_TO_DATE -> "已是最新版本"
        UpdatePhase.AVAILABLE -> "发现新版本 v${release?.versionName.orEmpty()}"
        UpdatePhase.DOWNLOADING -> "正在下载 v${release?.versionName.orEmpty()}…"
        UpdatePhase.VERIFYING -> "正在校验更新包…"
        UpdatePhase.READY -> "下载完成 · SHA-256 校验通过"
        UpdatePhase.ERROR -> if (release != null) "更新未完成" else "未能检查更新"
    }
    val primaryText = when (state.phase) {
        UpdatePhase.IDLE -> "检查更新"
        UpdatePhase.CHECKING -> "正在检查更新…"
        UpdatePhase.UP_TO_DATE -> "重新检查"
        UpdatePhase.AVAILABLE -> "下载并安装"
        UpdatePhase.DOWNLOADING -> "正在下载…"
        UpdatePhase.VERIFYING -> "正在校验…"
        UpdatePhase.READY -> "安装更新"
        UpdatePhase.ERROR -> if (release != null) "重试下载" else "重试"
    }
    val primaryCaption = when (state.phase) {
        UpdatePhase.IDLE -> "CHECK GITHUB RELEASES"
        UpdatePhase.CHECKING -> "CHECKING"
        UpdatePhase.UP_TO_DATE -> "CHECK AGAIN"
        UpdatePhase.AVAILABLE -> "DOWNLOAD & VERIFY"
        UpdatePhase.DOWNLOADING -> "DOWNLOADING"
        UpdatePhase.VERIFYING -> "VERIFYING"
        UpdatePhase.READY -> "INSTALL UPDATE"
        UpdatePhase.ERROR -> if (release != null) "RETRY DOWNLOAD" else "RETRY"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Paper)
            .statusBarsPadding()
            .navigationBarsPadding(),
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
                onClick = onBack,
                size = 13.dp,
                contentDescription = "返回设置",
            )
            Text(
                text = "设置",
                style = PoemType.action,
                modifier = Modifier
                    .clickable { onBack() }
                    .padding(vertical = 10.dp),
            )
            Spacer(Modifier.weight(1f))
            PixelLabel(cn = "关于", en = "ABOUT")
        }
        InkRule()

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(16.dp))

            // Identity block.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .background(Paper)
                        .border(1.dp, Ink),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = "SSTVpoem 图标",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    PixelLabel(cn = "关于", en = "ABOUT")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "SSTVPOEM",
                        style = PoemType.wordmark.copy(fontSize = 20.sp, lineHeight = 24.sp),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(7.dp))
                    Text("SLOW SCAN TELEVISION · 接收与编码", style = PoemType.subtitle)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE}",
                        style = PoemType.meta,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(Signal))
                Spacer(Modifier.width(8.dp))
                Text("一行一行地，图像从空中抵达。", style = PoemType.epigraph)
            }

            // 01 — in-app update.
            AboutSection("01", "更新", "UPDATE")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Wash)
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        PixelLabel(cn = "当前", en = "CURRENT")
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = PoemType.asideValue.copy(fontSize = 20.sp, lineHeight = 24.sp),
                            maxLines = 1,
                        )
                    }
                    Box(Modifier.padding(top = 2.dp).width(1.dp).height(42.dp).background(Rule))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        PixelLabel(cn = "最新", en = "LATEST")
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = release?.versionName?.let { "v$it" } ?: "—",
                            style = PoemType.asideValue.copy(fontSize = 20.sp, lineHeight = 24.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = statusTitle,
                    style = PoemType.sectionTitle.copy(fontSize = 17.sp, lineHeight = 23.sp),
                )
                if (release != null && state.phase != UpdatePhase.CHECKING) {
                    Spacer(Modifier.height(5.dp))
                    val metaLine = buildString {
                        if (state.phase == UpdatePhase.READY) {
                            append("SHA-256 已校验 · ")
                        }
                        if (release.apkSize > 0L) {
                            append("APK ")
                            append(formatBytes(release.apkSize))
                        }
                        if (release.publishedAt.length >= 10) {
                            if (isNotEmpty()) append(" · ")
                            append(release.publishedAt.take(10))
                        }
                    }
                    if (metaLine.isNotEmpty()) {
                        Text(metaLine, style = PoemType.meta.copy(fontSize = 11.sp), maxLines = 2)
                    }
                }
                if (downloading || verifying) {
                    Spacer(Modifier.height(11.dp))
                    PixelProgressBar(
                        progress = progress,
                        blocks = 32,
                        height = 4.dp,
                        activeColor = Signal,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (verifying) {
                                "正在读取校验文件…"
                            } else {
                                "${formatBytes(state.downloadedBytes)} / ${formatBytes(state.totalBytes)}"
                            },
                            style = PoemType.tinyCaption,
                        )
                        Spacer(Modifier.weight(1f))
                        Text("$percent%", style = PoemType.tinyCaption)
                    }
                }
            }

            val updateError = state.error
            if (state.phase == UpdatePhase.ERROR && updateError != null) {
                Spacer(Modifier.height(10.dp))
                NoticeStrip(message = updateError)
            }

            Spacer(Modifier.height(12.dp))
            PrimaryAction(
                text = primaryText,
                caption = primaryCaption,
                active = false,
                enabled = !busy,
                onClick = { primaryAction() },
            )

            // Secondary actions: cancel, notes, GitHub.
            val hasNotes = release != null && release.notes.isNotBlank()
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (downloading) {
                    TextAction(
                        text = "取消下载",
                        onClick = {
                            installNotice = null
                            UpdateManager.cancelDownload()
                        },
                        underlined = true,
                    )
                }
                if (hasNotes && !downloading && !verifying) {
                    TextAction(
                        text = "查看更新内容",
                        onClick = { showNotes = true },
                        underlined = true,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (release != null && !verifying) {
                    TextAction(
                        text = "在 GitHub 查看",
                        onClick = { openUrl(release.htmlUrl) },
                        underlined = true,
                    )
                }
            }

            if (installNotice != null) {
                Text(
                    text = installNotice.orEmpty(),
                    style = PoemType.meta.copy(
                        color = if (installNoticeIsError) Signal else Muted,
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                    ),
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = "更新来自本项目的 GitHub Release；只在你检查更新时联网，不上传音频、图像或设备信息。",
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 17.sp),
            )

            // 02 — app info.
            AboutSection("02", "信息", "INFO")
            InfoRow("版本", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            InfoRow("构建", BuildConfig.BUILD_TYPE)
            InfoRow("系统", "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}")
            InfoRow(
                "设备",
                listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString(" "),
            )
            InfoRow("ABI", Build.SUPPORTED_ABIS.joinToString(", "))
            InfoRow("包名", context.packageName)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("诊断信息", style = PoemType.listTitle)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "版本、设备、ABI 与更新状态，便于反馈问题。",
                        style = PoemType.listSubtitle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    )
                }
                TextAction(
                    text = if (copied) "已复制" else "复制",
                    onClick = { copyDiagnostics() },
                    underlined = true,
                )
            }
            Rule()

            // 03 — privacy.
            AboutSection("03", "隐私", "PRIVACY")
            Text(
                text = "音频、图像与档案都在本机处理，不上传。只有检查更新时会访问 GitHub（API、Release 页面/Atom 源与下载地址）；应用不含账号、统计或广告 SDK。",
                style = PoemType.bodySmall.copy(lineHeight = 21.sp),
            )

            // 04 — licences + credits.
            AboutSection("04", "许可与致谢", "LICENSES")
            Text(
                text = "SSTVpoem 以 GPL-3.0-or-later 发布。",
                style = PoemType.bodySmall.copy(lineHeight = 21.sp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "DSP · sstv（MIT） · jni / rustfft / serde_json（MIT 或 Apache-2.0）\n字体 · Instrument Sans、Silkscreen、Fusion Pixel（OFL 1.1）",
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 17.sp),
            )
            Spacer(Modifier.height(2.dp))
            TextAction(
                text = "第三方声明",
                onClick = { openUrl("https://github.com/dariondong/SSTVPoem/blob/main/THIRD_PARTY_NOTICES.md") },
                underlined = true,
            )

            // 05 — links.
            AboutSection("05", "链接", "LINKS")
            LinkRow("源代码", "github.com/dariondong/SSTVPoem") {
                openUrl("https://github.com/dariondong/SSTVPoem")
            }
            LinkRow("Release 与更新日志", "github.com/dariondong/SSTVPoem/releases") {
                openUrl("https://github.com/dariondong/SSTVPoem/releases")
            }
            LinkRow("问题反馈", "github.com/dariondong/SSTVPoem/issues") {
                openUrl("https://github.com/dariondong/SSTVPoem/issues")
            }

            Spacer(Modifier.height(24.dp))
            Rule()
            Spacer(Modifier.height(10.dp))
            Text(
                text = "SSTVPOEM  /  GPL-3.0-or-later",
                style = PoemType.tinyCaption.copy(letterSpacing = 0.3.sp),
            )
            Spacer(Modifier.height(18.dp))
        }
    }

    if (showNotes && release != null) {
        ReleaseNotesSheet(
            release = release,
            onDismiss = { showNotes = false },
            onOpenInGitHub = { openUrl(release.htmlUrl) },
        )
    }
}

@Composable
private fun AboutSection(number: String, cn: String, en: String) {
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
private fun InfoRow(label: String, value: String) {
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
                style = PoemType.bodySmall.copy(lineHeight = 19.sp),
                modifier = Modifier.weight(1f),
            )
        }
        Rule()
    }
}

@Composable
private fun LinkRow(label: String, value: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = PoemType.listTitle)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = value,
                    style = PoemType.listSubtitle.copy(fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            PixelGlyph(PixelGlyph.ArrowRight, size = 10.dp, tint = Muted)
        }
        Rule()
    }
}

@Composable
private fun ReleaseNotesSheet(
    release: UpdateRelease,
    onDismiss: () -> Unit,
    onOpenInGitHub: () -> Unit,
) {
    val clean = remember(release.notes) { cleanReleaseNotes(release.notes) }
    PoemBottomSheet(
        title = "更新内容 · v${release.versionName}",
        cnLabel = "版本",
        enLabel = "RELEASE NOTES",
        onDismiss = onDismiss,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 430.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            if (clean.isBlank()) {
                Text("此版本没有附带更新说明。", style = PoemType.bodySmall.copy(color = Muted))
            } else {
                Text(
                    text = clean,
                    style = PoemType.bodySmall.copy(lineHeight = 22.sp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Rule()
            Spacer(Modifier.height(10.dp))
            Text(
                text = buildString {
                    append(release.title)
                    if (release.publishedAt.length >= 10) {
                        append(" · ")
                        append(release.publishedAt.take(10))
                    }
                    if (release.apkSize > 0L) {
                        append(" · APK ")
                        append(formatBytes(release.apkSize))
                    }
                },
                style = PoemType.meta.copy(fontSize = 11.sp, lineHeight = 17.sp),
            )
            TextAction(
                text = "在 GitHub 查看完整发布说明",
                onClick = onOpenInGitHub,
                underlined = true,
            )
        }
    }
}

/**
 * GitHub release bodies are Markdown. The sheet is plain text in the app's
 * typography, so drop heading marks/emphasis/link targets while keeping the
 * wording; the "在 GitHub 查看" link is the route to the formatted original.
 */
private fun cleanReleaseNotes(markdown: String): String {
    var text = markdown.replace(Regex("(?s)<!--.*?-->"), "")
    text = text.replace(Regex("!\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
    text = text.replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
    text = text.replace(Regex("(?m)^#{1,6}\\s*"), "")
    text = text.replace(Regex("(?m)^\\s*[-*+]\\s+"), "· ")
    text = text.replace(Regex("```[a-zA-Z0-9_-]*\\n?"), "")
    text = text.replace("**", "").replace("__", "").replace("`", "")
    text = text.replace(Regex("<[^>]+>"), "")
    text = text.replace(Regex("\\n{3,}"), "\n\n")
    return text.trim()
}
