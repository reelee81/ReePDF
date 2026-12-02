package hu.reelee81.reepdf.viewer

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun ViewerDialog(
    colors: ReeColors,
    overlayColor: Color,
    mainPanelWidth: Dp,
    onOutside: (() -> Unit)?,
    modifier: Modifier = Modifier,
    padding: PaddingValues = NO_PADDING,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit
) {
    ViewerDialogOverlay(overlayColor, onOutside, modifier) {
        ViewerDialogPanel(colors, mainPanelWidth, padding = padding, horizontalAlignment = horizontalAlignment, content = content)
    }
}

@Composable
internal fun ViewerDialogOverlay(
    overlayColor: Color,
    onOutside: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier.fillMaxSize()
            .background(overlayColor)
            .pointerInput(onOutside) { detectTapGestures(onTap = { onOutside?.invoke() }) },
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
internal fun ViewerDialogPanel(
    colors: ReeColors,
    mainPanelWidth: Dp,
    padding: PaddingValues = NO_PADDING,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    scroll: ScrollState? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier.dialogFrame(mainPanelWidth)
            .fillMaxWidth()
            .background(colors.alertdialogBackgroundColor.default, RoundedCornerShape(PANEL_RADIUS))
            .pointerInput(Unit) { detectTapGestures { } }
            .then(if (scroll == null) Modifier else Modifier.verticalScroll(scroll))
            .padding(padding),
        horizontalAlignment = horizontalAlignment,
        content = content
    )
}

@Composable
internal fun ColumnScope.ViewerDialogText(
    text: String,
    size: Dp,
    color: Color,
    fontFamily: FontFamily,
    padding: PaddingValues = NO_PADDING,
    margin: PaddingValues = NO_PADDING
) {
    BasicText(
        text = text,
        modifier = Modifier.weight(1f, fill = false)
            .padding(margin)
            .verticalScroll(rememberScrollState())
            .fillMaxWidth()
            .padding(padding),
        style = dialogTextStyle(size, color, fontFamily)
    )
}

@Composable
internal fun ViewerDialogTitle(text: String, colors: ReeColors, fontFamily: FontFamily) {
    BasicText(
        text = text,
        modifier = Modifier.fillMaxWidth().padding(top = TITLE_TOP),
        style = dialogTextStyle(TITLE_SIZE, colors.signatureChooserTitleTextColor.default, fontFamily)
    )
}

@Composable
internal fun ViewerDialogLink(text: String, color: Color, fontFamily: FontFamily, onClick: () -> Unit) {
    BasicText(
        text = text,
        modifier = Modifier.fillMaxWidth()
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(bottom = LINK_BOTTOM),
        style = dialogTextStyle(LINK_SIZE, color, fontFamily).copy(textDecoration = TextDecoration.Underline)
    )
}

@Composable
internal fun dialogTextStyle(size: Dp, color: Color, fontFamily: FontFamily): TextStyle {
    val density = LocalDensity.current
    return TextStyle(
        color = color,
        fontSize = with(density) { size.toSp() },
        fontFamily = fontFamily,
        textAlign = TextAlign.Center
    )
}

internal class ViewerDialogButton(val label: String, val onClick: () -> Unit, val enabled: Boolean = true)

@Composable
internal fun ViewerDialogButtons(buttons: List<ViewerDialogButton>, colors: ReeColors, fontFamily: FontFamily) {
    Row(Modifier.fillMaxWidth()) {
        for (button in buttons) {
            ViewerTextButton(button.label, colors, fontFamily, button.onClick, Modifier.weight(1f), button.enabled)
        }
    }
}

@Composable
internal fun ViewerTextButton(
    label: String,
    colors: ReeColors,
    fontFamily: FontFamily,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val textColor = when {
        !enabled -> colors.materialTextbuttonTextColor.of(ReeColorState.DISABLED)
        pressed -> colors.materialTextbuttonTextColor.of(ReeColorState.PRESSED)
        else -> colors.materialTextbuttonTextColor.default
    }
    val pressedBackground = colors.materialTextbuttonRippleColor.default.copy(alpha = PRESSED_ALPHA)
    Box(
        modifier.padding(vertical = BUTTON_INSET)
            .heightIn(min = BUTTON_MIN_HEIGHT)
            .background(if (pressed) pressedBackground else Color.Transparent, RoundedCornerShape(BUTTON_RADIUS))
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = BUTTON_PADDING),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = label,
            style = TextStyle(
                color = textColor,
                fontSize = with(density) { BUTTON_TEXT_SIZE.toSp() },
                lineHeight = with(density) { BUTTON_LINE_HEIGHT.toSp() },
                fontFamily = fontFamily,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

@Composable
internal fun ViewerProgressBar(indicator: Color, track: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition()
    val time by transition.animateFloat(
        initialValue = 0f,
        targetValue = CYCLE_MS.toFloat(),
        animationSpec = infiniteRepeatable(tween(CYCLE_MS, easing = LinearEasing), RepeatMode.Restart)
    )
    Canvas(modifier) {
        val gap = GAP_FRACTION_DP.toPx() / size.width
        val first = segment(time, 333f, 850f) to segment(time, 0f, 750f)
        val second = segment(time, 1267f, 533f) to segment(time, 1000f, 567f)
        val active = listOf(first, second).filter { (start, end) -> end > start }
        var trackStart = 0f
        for ((start, end) in active.sortedBy { it.first }) {
            drawBar(track, trackStart, start - gap)
            drawBar(indicator, start, end)
            trackStart = end + gap
        }
        drawBar(track, trackStart, 1f)
    }
}

private fun segment(time: Float, delay: Float, duration: Float): Float =
    FastOutSlowInEasing.transform(((time - delay) / duration).coerceIn(0f, 1f))

private fun DrawScope.drawBar(color: Color, start: Float, end: Float) {
    val from = start.coerceIn(0f, 1f) * size.width
    val to = end.coerceIn(0f, 1f) * size.width
    if (to - from <= 0f) return
    drawRoundRect(color, Offset(from, 0f), Size(to - from, size.height), CornerRadius(size.height / 2))
}

private fun Modifier.dialogFrame(mainPanelWidth: Dp): Modifier = widthIn(max = mainPanelWidth).padding(DIALOG_EDGE)

internal fun dialogWidth(availableWidth: Dp, mainPanelWidth: Dp): Dp = minOf(availableWidth, mainPanelWidth) - DIALOG_EDGE * 2

internal val DIALOG_EDGE = 16.dp
private val NO_PADDING = PaddingValues(0.dp)
private val PANEL_RADIUS = 12.dp
private val TITLE_TOP = 16.dp
private val TITLE_SIZE = 18.dp
private val LINK_SIZE = 14.dp
private val LINK_BOTTOM = 16.dp
private val GAP_FRACTION_DP = 4.dp
private val BUTTON_INSET = 4.dp
private val BUTTON_MIN_HEIGHT = 40.dp
private val BUTTON_RADIUS = 4.dp
private val BUTTON_PADDING = 12.dp
private val BUTTON_TEXT_SIZE = 13.dp
private val BUTTON_LINE_HEIGHT = 17.dp
private const val PRESSED_ALPHA = 0.5f
private const val CYCLE_MS = 1800
