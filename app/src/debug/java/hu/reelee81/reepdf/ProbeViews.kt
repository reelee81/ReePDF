package hu.reelee81.reepdf

import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.TextView

object ProbeViews {
    fun describe(view: View): String {
        val at = IntArray(2)
        view.getLocationOnScreen(at)
        val visible = Rect()
        val seen = view.getGlobalVisibleRect(visible)
        val window = IntArray(2)
        view.rootView.getLocationOnScreen(window)
        visible.offset(window[0], window[1])
        return listOf(
            "ok=1",
            "box=${at[0]},${at[1]},${at[0] + view.width},${at[1] + view.height}",
            "visible=${if (seen) ProbeWindow.rect(visible) else "-"}",
            "shown=${ProbeWindow.flag(view.isShown)}",
            "enabled=${ProbeWindow.flag(view.isEnabled)}"
        ).joinToString("|")
    }

    fun named(view: View, name: String): View? {
        val found = if (name.startsWith(DESCRIPTION)) {
            view.contentDescription?.toString() == name.removePrefix(DESCRIPTION)
        } else {
            view.id != View.NO_ID && runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull() == name
        }
        if (found) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) named(view.getChildAt(index), name)?.let { return it }
        }
        return null
    }

    fun tooltip(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "error=api"
        val bubble = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
            root.findViewById<TextView>(R.id.label_tooltip_text)?.takeIf { it.isShown }
        } ?: return "ok=1|shown=0"
        val at = IntArray(2)
        bubble.getLocationOnScreen(at)
        return listOf(
            "ok=1",
            "shown=1",
            "text=${ProbeWindow.clean(bubble.text)}",
            "box=${at[0]},${at[1]},${at[0] + bubble.width},${at[1] + bubble.height}"
        ).joinToString("|")
    }

    private const val DESCRIPTION = "desc:"
}
