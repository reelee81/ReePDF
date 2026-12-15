package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

@Composable
internal actual fun twoDecimals(value: Float): String = String.format(LocalConfiguration.current.locales[0], "%.2f", value)
