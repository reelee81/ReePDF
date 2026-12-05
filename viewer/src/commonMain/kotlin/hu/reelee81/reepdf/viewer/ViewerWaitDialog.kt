package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.progress_percent
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ViewerWaitDialog(
    caption: String,
    buttonLabel: String,
    colors: ReeColors,
    viewerColors: ViewerColors,
    overlayColor: Color,
    fontFamily: FontFamily,
    mainPanelWidth: Dp,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    ViewerDialog(
        colors = colors,
        viewerColors = viewerColors,
        overlayColor = overlayColor,
        mainPanelWidth = mainPanelWidth,
        onOutside = null,
        modifier = modifier,
        padding = PROGRESS_PADDING,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ViewerProgressContent(caption, buttonLabel, viewerColors, fontFamily, onCancel)
    }
}

@Composable
internal fun ColumnScope.ViewerProgressContent(
    caption: String,
    buttonLabel: String,
    colors: ViewerColors,
    fontFamily: FontFamily,
    onCancel: () -> Unit,
    percent: Int? = null,
    cancelEnabled: Boolean = true
) {
    ViewerDialogText(caption, CAPTION_SIZE, colors.progressText, fontFamily)
    if (percent == null) {
        ViewerProgressBar(
            indicator = colors.progressIndicator,
            track = colors.progressTrack,
            modifier = Modifier.progressSemantics().padding(top = GAP).fillMaxWidth().height(TRACK_THICKNESS)
        )
    } else {
        Row(Modifier.padding(top = GAP).fillMaxWidth().height(TRACK_THICKNESS), verticalAlignment = Alignment.CenterVertically) {
            ViewerProgressBar(colors.progressIndicator, colors.progressTrack, Modifier.progressShown(percent).weight(1f).fillMaxHeight(), percent)
            if (percent >= 0) PercentLabel(percent, colors, fontFamily)
        }
    }
    ViewerTextButton(buttonLabel, colors, fontFamily, onCancel, Modifier.padding(top = GAP), cancelEnabled)
}

@Composable
private fun PercentLabel(percent: Int, colors: ViewerColors, fontFamily: FontFamily) {
    val style = dialogTextStyle(CAPTION_SIZE, colors.progressText, fontFamily).copy(textAlign = TextAlign.Right)
    val measurer = rememberTextMeasurer()
    val widest = stringResource(Res.string.progress_percent, FULL_PERCENT)
    val minWidth = remember(measurer, widest, style) { measurer.measure(widest, style).size.width }
    BasicText(
        text = stringResource(Res.string.progress_percent, percent),
        modifier = Modifier.padding(start = PERCENT_GAP)
            .widthIn(min = with(LocalDensity.current) { minWidth.toDp() })
            .wrapContentHeight(unbounded = true),
        style = style
    )
}

internal val PROGRESS_PADDING = PaddingValues(16.dp)
internal val CAPTION_SIZE = 14.dp
private val GAP = 16.dp
private val TRACK_THICKNESS = 4.dp
private val PERCENT_GAP = 12.dp
private const val FULL_PERCENT = 100
