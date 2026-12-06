package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.no_text
import hu.reelee81.reepdf.viewer.resources.viewer_save
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ViewerSaveQuestion(
    text: String,
    colors: ReeColors,
    viewerColors: ViewerColors,
    overlayColor: Color,
    fontFamily: FontFamily,
    mainPanelWidth: Dp,
    onDismiss: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    secondButton: StringResource = Res.string.viewer_save
) {
    ViewerDialog(colors, viewerColors, overlayColor, mainPanelWidth, onOutside = onDismiss, modifier = modifier) {
        ViewerDialogText(text, TEXT_SIZE, colors.normalTextColor.default, fontFamily, TEXT_PADDING)
        ViewerDialogButtons(
            listOf(
                ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.no_text), onDiscard),
                ViewerDialogButton(ViewerIcons.popupOk, stringResource(secondButton), onSave)
            ),
            viewerColors
        )
    }
}

private val TEXT_PADDING = PaddingValues(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 12.dp)
private val TEXT_SIZE = 18.dp
