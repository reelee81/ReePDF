package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.app_name
import hu.reelee81.reepdf.viewer.resources.menu
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MainTopBar(screen: MainScreenState, fontFamily: FontFamily) {
    val dark = isSystemInDarkTheme()
    ViewerTopBar(
        title = stringResource(Res.string.app_name),
        actions = listOf(ViewerBarAction(ViewerIcons.menu, stringResource(Res.string.menu), onClick = screen.menu::open)),
        colors = if (dark) ViewerColors.dark else ViewerColors.light,
        background = (if (dark) ReePalette.dark else ReePalette.light).appBackgroundColor,
        fontFamily = fontFamily,
        onBack = screen::requestExit
    )
}
