package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import hu.reelee81.reepdf.core.LineDirection

internal class PdfTextAnchor(val point: Point, val index: Int)

internal class PdfTextStrip(private val text: Quad, private val box: Quad, private val along: LineDirection) {
    fun edge(isAhead: Boolean, anchor: PdfTextAnchor, left: Float, top: Float): PdfTextEnd {
        val letters = Frame(text, left, top)
        val shown = Frame(box, left, top)
        return PdfTextEnd(
            point = letters.at(letters.edge(isAhead), (letters.high + letters.low) / 2),
            corner = shown.at(shown.edge(isAhead), shown.low),
            along = along,
            height = shown.low - shown.high,
            isAhead = isAhead,
            anchor = PdfTextPoint(anchor.point.x - left, anchor.point.y - top),
            index = anchor.index
        )
    }

    private fun corners(left: Float, top: Float): List<PdfTextPoint> = with(Frame(box, left, top)) {
        listOf(at(start, high), at(end, high), at(end, low), at(start, low))
    }

    private inner class Frame(quad: Quad, left: Float, top: Float) {
        private val xs = floatArrayOf(quad.ul_x - left, quad.ur_x - left, quad.ll_x - left, quad.lr_x - left)
        private val ys = floatArrayOf(quad.ul_y - top, quad.ur_y - top, quad.ll_y - top, quad.lr_y - top)
        val start = xs.indices.minOf { along.ahead(xs[it], ys[it]) }
        val end = xs.indices.maxOf { along.ahead(xs[it], ys[it]) }
        val high = xs.indices.minOf { along.down(xs[it], ys[it]) }
        val low = xs.indices.maxOf { along.down(xs[it], ys[it]) }

        fun edge(isAhead: Boolean): Float = if (isAhead) end else start

        fun at(ahead: Float, down: Float) = PdfTextPoint(along.pointX(ahead, down), along.pointY(ahead, down))
    }

    companion object {
        const val QUAD_SIZE = 8

        fun rectangles(strips: List<PdfTextStrip>, left: Float, top: Float): FloatArray {
            val rectangles = FloatArray(strips.size * PdfTextHits.RECT_SIZE)
            strips.forEachIndexed { index, strip -> PdfTextQuads.put(rectangles, index, strip.box, left, top) }
            return rectangles
        }

        fun quads(strips: List<PdfTextStrip>, left: Float, top: Float): FloatArray? {
            if (strips.all { it.along.isStraight }) return null
            val quads = FloatArray(strips.size * QUAD_SIZE)
            strips.forEachIndexed { index, strip ->
                strip.corners(left, top).forEachIndexed { corner, point ->
                    quads[index * QUAD_SIZE + corner * 2] = point.x
                    quads[index * QUAD_SIZE + corner * 2 + 1] = point.y
                }
            }
            return quads
        }
    }
}
