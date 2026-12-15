package dev.dariondong.sstvpoem.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

/** A 1dp hairline. Ink for structural rules, grey for the rest. */
@Composable
fun Rule(
    modifier: Modifier = Modifier,
    color: Color = Rule,
    thickness: Dp = 1.dp,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(thickness)
            .background(color),
    )
}

@Composable
fun InkRule(modifier: Modifier = Modifier) = Rule(modifier, Ink)

/**
 * Chinese + Latin micro label, e.g. 模式 MODE. Two faces on purpose: the
 * Chinese sits in Fusion Pixel at 12sp, the Latin in Silkscreen at 10sp.
 */
@Composable
fun PixelLabel(
    en: String,
    modifier: Modifier = Modifier,
    cn: String? = null,
    color: Color = Muted,
    enColor: Color = color,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (cn != null) {
            Text(cn, style = PoemType.cjkLabel.copy(color = color), maxLines = 1)
            if (en.isNotEmpty()) Spacer(Modifier.width(5.dp))
        }
        if (en.isNotEmpty()) {
            Text(en, style = PoemType.pixelLabel.copy(color = enColor), maxLines = 1)
        }
    }
}

/**
 * Page title block: red section number, pixel Chinese title, one human
 * subtitle, and an optional right-aligned data aside.
 */
@Composable
fun PageHeader(
    index: String,
    english: String,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    aside: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(index, style = PoemType.pageLabel.copy(color = Signal))
                Text(" / $english", style = PoemType.pageLabel.copy(color = Muted))
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = title,
                style = PoemType.pageTitle,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = PoemType.subtitle)
            }
        }
        if (aside != null) {
            Column(
                modifier = Modifier.padding(start = 12.dp).padding(top = 2.dp),
                horizontalAlignment = Alignment.End,
                content = aside,
            )
        }
    }
}

/**
 * A 4:3 image plate: 1dp ink keyline, generous breathing room, and four
 * block-stepped corner crop marks outside the keyline. Content is clipped to
 * the plate; the marks sit in the 8dp margin.
 */
@Composable
fun PlateFrame(
    modifier: Modifier = Modifier,
    aspectRatio: Float = 4f / 3f,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .aspectRatio(aspectRatio)
                .background(Paper)
                .border(1.dp, Ink)
                .clipToBounds(),
            content = content,
        )
        Canvas(Modifier.matchParentSize()) {
            val arm = 10.dp.toPx()
            val thick = 2.dp.toPx()
            val w = size.width
            val h = size.height
            // top-left
            drawRect(Ink, Offset(0f, 0f), Size(arm, thick))
            drawRect(Ink, Offset(0f, 0f), Size(thick, arm))
            // top-right
            drawRect(Ink, Offset(w - arm, 0f), Size(arm, thick))
            drawRect(Ink, Offset(w - thick, 0f), Size(thick, arm))
            // bottom-left
            drawRect(Ink, Offset(0f, h - thick), Size(arm, thick))
            drawRect(Ink, Offset(0f, h - arm), Size(thick, arm))
            // bottom-right
            drawRect(Ink, Offset(w - arm, h - thick), Size(arm, thick))
            drawRect(Ink, Offset(w - thick, h - arm), Size(thick, arm))
        }
    }
}

/** A block progress indicator. Never a smooth gradient line. */
@Composable
fun PixelProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    blocks: Int = 28,
    height: Dp = 4.dp,
    activeColor: Color = Signal,
    idleColor: Color = Rule,
) {
    val filled = (progress.coerceIn(0f, 1f) * blocks).roundToInt()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(blocks) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .height(height)
                    .background(if (index < filled) activeColor else idleColor),
            )
        }
    }
}

/** Small block meter for audio level / SNR. */
@Composable
fun PixelMeter(
    value: Float,
    modifier: Modifier = Modifier,
    blocks: Int = 12,
    tint: Color = Ink,
    offColor: Color = Rule,
) {
    val filled = (value.coerceIn(0f, 1f) * blocks).roundToInt()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(blocks) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .height(3.dp)
                    .background(if (index < filled) tint else offColor),
            )
        }
    }
}

/** Rectangular, block-knob switch. 48dp touch target, no Material thumb. */
@Composable
fun SwissSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 26.dp)
                .background(if (checked) Ink else Paper)
                .border(1.5.dp, Ink)
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .size(16.dp)
                    .background(if (checked) Paper else Ink),
            )
        }
    }
}

/**
 * The one primary action per screen: black rectangle in the idle state, white
 * outlined rectangle with a red stop block when active. Height 54dp.
 */
@Composable
fun PrimaryAction(
    text: String,
    caption: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val background = if (active) Paper else Ink
    val content = if (active) Ink else Paper
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .alpha(if (enabled) 1f else 0.32f)
            .background(background)
            .then(if (active) Modifier.border(1.5.dp, Ink) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (active) {
            SignalMark(Modifier, size = 8.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            style = PoemType.button.copy(color = content),
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = caption,
            style = PoemType.buttonCaption.copy(
                color = if (active) Muted else Paper.copy(alpha = 0.74f),
            ),
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        PixelGlyph(
            glyph = if (active) PixelGlyph.Stop else PixelGlyph.ArrowRight,
            size = 12.dp,
            tint = content,
        )
    }
}

/** Flat text action with a safe touch target. */
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Ink,
    underlined: Boolean = false,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    Text(
        text = text,
        style = PoemType.action.copy(
            color = if (enabled) color else Faint,
            textDecoration = if (underlined) TextDecoration.Underline else null,
        ),
        modifier = modifier
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 12.dp),
        maxLines = 1,
    )
}

