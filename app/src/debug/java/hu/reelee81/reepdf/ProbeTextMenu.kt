package hu.reelee81.reepdf

import android.app.Activity
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.ImageButton
import android.widget.TextView
import kotlin.math.roundToInt

object ProbeTextMenu {
    fun state(): String = (listOf("ok=1") + keys() + "handles=${handles()}").joinToString("|")

    fun keys(): List<String> {
        val panel = panel()
        val buttons = panel?.let(::buttons).orEmpty()
        return listOf(
            "bar=${ProbeWindow.flag(buttons.isNotEmpty())}",
            "barBox=${panel?.takeIf { buttons.isNotEmpty() }?.let { ProbeWindow.rect(box(it)) } ?: "-"}",
            "barMore=${panel?.let(::more)?.let { ProbeWindow.rect(box(it)) } ?: "-"}",
            "buttons=${buttons.joinToString(";") { "${ProbeWindow.clean(it.text)}@${ProbeWindow.rect(box(it))}" }.ifEmpty { "-" }}"
        )
    }

    fun labels(screen: Activity): String = listOf(
        "ok=1",
        "cut=${ProbeWindow.clean(screen.getString(android.R.string.cut))}",
        "copy=${ProbeWindow.clean(screen.getString(android.R.string.copy))}",
        "paste=${ProbeWindow.clean(screen.getString(android.R.string.paste))}",
        "selectAll=${ProbeWindow.clean(screen.getString(android.R.string.selectAll))}"
    ).joinToString("|")

    fun press(label: String?): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "error=api"
        if (label.isNullOrEmpty()) return "error=text"
        val panel = panel() ?: return "error=missing"
        val target = if (label == MORE) more(panel) else buttons(panel).firstOrNull { it.text.toString() == label }
        if (target == null) return "error=missing"
        tap(target)
        return "ok=1|box=${ProbeWindow.rect(box(target))}"
    }

    private fun panel(): View? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return WindowInspector.getGlobalWindowViews().mapNotNull { it.findViewWithTag(TAG) }.lastOrNull { it.isShown && it.alpha > 0f }
    }

    private fun buttons(panel: View): List<TextView> =
        views(panel).filterIsInstance<TextView>().filter { it.text.isNotBlank() }.sortedWith(compareBy({ box(it).top }, { box(it).left }))

    private fun more(panel: View): View? = views(panel).firstOrNull { it is ImageButton }

    private fun views(view: View): List<View> = when {
        view.visibility != View.VISIBLE || view.width == 0 || view.height == 0 -> emptyList()
        view is ViewGroup -> listOf(view) + (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
        else -> listOf(view)
    }

    fun handleWindow(x: Float, y: Float): View? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return WindowInspector.getGlobalWindowViews().filter { it.isShown }.lastOrNull { root ->
            box(root).contains(x.roundToInt(), y.roundToInt()) && ProbeList.hits(root).any { hit -> hit.node.config.any { it.key.name == HANDLE } }
        }
    }

    private fun handles(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "-"
        val found = WindowInspector.getGlobalWindowViews().filter { it.isShown }.flatMap(ProbeList::hits)
            .filter { hit -> hit.node.config.any { it.key.name == HANDLE } }
        return found.joinToString(";") { ProbeSemantics.box(it.node) }.ifEmpty { "-" }
    }

    private fun tap(target: View) {
        val root = target.rootView
        val window = IntArray(2).also(root::getLocationOnScreen)
        val place = box(target)
        val x = place.exactCenterX() - window[0]
        val y = place.exactCenterY() - window[1]
        val down = SystemClock.uptimeMillis()
        for ((action, time) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to down + TAP_MS)) {
            val event = MotionEvent.obtain(down, time, action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            root.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun box(view: View): Rect {
        val at = IntArray(2).also(view::getLocationOnScreen)
        return Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    }

    private const val TAG = "floating_toolbar"
    private const val HANDLE = "SelectionHandleInfo"
    private const val MORE = "more"
    private const val TAP_MS = 40L
}
