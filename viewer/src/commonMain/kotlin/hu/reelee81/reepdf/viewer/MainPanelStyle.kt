package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily

@Immutable
class MainPanelStyle(val night: Boolean, val colors: ReeColors, val viewerColors: ViewerColors, val fontFamily: FontFamily)

@Composable
fun rememberMainPanelStyle(fontFamily: FontFamily): MainPanelStyle {
    val dark = isSystemInDarkTheme()
    return remember(dark, fontFamily) {
        MainPanelStyle(
            night = dark,
            colors = if (dark) ReeColors.dark else ReeColors.light,
            viewerColors = if (dark) ViewerColors.dark else ViewerColors.light,
            fontFamily = fontFamily
        )
    }
}