/** Text + pixel arrow, used for "更换" and similar navigational actions. */
@Composable
fun ArrowAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Ink,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = PoemType.action.copy(color = color), maxLines = 1)
        Spacer(Modifier.width(7.dp))
        PixelGlyph(PixelGlyph.ArrowRight, size = 10.dp, tint = color)
    }
}

/** Footer epigraph: one original line a day, under a hairline. */
@Composable
fun Epigraph(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Rule()
        Spacer(Modifier.height(10.dp))
        PixelLabel(cn = "今日", en = "TODAY")
        Spacer(Modifier.height(6.dp))
        Text(poemForToday(), style = PoemType.epigraph)
    }
}

/**
 * Custom bottom sheet: white, square corners, 1dp ink top edge, dim scrim.
 * Uses a Dialog so it covers the tab bar and handles back/outside dismissal.
 */
@Composable
fun PoemBottomSheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    cnLabel: String? = null,
    enLabel: String = "SHEET",
    tall: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val scrimInteraction = remember { MutableInteractionSource() }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .then(if (tall) Modifier.fillMaxHeight(0.88f) else Modifier)
                    .background(Paper)
                    .navigationBarsPadding()
                    .then(modifier),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Ink),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        PixelLabel(cn = cnLabel, en = enLabel)
                        Spacer(Modifier.height(5.dp))
                        Text(title, style = PoemType.sectionTitle, maxLines = 1)
                    }
                    val closeInteraction = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .clickable(
                                interactionSource = closeInteraction,
                                indication = null,
                                onClick = onDismiss,
                            )
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("关闭", style = PoemType.action.copy(color = Muted))
                        Spacer(Modifier.width(6.dp))
                        PixelGlyph(PixelGlyph.Close, size = 9.dp, tint = Muted)
                    }
                }
                Rule()
                content()
            }
        }
    }
}

/** Square-corner confirmation dialog; red confirm text for destructive actions. */
@Composable
fun PoemConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val scrimInteraction = remember { MutableInteractionSource() }
        val cancelInteraction = remember { MutableInteractionSource() }
        val confirmInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 26.dp)
                    .fillMaxWidth()
                    .background(Paper)
                    .border(1.dp, Ink)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(20.dp),
            ) {
                PixelLabel(cn = "确认", en = "CONFIRM")
                Spacer(Modifier.height(8.dp))
                Text(title, style = PoemType.dialogTitle)
                Spacer(Modifier.height(8.dp))
                Text(message, style = PoemType.bodySmall.copy(color = Muted))
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "取消",
                        style = PoemType.action.copy(color = Muted),
                        modifier = Modifier
                            .clickable(
                                interactionSource = cancelInteraction,
                                indication = null,
                                onClick = onDismiss,
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = confirmLabel,
                        style = PoemType.action.copy(
                            color = if (destructive) Signal else Ink,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier
                            .clickable(
                                interactionSource = confirmInteraction,
                                indication = null,
                                onClick = onConfirm,
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

/**
 * Underlined text field. No Material OutlinedTextField: the underline and the
 * label carry the form, which keeps the Swiss/print feel.
 */
@Composable
fun UnderlineField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    imeAction: ImeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Text(label, style = PoemType.cjkLabel.copy(color = Muted))
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 26.dp)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused },
            textStyle = PoemType.fieldValue,
            singleLine = singleLine,
            cursorBrush = SolidColor(Signal),
            keyboardOptions = KeyboardOptions(
                capitalization = capitalization,
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(placeholder, style = PoemType.fieldPlaceholder)
                    }
                    innerTextField()
                }
            },
        )
        Spacer(Modifier.height(5.dp))
        Rule(color = if (focused) Ink else Rule)
    }
}

/**
 * Underlined selection tab used for 全部 / 收藏 and similar local filters.
 * Small, quiet, text-first; the red 2dp rule is the only active marker.
 */
@Composable
fun TextChoice(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(top = 12.dp, bottom = 2.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = text,
            style = PoemType.action.copy(
                color = if (selected) Ink else Muted,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            maxLines = 1,
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .width(30.dp)
                .height(2.dp)
                .background(if (selected) Signal else Color.Transparent),
        )
    }
}

/**
 * Inline error / permission strip: a red 2dp block bar, human-readable copy,
 * optional action. No rounded callout boxes.
 */
@Composable
fun NoticeStrip(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(SignalWash)
            .padding(vertical = 10.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(20.dp)
                .background(Signal),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = message,
            style = PoemType.bodySmall.copy(color = Ink),
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = actionLabel,
                style = PoemType.action.copy(color = Ink, fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAction,
                    )
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                maxLines = 1,
            )
        }
    }
}

/** A tiny square button with a glyph, with a 44dp touch target. */
@Composable
fun GlyphButton(
    glyph: PixelGlyph,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Ink,
    size: Dp = 14.dp,
    contentDescription: String? = null,
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        PixelGlyph(glyph, size = size, tint = tint)
    }
}
