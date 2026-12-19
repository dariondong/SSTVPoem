package dev.dariondong.sstvpoem.core

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.Html
import android.util.Log
import android.util.Xml
import androidx.core.content.FileProvider
import dev.dariondong.sstvpoem.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Locale

enum class UpdatePhase {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    VERIFYING,
    READY,
    ERROR,
}

enum class InstallOutcome { LAUNCHED, NEEDS_PERMISSION, FAILED }

/** One GitHub Release, reduced to what the in-app updater needs. */
data class UpdateRelease(
    val tagName: String,
    val versionName: String,
    val title: String,
    val notes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSize: Long,
    val shaUrl: String,
)

data class UpdateState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val release: UpdateRelease? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
    val installFilePath: String? = null,
)

/**
 * In-app update from the project's own GitHub Releases.
 *
 * Behaviour:
 *  - [checkForUpdates] reads `releases/latest`, compares semantic versions with
 *    [BuildConfig.VERSION_NAME], and requires both an `.apk` and its
 *    `.apk.sha256` asset.
 *  - [downloadUpdate] streams the APK to `filesDir/updates/`, verifies the
 *    SHA-256 from the release, then exposes [UpdatePhase.READY].
 *  - [install] asks Android's package installer to install it. The first time,
 *    the user must allow "install unknown apps" for SITV Poem; this method opens
 *    that settings page and returns [InstallOutcome.NEEDS_PERMISSION].
 *
 * Network is used only here. No account, token, analytics or audio/image data
 * leaves the device. All state lives in a process-wide StateFlow so leaving the
 * About page does not lose a download in progress.
 */
object UpdateManager {

    private const val API_LATEST =
        "https://api.github.com/repos/dariondong/SSTVPoem/releases/latest"
    private const val TAG = "SITVPoemUpdate"
    private const val UPDATE_DIR = "updates"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_JSON_BYTES = 1_000_000
    private const val MAX_NOTES_CHARS = 20_000
    private const val PROGRESS_REPORT_NANOS = 120_000_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var job: Job? = null

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    // ------------------------------------------------------------------ check

