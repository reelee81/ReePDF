package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupBox
import java.io.File

class PdfPageView(val left: Float, val bottom: Float, val right: Float, val top: Float, quarterTurns: Int) {
    val quarterTurns: Int = Math.floorMod(quarterTurns, 4)

    init {
        require(left.isFinite() && bottom.isFinite() && right.isFinite() && top.isFinite()) { "The page box is not finite" }
        require(right > left && top > bottom) { "The page box is empty" }
    }

    val width: Float
        get() = if (quarterTurns % 2 == 0) right - left else top - bottom

    val height: Float
        get() = if (quarterTurns % 2 == 0) top - bottom else right - left

    fun matrix(zoom: Float): FloatArray {
        var a = 1.0
        var b = 0.0
        var c = 0.0
        var d = -1.0
        var e = -left.toDouble()
        var f = top.toDouble()
        var shownWidth = right.toDouble() - left
        var shownHeight = top.toDouble() - bottom
        repeat(quarterTurns) {
            val nextB = -a
            val nextD = -c
            val nextF = shownWidth - e
            a = b
            c = d
            e = f
            b = nextB
            d = nextD
            f = nextF
            val previousWidth = shownWidth
            shownWidth = shownHeight
            shownHeight = previousWidth
        }
        val scale = zoom.toDouble()
        return floatArrayOf(
            (a * scale).toFloat(),
            (b * scale).toFloat(),
            (c * scale).toFloat(),
            (d * scale).toFloat(),
            (e * scale).toFloat(),
            (f * scale).toFloat()
        )
    }

    companion object {
        fun of(box: NupBox, quarterTurns: Int) = PdfPageView(box.x, box.y, box.x + box.width, box.y + box.height, quarterTurns)

        fun read(file: File, pageIndex: Int, quarterTurns: Int): PdfPageView =
            PdfObjectSource.open(file).use { source ->
                require(pageIndex in source.pages.indices) { "Page ${pageIndex + 1} is outside 1..${source.pages.size}" }
                val loaded = PdfObjectSource.Loaded()
                source.loadPage(pageIndex, loaded)
                of(PdfSourcePage(PdfSourceObjects(source), loaded).visibleBox(), quarterTurns)
            }
    }
}
