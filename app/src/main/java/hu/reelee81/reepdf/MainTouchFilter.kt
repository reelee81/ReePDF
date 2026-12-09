package hu.reelee81.reepdf

import android.view.MotionEvent
import hu.reelee81.reepdf.core.MainFingerAction
import hu.reelee81.reepdf.core.MainFingerPass
import hu.reelee81.reepdf.core.MainFingers

internal class MainTouchFilter(
    private val blocked: () -> Boolean,
    private val lifted: () -> Unit,
    private val forward: (MotionEvent) -> Boolean
) {
    private val fingers = MainFingers()
    private val properties = arrayOf(MotionEvent.PointerProperties())
    private val coordinates = arrayOf(MotionEvent.PointerCoords())

    val isDown: Boolean
        get() = fingers.isDown

    fun dispatch(event: MotionEvent): Boolean {
        val step = fingers.step(actionOf(event.actionMasked), event.getPointerId(event.actionIndex), event.pointerCount, blocked)
        if (step.ends) lifted()
        return when (step.pass) {
            MainFingerPass.NOTHING -> true
            MainFingerPass.WHOLE -> forward(event)
            MainFingerPass.OWNER -> {
                val single = ownerOnly(event, step.pointer, motionAction(step.action)) ?: return true
                try {
                    forward(single)
                } finally {
                    single.recycle()
                }
            }
        }
    }

    private fun ownerOnly(event: MotionEvent, pointer: Int, action: Int): MotionEvent? {
        val index = event.findPointerIndex(pointer)
        if (index < 0) return null
        val dx = event.rawX - event.x
        val dy = event.rawY - event.y
        event.getPointerProperties(index, properties[0])
        val history = event.historySize
        sample(event, index, 0, dx, dy)
        val single = MotionEvent.obtain(
            event.downTime, timeOf(event, 0), action, 1, properties, coordinates, event.metaState, event.buttonState,
            event.xPrecision, event.yPrecision, event.deviceId, event.edgeFlags, event.source, event.flags
        )
        for (position in 1..history) {
            sample(event, index, position, dx, dy)
            single.addBatch(timeOf(event, position), coordinates, event.metaState)
        }
        single.offsetLocation(-dx, -dy)
        return single
    }

    private fun sample(event: MotionEvent, index: Int, position: Int, dx: Float, dy: Float) {
        val target = coordinates[0]
        if (position < event.historySize) event.getHistoricalPointerCoords(index, position, target) else event.getPointerCoords(index, target)
        target.x += dx
        target.y += dy
    }

    private fun timeOf(event: MotionEvent, position: Int): Long =
        if (position < event.historySize) event.getHistoricalEventTime(position) else event.eventTime

    private fun actionOf(masked: Int): MainFingerAction = when (masked) {
        MotionEvent.ACTION_DOWN -> MainFingerAction.DOWN
        MotionEvent.ACTION_POINTER_DOWN -> MainFingerAction.POINTER_DOWN
        MotionEvent.ACTION_MOVE -> MainFingerAction.MOVE
        MotionEvent.ACTION_POINTER_UP -> MainFingerAction.POINTER_UP
        MotionEvent.ACTION_UP -> MainFingerAction.UP
        MotionEvent.ACTION_CANCEL -> MainFingerAction.CANCEL
        else -> MainFingerAction.OTHER
    }

    private fun motionAction(action: MainFingerAction): Int = when (action) {
        MainFingerAction.UP -> MotionEvent.ACTION_UP
        MainFingerAction.CANCEL -> MotionEvent.ACTION_CANCEL
        else -> MotionEvent.ACTION_MOVE
    }
}
