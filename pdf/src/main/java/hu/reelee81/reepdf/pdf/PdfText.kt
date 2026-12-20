package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.LineDirection

class PdfTextPoint(val x: Float, val y: Float)

class PdfTextPlace(val point: PdfTextPoint, val middle: PdfTextPoint, val along: PdfTextPoint, val lineHeight: Float, val index: Int)

class PdfTextSpan(val from: PdfTextPoint, val to: PdfTextPoint, val highlight: PdfTextHighlight)

class PdfTextHits(val rectangles: FloatArray, val starts: IntArray, val quads: FloatArray? = null) {
    init {
        require(starts.isNotEmpty() && starts.first() == 0 && starts.last() * RECT_SIZE == rectangles.size) {
            "Hit starts do not match the rectangles"
        }
    }

    val count: Int
        get() = starts.size - 1

    companion object {
        const val RECT_SIZE = 4
        val NONE = PdfTextHits(FloatArray(0), intArrayOf(0))
    }
}

class PdfTextBaselines(val runs: FloatArray, val estimated: Int) {
    init {
        require(runs.size % RUN_SIZE == 0) { "Baseline runs have ${runs.size} values" }
    }

    val count: Int
        get() = runs.size / RUN_SIZE

    companion object {
        const val RUN_SIZE = 8
        val NONE = PdfTextBaselines(FloatArray(0), 0)
    }
}

class PdfTextEnd(
    val point: PdfTextPoint,
    val corner: PdfTextPoint,
    val along: LineDirection,
    val height: Float,
    val isAhead: Boolean,
    val anchor: PdfTextPoint,
    val index: Int
)

class PdfTextHighlight(
    val rectangles: FloatArray,
    val boxes: FloatArray,
    val start: PdfTextEnd?,
    val end: PdfTextEnd?,
    val quads: FloatArray? = null
) {
    companion object {
        val NONE = PdfTextHighlight(FloatArray(0), FloatArray(0), null, null)
    }
}
