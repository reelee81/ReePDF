package hu.reelee81.reepdf

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

object ProbeTouch {
    private val handler = Handler(Looper.getMainLooper())
    private var since: Long? = null
    private var last: String? = null

    fun start(intent: Intent, reply: BroadcastReceiver.PendingResult) {
        val gesture = gesture(intent.getStringExtra(FIRST), intent.getStringExtra(SECOND)) ?: return answer(reply, "error=args")
        val modes = intent.getStringExtra(THIRD)?.split(',')?.toSet().orEmpty()
        if (modes.any { it != NOWAIT && it != STILL && it != HANDLE }) return answer(reply, "error=mode")
        val nowait = NOWAIT in modes
        if (gesture.totalMs > if (nowait) MAX_NOWAIT_MS else MAX_MS) return answer(reply, "error=long")
        val screen = ProbeScreens.window ?: return answer(reply, "error=screen")
        if (since != null) return answer(reply, "error=busy")
        if (gesture.points().any { (x, y) -> !inside(screen, x, y) }) return answer(reply, "error=outside")
        val target = if (HANDLE in modes) {
            val (x, y) = gesture.points().first()
            ProbeTextMenu.handleWindow(x, y) ?: return answer(reply, "error=handle")
        } else {
            null
        }
        val run = Run(screen, gesture, reply.takeUnless { nowait }, still = STILL in modes, target = target)
        last = null
        if (nowait) answer(reply, "ok=1|started=1")
        run.start()
    }

    fun state(): String {
        val started = since
        val result = last
        return when {
            started != null -> "touch=running|ms=${SystemClock.uptimeMillis() - started}"
            result != null -> "touch=done|$result"
            else -> "touch=none"
        }
    }

    private fun answer(reply: BroadcastReceiver.PendingResult, result: String) {
        reply.resultData = result
        reply.finish()
    }

    private class Finger(val fromX: Float, val fromY: Float, val toX: Float, val toY: Float, val back: Float = 0f) {
        fun at(share: Float): Pair<Float, Float> {
            val along = when {
                back == 0f -> share
                share <= 0.5f -> share * 2f
                else -> 1f - (share * 2f - 1f) * back
            }
            return (fromX + (toX - fromX) * along) to (fromY + (toY - fromY) * along)
        }
    }

    private class Gesture(
        val fingers: List<Finger>,
        val startHoldMs: Long,
        val moveMs: Long,
        val endHoldMs: Long,
        val second: LongRange? = null
    ) {
        val totalMs: Long
            get() = startHoldMs + moveMs + endHoldMs

        fun points(): List<Pair<Float, Float>> = fingers.flatMap { listOf(it.at(0f), it.at(0.5f), it.at(1f)) }
    }

