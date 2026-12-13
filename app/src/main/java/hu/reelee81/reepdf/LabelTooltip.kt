package hu.reelee81.reepdf

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import hu.reelee81.reepdf.viewer.ViewerTooltipPlacement

class LabelTooltip(private val column: () -> View?) {
    private val handler = Handler(Looper.getMainLooper())
    private val hide = Runnable { dismiss() }
    private var popup: PopupWindow? = null

    fun onTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> dismiss()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (popup != null) {
                handler.removeCallbacks(hide)
                handler.postDelayed(hide, HIDE_AFTER_RELEASE_MS)
            }
        }
    }

    fun dismiss() {
        handler.removeCallbacks(hide)
        popup?.dismiss()
        popup = null
    }

    fun show(anchor: View, text: String, area: Rect) {
        if (!anchor.isAttachedToWindow) return
        dismiss()
        val context = anchor.context
        val resources = context.resources
        val bubble = LayoutInflater.from(context).inflate(R.layout.label_tooltip, FrameLayout(context), false) as TextView
        bubble.text = text
        val root = anchor.rootView
        val insets = ViewCompat.getRootWindowInsets(anchor)?.getInsets(WindowInsetsCompat.Type.systemBars())
        val edge = resources.getDimensionPixelSize(R.dimen.dp_16)
        val gap = resources.getDimensionPixelSize(R.dimen.dp_8)
        val screen = IntRect(
            edge + (insets?.left ?: 0),
            edge + (insets?.top ?: 0),
            root.width - edge - (insets?.right ?: 0),
            root.height - edge - (insets?.bottom ?: 0)
        )
        val bounds = columnArea(screen)
        bubble.measure(
            View.MeasureSpec.makeMeasureSpec(bounds.width.coerceAtLeast(0), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val location = IntArray(2)
        anchor.getLocationInWindow(location)
        val place = ViewerTooltipPlacement.place(
            IntRect(location[0] + area.left, location[1] + area.top, location[0] + area.right, location[1] + area.bottom),
            IntSize(bubble.measuredWidth, bubble.measuredHeight),
            bounds,
            gap
        )
        popup = PopupWindow(bubble, bubble.measuredWidth, bubble.measuredHeight, false).apply {
            isTouchable = false
            elevation = resources.getDimension(R.dimen.dp_3)
            animationStyle = android.R.style.Animation_Toast
            showAtLocation(anchor, Gravity.NO_GRAVITY, place.x, place.y)
        }
    }

    private fun columnArea(screen: IntRect): IntRect {
        val view = column()?.takeIf { it.isLaidOut && it.width > 0 } ?: return screen
        val location = IntArray(2)
        view.getLocationInWindow(location)
        return ViewerTooltipPlacement.inColumn(screen, location[0] + view.paddingLeft, location[0] + view.width - view.paddingRight)
    }

    private companion object {
        const val HIDE_AFTER_RELEASE_MS = 1500L
    }
}
