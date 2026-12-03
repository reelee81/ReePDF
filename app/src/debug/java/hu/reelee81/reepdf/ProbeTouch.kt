package hu.reelee81.reepdf

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration

object ProbeTouch {
    private val handler = Handler(Looper.getMainLooper())
    private var busy = false

    fun start(intent: Intent, reply: BroadcastReceiver.PendingResult) {
        val gesture = gesture(intent.getStringExtra(FIRST), intent.getStringExtra(SECOND)) ?: return answer(reply, "error=args")
        if (gesture.moveMs + gesture.holdMs > MAX_MS) return answer(reply, "error=long")
        val screen = ProbeScreens.front ?: return answer(reply, "error=screen")
        if (busy) return answer(reply, "error=busy")
        if (!inside(screen, gesture.fromX, gesture.fromY) || !inside(screen, gesture.toX, gesture.toY)) return answer(reply, "error=outside")
        busy = true
        Run(screen, gesture, reply).start()
    }

    private fun answer(reply: BroadcastReceiver.PendingResult, result: String) {
        reply.resultData = result
        reply.finish()
    }

    private class Gesture(
        val fromX: Float,
        val fromY: Float,
        val toX: Float,
        val toY: Float,
        val moveMs: Long,
        val holdMs: Long
    )

    private class Run(
        private val screen: Activity,
        private val gesture: Gesture,
        private val reply: BroadcastReceiver.PendingResult
    ) : Runnable {
        private var downTime = 0L
        private var frame = 0
        private var handled = false

        fun start() {
            downTime = SystemClock.uptimeMillis()
            handled = send(MotionEvent.ACTION_DOWN, downTime, gesture.fromX, gesture.fromY) ?: return
            schedule()
        }

        override fun run() {
            val now = SystemClock.uptimeMillis()
            val elapsed = now - downTime
            if (gesture.moveMs > 0) {
                val share = (elapsed.toFloat() / gesture.moveMs).coerceAtMost(1f)
                val x = gesture.fromX + (gesture.toX - gesture.fromX) * share
                val y = gesture.fromY + (gesture.toY - gesture.fromY) * share
                send(MotionEvent.ACTION_MOVE, now, x, y) ?: return
            }
            if (elapsed < gesture.moveMs + gesture.holdMs) {
                schedule()
                return
            }
            send(MotionEvent.ACTION_UP, now, gesture.toX, gesture.toY) ?: return
            done("ok=1|down=${ProbeWindow.flag(handled)}|ms=$elapsed")
        }

        private fun schedule() {
            frame++
            handler.postAtTime(this, minOf(downTime + frame * FRAME_MS, downTime + gesture.moveMs + gesture.holdMs))
        }

        private fun send(action: Int, time: Long, x: Float, y: Float): Boolean? {
            if (screen.isFinishing || screen.isDestroyed) {
                done("error=gone")
                return null
            }
            val event = event(downTime, time, action, x, y)
            val at = IntArray(2)
            screen.window.decorView.getLocationOnScreen(at)
            event.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
            return try {
                screen.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }

        private fun done(result: String) {
            busy = false
            answer(reply, result)
        }
    }

    private fun gesture(kind: String?, spec: String?): Gesture? {
        val numbers = spec?.split(',')?.map { it.trim().toFloatOrNull() ?: return null } ?: return null
        return when (kind) {
            "tap" -> numbers.takeIf { it.size == 2 }?.let { (x, y) -> Gesture(x, y, x, y, 0, TAP_MS) }
            "long" -> numbers.takeIf { it.size in 2..3 }?.let { values ->
                val hold = values.getOrNull(2)?.toLong() ?: (ViewConfiguration.getLongPressTimeout() + LONG_EXTRA_MS)
                if (hold <= 0) null else Gesture(values[0], values[1], values[0], values[1], 0, hold)
            }
            "drag" -> numbers.takeIf { it.size in 5..6 }?.let { values ->
                val move = values[4].toLong()
                val hold = values.getOrNull(5)?.toLong() ?: 0
                if (move <= 0 || hold < 0) null else Gesture(values[0], values[1], values[2], values[3], move, hold)
            }
            else -> null
        }
    }

    private fun inside(screen: Activity, x: Float, y: Float): Boolean {
        val decor = screen.window.decorView
        val at = IntArray(2)
        decor.getLocationOnScreen(at)
        return x >= at[0] && y >= at[1] && x < at[0] + decor.width && y < at[1] + decor.height
    }

    private fun event(down: Long, time: Long, action: Int, x: Float, y: Float): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val coordinates = MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = 1f
            size = 1f
        }
        return MotionEvent.obtain(
            down, time, action, 1, arrayOf(properties), arrayOf(coordinates),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        )
    }

    private const val FIRST = "a"
    private const val SECOND = "b"
    private const val FRAME_MS = 16L
    private const val TAP_MS = 80L
    private const val LONG_EXTRA_MS = 300L
    private const val MAX_MS = 3000L
}
