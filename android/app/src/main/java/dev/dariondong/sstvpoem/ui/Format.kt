package dev.dariondong.sstvpoem.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val DATE_STAMP = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.US)
private val DATE_TIME_STAMP = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm", Locale.US)

/** Masthead date, e.g. 2026.12.15. */
fun todayStamp(): String = LocalDate.now().format(DATE_STAMP)

fun dateStamp(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(DATE_STAMP)

fun dateTimeStamp(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(DATE_TIME_STAMP)

/** mm:ss for progress readouts. */
fun clockStamp(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d".format(Locale.US, minutes, seconds)
}

/** One decimal place, without inventing precision when the value is not real. */
fun dbValue(value: Float, active: Boolean): String {
    if (!active || !value.isFinite() || value <= -119f) return "—"
    return String.format(Locale.US, "%.1f", value)
}

fun snrValue(value: Float, active: Boolean): String {
    if (!active || !value.isFinite()) return "—"
    return value.coerceAtLeast(0f).roundToInt().toString()
}

fun percentValue(progress: Float): String =
    (progress.coerceIn(0f, 1f) * 100f).roundToInt().toString()

/** Integer seconds label, e.g. "38". */
fun secondsValue(ms: Long): String = ((ms + 500L) / 1000L).toString()

/**
 * A small editorial epigraph, one line a day. Original lines; they are part of
 * the "poem" in SITV Poem and deliberately understated. The UI renders them in
 * the pixel CJK face only if the glyphs exist (Fusion Pixel covers all of them).
 */
private val POEM_LINES = listOf(
    "图像一行一行地，从空中抵达。",
    "把频率调到安静的地方，等一张图。",
    "有些字句，走得比光慢。",
    "空中没有标点，只有一段一段的波。",
    "听见了，就算收到。",
    "一张图，也是一封很短的信。",
    "把一张照片，交给空气。",
)

fun poemForToday(): String {
    val day = LocalDate.now().dayOfYear
    return POEM_LINES[((day - 1) % POEM_LINES.size + POEM_LINES.size) % POEM_LINES.size]
}

/** Human-readable size for update assets and diagnostics. */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
