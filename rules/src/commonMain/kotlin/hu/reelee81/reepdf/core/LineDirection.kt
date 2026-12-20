package hu.reelee81.reepdf.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class LineDirection private constructor(val x: Float, val y: Float) {
    val isStraight: Boolean
        get() = x == 0f || y == 0f

    val degrees: Float
        get() = (atan2(y.toDouble(), x.toDouble()) * 180 / PI).toFloat()

    fun ahead(x: Float, y: Float): Float = this.x * x + this.y * y

    fun down(x: Float, y: Float): Float = this.x * y - this.y * x

    fun pointX(ahead: Float, down: Float): Float = x * ahead - y * down

    fun pointY(ahead: Float, down: Float): Float = y * ahead + x * down

    companion object {
        private const val NEARLY_STRAIGHT = 1e-3f
        val RIGHT = LineDirection(1f, 0f)
        private val DOWN = LineDirection(0f, 1f)
        private val LEFT = LineDirection(-1f, 0f)
        private val UP = LineDirection(0f, -1f)

        fun of(x: Float, y: Float): LineDirection {
            val length = hypot(x, y)
            val unitX = x / length
            val unitY = y / length
            return when {
                abs(unitY) < NEARLY_STRAIGHT -> if (unitX > 0f) RIGHT else LEFT
                abs(unitX) < NEARLY_STRAIGHT -> if (unitY > 0f) DOWN else UP
                unitX.isNaN() || unitY.isNaN() -> RIGHT
                else -> LineDirection(unitX, unitY)
            }
        }
    }
}
