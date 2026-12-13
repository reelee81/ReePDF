package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntRect
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.app_name
import hu.reelee81.reepdf.viewer.resources.menu
import org.jetbrains.compose.resources.stringResource

@Composable
fun MainTopBar(screen: MainScreenState, fontFamily: FontFamily, tooltip: (String, IntRect) -> Unit) {
    val dark = isSystemInDarkTheme()
    val tooltips = remember(tooltip) { ViewerTooltipState(tooltip) }
    CompositionLocalProvider(LocalViewerTooltip provides tooltips) {
        ViewerTopBar(
            title = stringResource(Res.string.app_name),
            actions = listOf(ViewerBarAction(ViewerIcons.menu, stringResource(Res.string.menu), onClick = screen.menu::open)),
            colors = if (dark) ViewerColors.dark else ViewerColors.light,
            background = (if (dark) ReePalette.dark else ReePalette.light).appBackgroundColor,
            fontFamily = fontFamily,
            onBack = screen::requestExit
        )
    }
}
