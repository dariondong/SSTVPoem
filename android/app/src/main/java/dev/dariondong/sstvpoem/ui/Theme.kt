package dev.dariondong.sstvpoem.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.dariondong.sstvpoem.R

/*
 * SITV Poem design tokens.
 *
 * Structure: Swiss International Style — white paper, black ink, one signal red,
 * strict rules. Surface: pixel language — Silkscreen for Latin display/labels,
 * Fusion Pixel for Chinese display/labels, block-built controls; Instrument Sans
 * and the system CJK face carry the human layer (buttons, subtitles, fields,
 * settings, mode names). See docs/DESIGN.md.
 */

val Paper = Color(0xFFFFFFFF)
val Ink = Color(0xFF111111)
val Muted = Color(0xFF6B6B6B)
val Faint = Color(0xFFA6A6A2)
val Rule = Color(0xFFD9D9D5)
val Wash = Color(0xFFF4F4F1)
val Signal = Color(0xFFE5322D)
val SignalWash = Color(0xFFFBE9E7)

val PixelLatin = FontFamily(
    Font(R.font.silkscreen_regular, FontWeight.Normal),
    Font(R.font.silkscreen_bold, FontWeight.Bold),
)

val PixelCjk = FontFamily(
    Font(R.font.fusion_pixel, FontWeight.Normal),
)

val Human = FontFamily(
    Font(R.font.instrument_sans_regular, FontWeight.Normal),
    Font(R.font.instrument_sans_medium, FontWeight.Medium),
    Font(R.font.instrument_sans_semibold, FontWeight.SemiBold),
    Font(R.font.instrument_sans_bold, FontWeight.Bold),
)

object PoemType {
    // Pixel display / label layer.
    val wordmark = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 22.sp,
        color = Ink,
    )
    val date = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Normal,
        fontSize = 9.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.2.sp,
        color = Muted,
    )
    val pageLabel = TextStyle(
        fontFamily = PixelLatin,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp,
        color = Muted,
    )
    val pageTitle = TextStyle(
        fontFamily = PixelCjk,
        fontWeight = FontWeight.Normal,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        color = Ink,
    )
    val pageTitleSmall = TextStyle(
        fontFamily = PixelCjk,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        color = Ink,
    )
    val cjkLabel = TextStyle(
        fontFamily = PixelCjk,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = Muted,
    )
    val cjkLabelInk = cjkLabel.copy(color = Ink)
    val pixelLabel = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
        color = Muted,
    )
    val pixelLabelInk = pixelLabel.copy(color = Ink)
    val caption = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
        color = Ink,
    )
    val captionMuted = caption.copy(color = Muted)
    val tinyCaption = caption.copy(fontSize = 9.sp, lineHeight = 12.sp, color = Muted)
    val telemetryValue = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Normal,
        fontSize = 20.sp,
        lineHeight = 24.sp,
        color = Ink,
        fontFeatureSettings = "tnum",
    )
    val telemetryValueMuted = telemetryValue.copy(color = Faint)
    val telemetryUnit = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Normal,
        fontSize = 9.sp,
        lineHeight = 12.sp,
        color = Muted,
    )
    val epigraph = TextStyle(
        fontFamily = PixelCjk,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = Ink,
    )
    val tabLabel = TextStyle(
        fontFamily = PixelCjk,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        color = Muted,
    )
    val tabLabelActive = tabLabel.copy(color = Ink)
    val tabIndex = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Normal,
        fontSize = 8.sp,
        lineHeight = 11.sp,
        letterSpacing = 0.2.sp,
        color = Faint,
    )
    val tabIndexActive = tabIndex.copy(color = Signal)

    // Human layer.
    val subtitle = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = Muted,
    )
    val body = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
        color = Ink,
    )
    val bodySmall = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        color = Ink,
    )
    val meta = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = Muted,
    )
    val button = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = Paper,
    )
    val buttonCaption = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Normal,
        fontSize = 9.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.3.sp,
        color = Paper,
    )
    val modeValue = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = Ink,
    )
    val action = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = Ink,
    )
    val listTitle = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = Ink,
    )
    val listSubtitle = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = Muted,
    )
    val sectionTitle = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = Ink,
    )
    val dialogTitle = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        color = Ink,
    )
    val fieldValue = TextStyle(
        fontFamily = Human,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = Ink,
    )
    val fieldPlaceholder = fieldValue.copy(color = Faint)
    val asideValue = TextStyle(
        fontFamily = PixelLatin,
        fontWeight = FontWeight.Normal,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        color = Ink,
        fontFeatureSettings = "tnum",
    )
}
