package hu.reelee81.reepdf

import android.app.Activity
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.Magnifier
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import hu.reelee81.reepdf.viewer.HANDLE_WINDOW_TAG
import kotlin.math.roundToInt

object ProbeMagnifier {
    private const val PLACE = "MagnifierPositionInRoot"

    fun places(screen: Activity): String {
        val shown = ProbeSemantics.nodes(screen).mapNotNull { node ->
            val read = node.config.firstOrNull { it.key.name == PLACE }?.value as? Function0<*>
            (read?.invoke() as? Offset)?.takeIf { it.isSpecified }?.let { node to it + node.positionOnScreen - node.positionInRoot }
        }
        val places = shown.joinToString(";") { (_, at) -> "${at.x.roundToInt()},${at.y.roundToInt()}" }.ifEmpty { "-" }
        val glasses = shown.joinToString(";") { (node, _) -> ProbeSemantics.box(node) }.ifEmpty { "-" }
        val drawn = (screen as? PdfViewer)?.let { ProbeViewer(it).drawnHandles() } ?: "-"
        return "ok=1|count=${shown.size}|at=$places|glass=$glasses|drawn=$drawn|windows=${windows { true }}|touchable=${windows(::takesTouch)}"
    }

    fun isWindow(node: SemanticsNode): Boolean = node.config.getOrNull(SemanticsProperties.TestTag) == HANDLE_WINDOW_TAG

    private fun windows(counts: (View) -> Boolean): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "-"
        return WindowInspector.getGlobalWindowViews().filter { it.isShown && counts(it) }.flatMap(ProbeList::hits)
            .filter { isWindow(it.node) }
            .joinToString(";") { ProbeSemantics.box(it.node) }.ifEmpty { "-" }
    }

    private fun takesTouch(root: View): Boolean =
        (root.layoutParams as? WindowManager.LayoutParams)?.let { it.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0 } == true

    fun look(screen: Activity): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "error=api"
        val view = screen.window.decorView
        val field = Magnifier::class.java.getConstructor(View::class.java).newInstance(view)
        val device = ContextThemeWrapper(screen, android.R.style.Theme_DeviceDefault).obtainStyledAttributes(intArrayOf(android.R.attr.dialogCornerRadius))
        val corner = device.getDimension(0, 0f)
        device.recycle()
        return "ok=1|field=${describe(field)}|page=${describe(Magnifier.Builder(view).setCornerRadius(corner).build())}"
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun describe(glass: Magnifier): String = listOf(
        glass.width,
        glass.height,
        glass.zoom,
        glass.elevation,
        glass.cornerRadius,
        glass.defaultHorizontalSourceToMagnifierOffset,
        glass.defaultVerticalSourceToMagnifierOffset
    ).joinToString(",")
}
