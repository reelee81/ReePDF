package hu.reelee81.reepdf

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import hu.reelee81.reepdf.viewer.ViewerViewport
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Rect as ComposeRect

object ProbeSurface {
    fun box(screen: Activity, view: ViewerViewport?, bottomGap: Boolean): Rect? {
        view ?: return null
        val root = root(screen) ?: return null
        val density = screen.resources.displayMetrics.density
        val bar = (BAR_DP * density).roundToInt()
        val gap = if (bottomGap) (BOTTOM_GAP_DP * density).roundToInt() else 0
        if (abs(root.height - bar - gap - view.height) > 1) return null
        val at = IntArray(2)
        root.getLocationOnScreen(at)
        return Rect(at[0], at[1] + bar, at[0] + view.width, at[1] + bar + view.height)
    }

    fun text(view: ViewerViewport?, surface: Rect?): String = when {
        view == null -> "-"
        surface == null -> "?"
        else -> ProbeWindow.rect(surface)
    }

    fun onScreen(surface: Rect?, shown: ComposeRect?): String {
        if (surface == null || shown == null) return "-"
        return ProbeWindow.rect(
            Rect(
                surface.left + shown.left.roundToInt(),
                surface.top + shown.top.roundToInt(),
                surface.left + shown.right.roundToInt(),
                surface.top + shown.bottom.roundToInt()
            )
        )
    }

    fun root(screen: Activity): View? = composeRoot(screen.window.decorView)

    private fun composeRoot(view: View): View? = when (view) {
        is RootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { composeRoot(view.getChildAt(it)) }
        else -> null
    }

    private const val BAR_DP = 56f
    private const val BOTTOM_GAP_DP = 32f
}