    fun checkForUpdates(context: Context) {
        val app = context.applicationContext
        cancelJob()
        val newJob = scope.launch {
            _state.value = UpdateState(UpdatePhase.CHECKING)
            try {
                val release = fetchLatestRelease()
                val newer = isNewerVersion(release.versionName, BuildConfig.VERSION_NAME)
                _state.value = UpdateState(
                    phase = if (newer) UpdatePhase.AVAILABLE else UpdatePhase.UP_TO_DATE,
                    release = release,
                    totalBytes = release.apkSize,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                _state.value = UpdateState(
                    phase = UpdatePhase.ERROR,
                    error = friendlyError(t, fallback = "检查更新失败，请稍后重试。"),
                )
            }
        }
        synchronized(lock) { job = newJob }
    }

    // --------------------------------------------------------------- download

    fun downloadUpdate(context: Context) {
        val app = context.applicationContext
        val release = _state.value.release
        if (release == null) {
            _state.value = UpdateState(
                phase = UpdatePhase.ERROR,
                error = "没有可下载的版本，请先检查更新。",
            )
            return
        }
        cancelJob()
        val newJob = scope.launch {
            val dir = File(app.filesDir, UPDATE_DIR).apply { mkdirs() }
            val temp = File(dir, "update.download.tmp")
            try {
                _state.value = UpdateState(
                    phase = UpdatePhase.DOWNLOADING,
                    release = release,
                    totalBytes = release.apkSize.coerceAtLeast(0L),
                )
                var lastReport = 0L
                val downloaded = downloadToFile(release.apkUrl, temp) { done, total ->
                    val now = System.nanoTime()
                    if (now - lastReport >= PROGRESS_REPORT_NANOS || done == total) {
                        lastReport = now
                        _state.value = UpdateState(
                            phase = UpdatePhase.DOWNLOADING,
                            release = release,
                            downloadedBytes = done,
                            totalBytes = if (total > 0L) total else release.apkSize,
                        )
                    }
                }
                _state.value = UpdateState(
                    phase = UpdatePhase.VERIFYING,
                    release = release,
                    downloadedBytes = downloaded,
                    totalBytes = downloaded,
                )
                val expected = fetchSha256(release.shaUrl)
                val actual = sha256(temp)
                if (!expected.equals(actual, ignoreCase = true)) {
                    throw UpdateException("更新包 SHA-256 校验失败，已丢弃，请重试。")
                }
                val targetName = File(release.apkName).name.ifBlank { "SITVPoem-update.apk" }
                val target = File(dir, targetName)
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                // Keep only the freshly verified APK.
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name != target.name && file.name.endsWith(".apk")) {
                        runCatching { file.delete() }
                    }
                }
                _state.value = UpdateState(
                    phase = UpdatePhase.READY,
                    release = release,
                    downloadedBytes = target.length(),
                    totalBytes = target.length(),
                    installFilePath = target.absolutePath,
                )
            } catch (cancelled: CancellationException) {
                temp.delete()
                throw cancelled
            } catch (t: Throwable) {
                temp.delete()
                _state.value = UpdateState(
                    phase = UpdatePhase.ERROR,
                    release = release,
                    totalBytes = release.apkSize,
                    error = friendlyError(t, fallback = "下载更新失败，请检查网络后重试。"),
                )
            }
        }
        synchronized(lock) { job = newJob }
    }

    fun cancelDownload() {
        cancelJob()
        val release = _state.value.release
        if (release != null && _state.value.phase != UpdatePhase.READY) {
            _state.value = UpdateState(
                phase = UpdatePhase.AVAILABLE,
                release = release,
                totalBytes = release.apkSize,
            )
        }
    }

    // ---------------------------------------------------------------- install

    /**
     * Launches the system package installer for the verified APK. Returns
     * [InstallOutcome.NEEDS_PERMISSION] after opening the "install unknown
     * apps" page; the user returns and taps install again.
     */
    fun install(context: Context): InstallOutcome {
        val app = context.applicationContext
        val path = _state.value.installFilePath
        val file = if (path != null) File(path) else null
        if (file == null || !file.isFile) {
            _state.value = _state.value.copy(
                phase = UpdatePhase.ERROR,
                error = "更新文件不存在，请重新下载。",
                installFilePath = null,
            )
            return InstallOutcome.FAILED
        }
        val packageManager = app.packageManager
        if (!packageManager.canRequestPackageInstalls()) {
            val opened = runCatching {
                app.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${app.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
            return if (opened) InstallOutcome.NEEDS_PERMISSION else InstallOutcome.FAILED
        }
        return try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri("update", uri)
            }
            app.startActivity(intent)
            _state.value = _state.value.copy(error = null)
            InstallOutcome.LAUNCHED
        } catch (t: Throwable) {
            InstallOutcome.FAILED
        }
    }

    // ----------------------------------------------------------------- network

    /**
     * GitHub's anonymous API allows only 60 requests/hour per IP, and CI/shared
     * NAT ranges hit that often. The API is tried first because it gives full
     * release metadata; if it fails (403/429/network), fall back to the public
     * release redirect + Atom feed + conventional asset URLs, which are not
     * API-rate-limited. Downloads and SHA-256 files always come from the same
     * github.com release URLs either way.
     */
    private fun fetchLatestRelease(): UpdateRelease {
        return try {
            fetchApiRelease()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.w(TAG, "GitHub API release lookup failed; trying web fallback", t)
            fetchWebRelease()
        }
    }

    private fun fetchApiRelease(): UpdateRelease {
        val json = httpGetText(API_LATEST, accept = "application/vnd.github+json")
        val root = try {
            JSONObject(json)
        } catch (t: Throwable) {
            throw UpdateException("GitHub 返回了无法识别的版本信息。")
        }
        val tag = root.optString("tag_name").trim()
        if (tag.isEmpty()) throw UpdateException("GitHub 未返回版本号。")
        val versionName = tag.removePrefix("v").removePrefix("V")
        if (parseVersion(versionName) == null) {
            throw UpdateException("无法解析最新版本号（$tag）。")
        }
        val assets = root.optJSONArray("assets")
        val apkAssets = ArrayList<JSONObject>()
        val shaAssets = ArrayList<JSONObject>()
        if (assets != null) {
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk")) apkAssets += asset
                if (name.endsWith(".sha256")) shaAssets += asset
            }
        }
        if (apkAssets.isEmpty()) {
            throw UpdateException("该 Release 没有 APK 附件，请前往 GitHub 查看。")
        }
        // Pick the package for this device's ABI first (arm64-v8a, then
        // armeabi-v7a, ...), then the universal fallback, then any legacy APK.
        val picked: JSONObject = run {
            for (abi in Build.SUPPORTED_ABIS) {
                val match = apkAssets.firstOrNull { asset ->
                    asset.optString("name").contains("-$abi", ignoreCase = true)
                }
                if (match != null) return@run match
            }
            apkAssets.firstOrNull { it.optString("name").contains("universal", ignoreCase = true) }
                ?: apkAssets.firstOrNull()
        } ?: throw UpdateException("该 Release 没有可用的 APK 附件。")
        val apkName = picked.optString("name")
        val apkUrl = picked.optString("browser_download_url")
        val apkSize = picked.optLong("size", 0L)
        val shaAsset = shaAssets.firstOrNull { it.optString("name") == "$apkName.sha256" }
            ?: throw UpdateException("该 Release 缺少 ${apkName}.sha256 校验文件，暂时无法应用内更新。")
        val shaUrl = shaAsset.optString("browser_download_url")
        if (apkUrl.isEmpty() || shaUrl.isEmpty()) {
            throw UpdateException("该 Release 的下载地址不完整，请前往 GitHub 查看。")
        }
        requireGitHubHttps(apkUrl)
        requireGitHubHttps(shaUrl)
        val rawNotes = root.optString("body", "")
        return UpdateRelease(
            tagName = tag,
            versionName = versionName,
            title = root.optString("name", tag).ifBlank { tag },
            notes = if (rawNotes.length > MAX_NOTES_CHARS) rawNotes.take(MAX_NOTES_CHARS) else rawNotes,
            publishedAt = root.optString("published_at", ""),
            htmlUrl = root.optString("html_url", "https://github.com/dariondong/SSTVPoem/releases"),
            apkName = apkName,
            apkUrl = apkUrl,
            apkSize = apkSize,
            shaUrl = shaUrl,
        )
    }

    /**
     * Rate-limit-free fallback: `/releases/latest` redirect gives the tag,
     * `/releases.atom` gives notes/date/title, and asset names follow the
     * release convention (`SSTVPoem-<tag>-<abi>.apk` + `.sha256`, with a
     * `-universal` and legacy no-suffix candidate). A candidate is accepted
     * only if its `.sha256` asset exists and contains a 64-hex digest.
     */
    private fun fetchWebRelease(): UpdateRelease {
        val tag = resolveLatestTag()
        val versionName = tag.removePrefix("v").removePrefix("V")
        if (parseVersion(versionName) == null) {
            throw UpdateException("无法解析最新版本号（$tag）。")
        }
        val candidates = LinkedHashSet<String>()
        for (abi in Build.SUPPORTED_ABIS) {
            candidates.add("SSTVPoem-$tag-$abi.apk")
        }
        candidates.add("SSTVPoem-$tag-universal.apk")
        candidates.add("SSTVPoem-$tag.apk")

        val base = "https://github.com/dariondong/SSTVPoem/releases/download/$tag"
        for (name in candidates) {
            val apkUrl = "$base/$name"
            val shaUrl = "$apkUrl.sha256"
            val shaText = try {
                httpGetText(shaUrl, accept = "text/plain")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                continue
            }
            if (parseSha256(shaText) == null) continue
            val meta = try {
                fetchAtomMeta(tag)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                null
            }
            return UpdateRelease(
                tagName = tag,
                versionName = versionName,
                title = meta?.title?.ifBlank { "SITV Poem $tag" } ?: "SITV Poem $tag",
                notes = meta?.notes.orEmpty().take(MAX_NOTES_CHARS),
                publishedAt = meta?.updatedAt.orEmpty(),
                htmlUrl = "https://github.com/dariondong/SSTVPoem/releases/tag/$tag",
                apkName = name,
                apkUrl = apkUrl,
                apkSize = 0L,
                shaUrl = shaUrl,
            )
        }
        throw UpdateException("该 Release 没有适用于本机的 APK 附件，请前往 GitHub 查看。")
    }

    private fun resolveLatestTag(): String {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("https://github.com/dariondong/SSTVPoem/releases/latest").openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("Accept", "text/html")
                setRequestProperty("User-Agent", userAgent())
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location").orEmpty()
                val marker = "/releases/tag/"
                val index = location.indexOf(marker)
                if (index >= 0) {
                    val candidate = location.substring(index + marker.length)
                        .substringBefore('?')
                        .substringBefore('#')
                        .trimEnd('/')
                    if (candidate.startsWith("v") && parseVersion(candidate) != null) {
                        return candidate
                    }
                }
            }
            throw UpdateException("无法读取最新版本标签（HTTP $code）。")
        } finally {
            connection?.disconnect()
        }
    }

    private data class AtomMeta(val title: String, val notes: String, val updatedAt: String)

    /** Reads the first Atom entry, which is the latest published release. */
    private fun fetchAtomMeta(expectedTag: String): AtomMeta? {
        val xml = httpGetText(
            "https://github.com/dariondong/SSTVPoem/releases.atom",
            accept = "application/atom+xml",
        )
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var inEntry = false
        var field: String? = null
        var link = ""
        val title = StringBuilder()
        val updated = StringBuilder()
        val content = StringBuilder()
        var done = false
        while (!done) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "entry" -> inEntry = true
                        "link" -> if (inEntry && link.isEmpty()) {
                            val href = parser.getAttributeValue(null, "href") ?: ""
                            if (href.contains("/releases/tag/")) link = href
                        }
                        "title" -> if (inEntry) field = "title"
                        "updated" -> if (inEntry) field = "updated"
                        "content" -> if (inEntry) field = "content"
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inEntry && field != null) {
                        when (field) {
                            "title" -> title.append(parser.text)
                            "updated" -> updated.append(parser.text)
                            "content" -> content.append(parser.text)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "title", "updated", "content" -> if (inEntry) field = null
                        "entry" -> if (inEntry) {
                            inEntry = false
                            done = true
                        }
                    }
                }
            }
        }
        if (!link.endsWith("/releases/tag/$expectedTag")) return null
        val notes = try {
            Html.fromHtml(content.toString(), Html.FROM_HTML_MODE_LEGACY).toString()
        } catch (t: Throwable) {
            content.toString()
        }
        return AtomMeta(
            title = title.toString().trim(),
            notes = notes.trim(),
            updatedAt = updated.toString().trim(),
        )
    }

    private fun userAgent(): String = "SITVPoem/${BuildConfig.VERSION_NAME} (Android)"

    private fun httpGetText(url: String, accept: String): String {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", userAgent())
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            }
            val code = connection.responseCode
            if (code == 403 || code == 429) {
                throw UpdateException("GitHub 暂时限制了更新请求，请稍后再试。")
            }
            if (code != 200) {
                throw UpdateException("检查更新失败（HTTP $code）。")
            }
            val stream = connection.inputStream ?: throw IOException("empty response")
            val bytes = stream.use { input ->
                val buffer = ByteArray(16 * 1024)
                val output = java.io.ByteArrayOutputStream()
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    if (output.size() > MAX_JSON_BYTES) throw UpdateException("版本信息过大，已中止。")
                }
                output.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun fetchSha256(url: String): String {
        val text = httpGetText(url, accept = "text/plain")
        return parseSha256(text)
            ?: throw UpdateException("校验文件格式异常。")
    }

    private suspend fun downloadToFile(
        url: String,
        target: File,
        onProgress: (done: Long, total: Long) -> Unit,
    ): Long {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("User-Agent", userAgent())
            }
            val code = connection.responseCode
            if (code == 403 || code == 429) {
                throw UpdateException("GitHub 暂时限制了下载请求，请稍后再试。")
            }
            if (code != 200) {
                throw UpdateException("下载更新失败（HTTP $code）。")
            }
            val total = connection.contentLengthLong.takeIf { it > 0L } ?: -1L
            var done = 0L
            connection.inputStream.use { input ->
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        onProgress(done, if (total > 0L) total else done)
                    }
                    output.flush()
                }
            }
            onProgress(done, if (total > 0L) total else done)
            return done
        } finally {
            connection?.disconnect()
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun cancelJob() {
        val old = synchronized(lock) {
            val it = job
            job = null
            it
        }
        old?.cancel()
    }

    private fun requireGitHubHttps(url: String) {
        if (!url.startsWith("https://github.com/")) {
            throw UpdateException("更新地址不是官方 GitHub 地址，已中止。")
        }
    }

    private fun friendlyError(t: Throwable, fallback: String): String {
        return when (t) {
            is UpdateException -> t.message ?: fallback
            is UnknownHostException, is ConnectException, is SocketTimeoutException -> "无法连接 GitHub，请检查网络后重试。"
            else -> fallback
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
    }

    /** Parses the first 64-hex SHA-256 token from a `.sha256` file; null if none. */
    fun parseSha256(text: String): String? {
        val match = Regex("(?i)\\b[0-9a-f]{64}\\b").find(text) ?: return null
        return match.value.lowercase(Locale.ROOT)
    }

    /**
     * Semantic-ish numeric version comparison: "v0.2.1" > "0.2.0", "1.0" >
     * "0.9.9". A suffix after '-' or '+' is ignored; non-numeric versions are
     * treated as not newer.
     */
    fun isNewerVersion(latest: String, current: String): Boolean {
        val a = parseVersion(latest) ?: return false
        val b = parseVersion(current) ?: return false
        val count = maxOf(a.size, b.size)
        for (index in 0 until count) {
            val x = a.getOrElse(index) { 0 }
            val y = b.getOrElse(index) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parseVersion(text: String): List<Int>? {
        val cleaned = text.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split('.').map { it.toIntOrNull() ?: return null }
        return parts.ifEmpty { null }
    }

    private class UpdateException(message: String) : Exception(message)
}
