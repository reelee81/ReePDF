package hu.reelee81.reepdf.viewer

import android.os.Build
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.Magnifier
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density

@Composable
internal actual fun rememberTextLens(): (() -> ViewerLens)? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    val view = LocalView.current
    val density = LocalDensity.current
    return remember(view, density) { { lensOf(view, density) } }
}

@RequiresApi(Build.VERSION_CODES.P)
private fun lensOf(view: View, density: Density): ViewerLens {
    val corner = dialogCorner(view)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ViewerLens.standard(density, corner)
    val glass = Magnifier.Builder(view).setCornerRadius(corner).build()
    return ViewerLens(
        size = Size(glass.width.toFloat(), glass.height.toFloat()),
        zoom = glass.zoom,
        corner = glass.cornerRadius,
        elevation = glass.elevation,
        shift = Offset(glass.defaultHorizontalSourceToMagnifierOffset.toFloat(), glass.defaultVerticalSourceToMagnifierOffset.toFloat())
    )
}

@RequiresApi(Build.VERSION_CODES.P)
private fun dialogCorner(view: View): Float {
    val device = ContextThemeWrapper(view.context, android.R.style.Theme_DeviceDefault)
    val values = device.obtainStyledAttributes(intArrayOf(android.R.attr.dialogCornerRadius))
    return try {
        values.getDimension(0, 0f)
    } finally {
        values.recycle()
    }
}
