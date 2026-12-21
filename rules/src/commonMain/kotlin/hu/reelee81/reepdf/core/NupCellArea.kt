package hu.reelee81.reepdf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class NupArea(val left: Double, val bottom: Double, val right: Double, val top: Double) {
    fun intersects(left: Double, bottom: Double, right: Double, top: Double): Boolean =
        left < this.right && right > this.left && bottom < this.top && top > this.bottom

    fun within(slot: NupBox): NupArea? = NupArea(
        max(left, slot.x.toDouble()),
        max(bottom, slot.y.toDouble()),
        min(right, slot.x.toDouble() + slot.width),
        min(top, slot.y.toDouble() + slot.height)
    ).takeIf { it.right > it.left && it.top > it.bottom }
}

object NupCellArea {
    private const val ROUNDING = 0.002

    fun of(visible: NupBox, matrix: DoubleArray, slot: NupBox): NupArea? = mapped(visible, matrix)?.within(slot)

    fun kept(area: NupArea, matrix: DoubleArray, crop: NupBox, page: NupBox): NupArea {
        val cut = mapped(crop, matrix) ?: return area
        val whole = mapped(page, matrix) ?: return area
        return NupArea(
            side(area.left, cut.left, whole.left),
            side(area.bottom, cut.bottom, whole.bottom),
            side(area.right, cut.right, whole.right),
            side(area.top, cut.top, whole.top)
        )
    }

    private fun side(shown: Double, cropEdge: Double, pageEdge: Double): Double =
        if (abs(shown - cropEdge) <= ROUNDING && abs(pageEdge - cropEdge) > ROUNDING) pageEdge else shown

    fun mapped(box: NupBox, matrix: DoubleArray): NupArea? {
        if (matrix.size != 6 || matrix.any { !it.isFinite() }) return null
        val xs = doubleArrayOf(box.x.toDouble(), box.x.toDouble() + box.width)
        val ys = doubleArrayOf(box.y.toDouble(), box.y.toDouble() + box.height)
        var left = Double.POSITIVE_INFINITY
        var bottom = Double.POSITIVE_INFINITY
        var right = Double.NEGATIVE_INFINITY
        var top = Double.NEGATIVE_INFINITY
        for (x in xs) {
            for (y in ys) {
                val px = matrix[0] * x + matrix[2] * y + matrix[4]
                val py = matrix[1] * x + matrix[3] * y + matrix[5]
                left = min(left, px)
                bottom = min(bottom, py)
                right = max(right, px)
                top = max(top, py)
            }
        }
        return if (right > left && top > bottom) NupArea(left, bottom, right, top) else null
    }
}