    private class Run(
        private val screen: Activity,
        private val gesture: Gesture,
        private val reply: BroadcastReceiver.PendingResult?,
        private val still: Boolean,
        private val target: View?
    ) : Runnable {
        private var downTime = 0L
        private var frame = 0
        private var arrived = false
        private var handled = false
        private var pointers = 1
        private var secondLifted = false

        fun start() {
            downTime = SystemClock.uptimeMillis()
            since = downTime
            handled = send(MotionEvent.ACTION_DOWN, downTime, 1, 0f) ?: return
            if (gesture.fingers.size > 1 && gesture.second == null) {
                send(secondFinger(MotionEvent.ACTION_POINTER_DOWN), downTime, 2, 0f) ?: return
                pointers = 2
            }
            schedule()
        }

        override fun run() {
            val now = SystemClock.uptimeMillis()
            val elapsed = now - downTime
            val span = gesture.second
            if (span != null && pointers == 1 && !secondLifted && elapsed >= span.first) {
                send(secondFinger(MotionEvent.ACTION_POINTER_DOWN), now, 2, 0f) ?: return
                pointers = 2
            } else if (span != null && pointers == 2 && elapsed >= span.last) {
                send(secondFinger(MotionEvent.ACTION_POINTER_UP), now, 2, 0f) ?: return
                pointers = 1
                secondLifted = true
            }
            if (gesture.moveMs > 0 && elapsed >= gesture.startHoldMs && !(still && arrived)) {
                val share = ((elapsed - gesture.startHoldMs).toFloat() / gesture.moveMs).coerceAtMost(1f)
                send(MotionEvent.ACTION_MOVE, now, pointers, share) ?: return
                arrived = share >= 1f
            } else if (span != null && !still) {
                send(MotionEvent.ACTION_MOVE, now, pointers, 0f) ?: return
            }
            if (elapsed < gesture.totalMs) {
                schedule()
                return
            }
            if (pointers > 1) send(secondFinger(MotionEvent.ACTION_POINTER_UP), now, 2, 1f) ?: return
            send(MotionEvent.ACTION_UP, now, 1, 1f) ?: return
            done("ok=1|down=${ProbeWindow.flag(handled)}|ms=$elapsed")
        }

        private fun schedule() {
            frame++
            handler.postAtTime(this, minOf(downTime + frame * FRAME_MS, downTime + gesture.totalMs))
        }

        private fun send(action: Int, time: Long, count: Int, share: Float): Boolean? {
            if (screen.isFinishing || screen.isDestroyed || target?.isAttachedToWindow == false) {
                done("error=gone")
                return null
            }
            val event = event(downTime, time, action, gesture.fingers.take(count).map { it.at(share) })
            val at = IntArray(2)
            (target ?: screen.window.decorView).getLocationOnScreen(at)
            event.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
            return try {
                target?.dispatchTouchEvent(event) ?: screen.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }

        private fun done(result: String) {
            since = null
            last = result
            reply?.let { answer(it, result) }
        }
    }

    private fun gesture(kind: String?, spec: String?): Gesture? {
        val numbers = spec?.split(',')?.map { it.trim().toFloatOrNull() ?: return null } ?: return null
        return when (kind) {
            "tap" -> numbers.takeIf { it.size == 2 }?.let { (x, y) -> Gesture(listOf(Finger(x, y, x, y)), 0, 0, TAP_MS) }
            "long" -> numbers.takeIf { it.size in 2..3 }?.let { values ->
                val hold = values.getOrNull(2)?.toLong() ?: longPressMs()
                if (hold <= 0) null else Gesture(listOf(Finger(values[0], values[1], values[0], values[1])), 0, 0, hold)
            }
            "drag" -> numbers.takeIf { it.size in 5..6 }?.let { values ->
                val move = values[4].toLong()
                val hold = values.getOrNull(5)?.toLong() ?: 0
                if (move <= 0 || hold < 0) null else Gesture(listOf(Finger(values[0], values[1], values[2], values[3])), 0, move, hold)
            }
            "long-drag" -> numbers.takeIf { it.size in 5..8 }?.let { values ->
                val move = values[4].toLong()
                val press = values.getOrNull(5)?.toLong() ?: longPressMs()
                val hold = values.getOrNull(6)?.toLong() ?: 0
                val back = values.getOrNull(7) ?: 0f
                if (move <= 0 || press <= 0 || hold < 0 || back < 0f || back > MAX_BACK) null
                else Gesture(listOf(Finger(values[0], values[1], values[2], values[3], back)), press, move, hold)
            }
            "two" -> numbers.takeIf { it.size in 6..7 }?.let { values ->
                val wait = values[4].toLong()
                val press = values[5].toLong()
                val after = values.getOrNull(6)?.toLong() ?: 0
                if (wait < 0 || press <= 0 || after < 0) null
                else Gesture(
                    listOf(Finger(values[0], values[1], values[0], values[1]), Finger(values[2], values[3], values[2], values[3])),
                    0, 0, wait + press + after, wait..wait + press
                )
            }
            "pinch" -> numbers.takeIf { it.size in 9..10 }?.let { values ->
                val move = values[8].toLong()
                val hold = values.getOrNull(9)?.toLong() ?: 0
                if (move <= 0 || hold < 0) null
                else Gesture(listOf(Finger(values[0], values[1], values[4], values[5]), Finger(values[2], values[3], values[6], values[7])), 0, move, hold)
            }
            else -> null
        }
    }

    private fun longPressMs(): Long = ViewConfiguration.getLongPressTimeout() + LONG_EXTRA_MS

    private fun secondFinger(action: Int): Int = action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private fun inside(screen: Activity, x: Float, y: Float): Boolean {
        val decor = screen.window.decorView
        val at = IntArray(2)
        decor.getLocationOnScreen(at)
        return x >= at[0] && y >= at[1] && x < at[0] + decor.width && y < at[1] + decor.height
    }

    private fun event(down: Long, time: Long, action: Int, points: List<Pair<Float, Float>>): MotionEvent {
        val properties = Array(points.size) { index ->
            MotionEvent.PointerProperties().apply {
                id = index
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coordinates = Array(points.size) { index ->
            MotionEvent.PointerCoords().apply {
                x = points[index].first
                y = points[index].second
                pressure = 1f
                size = 1f
            }
        }
        return MotionEvent.obtain(
            down, time, action, points.size, properties, coordinates,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        )
    }

    private const val FIRST = "a"
    private const val SECOND = "b"
    private const val THIRD = "c"
    private const val NOWAIT = "nowait"
    private const val STILL = "still"
    private const val HANDLE = "handle"
    private const val FRAME_MS = 16L
    private const val TAP_MS = 80L
    private const val LONG_EXTRA_MS = 300L
    private const val MAX_MS = 3000L
    private const val MAX_NOWAIT_MS = 30000L
    private const val MAX_BACK = 2f
}
