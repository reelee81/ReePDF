package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

internal val LocalInflatedLocale = staticCompositionLocalOf<Locale> { error("LocalInflatedLocale is not provided") }

@Composable
internal actual fun twoDecimals(value: Float): String = String.format(LocalInflatedLocale.current, "%.2f", value)
