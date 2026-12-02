package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun ViewerWaitDialog(
    caption: String,
    buttonLabel: String,
    colors: ReeColors,
    overlayColor: Color,
    fontFamily: FontFamily,
    mainPanelWidth: Dp,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    ViewerDialog(
        colors = colors,
        overlayColor = overlayColor,
        mainPanelWidth = mainPanelWidth,
        onOutside = null,
        modifier = modifier,
        padding = PaddingValues(INNER_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ViewerDialogText(caption, CAPTION_SIZE, colors.progressInfoTextColor.default, fontFamily)
        ViewerProgressBar(
            indicator = colors.progressIndicatorColor.default,
            track = colors.progressTrackColor.default,
            modifier = Modifier.padding(top = GAP).fillMaxWidth().height(TRACK_THICKNESS)
        )
        ViewerTextButton(buttonLabel, colors, fontFamily, onCancel, Modifier.padding(top = GAP))
    }
}

private val INNER_PADDING = 16.dp
private val CAPTION_SIZE = 14.dp
private val GAP = 16.dp
private val TRACK_THICKNESS = 4.dp
