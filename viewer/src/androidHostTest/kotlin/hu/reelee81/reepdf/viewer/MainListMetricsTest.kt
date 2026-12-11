package hu.reelee81.reepdf.viewer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class MainListMetricsTest {
    @Test
    fun theSizesAreTheirDpRoundedToWholePixelsLikeCompose() {
        assertSizes(listOf(66, 72, 77, 6, 28, 39, 55), metrics(POCO_DENSITY))
        assertSizes(listOf(61, 66, 71, 5, 26, 36, 51), metrics(HONOR_DENSITY))
        assertSizes(listOf(65, 70, 75, 5, 27, 38, 54), metrics(DENSITY_430_DPI))
    }

    @Test
    fun theCellTextIsElevenDpWhateverTheFontScale() {
        assertTextPx(30.25f, Density(POCO_DENSITY))
        assertTextPx(28.05f, Density(HONOR_DENSITY))
        assertTextPx(38.5f, Density(DENSITY_560_DPI))
        assertTextPx(30.25f, Density(POCO_DENSITY, LARGE_FONT_SCALE))
    }

    @Test
    fun theScrollerIsEighteenByTwentySevenDpFourFromTheTopAndSevenFromTheRight() {
        assertScroller(margin = 11, side = 19, width = 50, height = 74, metrics(POCO_DENSITY))
        assertScroller(margin = 10, side = 18, width = 46, height = 69, metrics(HONOR_DENSITY))
    }

    @Test
    fun theScrollerThumbKeepsItsSizeOnALongTrack() {
        assertThumb(50, 74, metrics(POCO_DENSITY))
        assertThumb(46, 69, metrics(HONOR_DENSITY))
        assertThumb(48, 73, metrics(DENSITY_430_DPI))
    }

    @Test
    fun theRendererAndTheCellShareOneImageBox() {
        assertBox(IntSize(308, 435), POCO_DENSITY)
        assertBox(IntSize(286, 403), HONOR_DENSITY)
        assertBox(IntSize(301, 425), DENSITY_430_DPI)
    }

    private fun metrics(density: Float) = MainListMetrics(Density(density))

    private fun assertSizes(expected: List<Int>, metrics: MainListMetrics) = assertEquals(
        expected,
        listOf(metrics.icon, metrics.smallButton, metrics.largeButton, metrics.gap, metrics.bottom, metrics.side, metrics.maxDragStep)
    )

    private fun assertTextPx(px: Float, density: Density) {
        val style = MainListMetrics(density).text(Color.Black, FontFamily.Default)
        assertEquals(px, with(density) { style.fontSize.toPx() }, PX_TOLERANCE)
    }

    private fun assertScroller(margin: Int, side: Int, width: Int, height: Int, metrics: MainListMetrics) {
        assertEquals(
            listOf(margin, side, width, height),
            listOf(metrics.scrollerMargin, metrics.scrollerSide, metrics.scrollerWidth, metrics.scrollerHeight)
        )
    }

    private fun assertThumb(width: Int, height: Int, metrics: MainListMetrics) {
        assertEquals(width to height, MainListGeometry.thumbSize(metrics.track(LIST_HEIGHT)))
    }

    private fun assertBox(expected: IntSize, density: Float) {
        val metrics = metrics(density)
        assertEquals(expected, mainThumbnailBox(Density(density)))
        assertEquals(expected, IntSize(metrics.thumbWidth, metrics.thumbHeight))
    }

    private companion object {
        const val POCO_DENSITY = 2.75f
        const val HONOR_DENSITY = 2.55f
        const val DENSITY_430_DPI = 2.6875f
        const val DENSITY_560_DPI = 3.5f
        const val LARGE_FONT_SCALE = 1.3f
        const val PX_TOLERANCE = 0.001f
        const val LIST_HEIGHT = 1155
    }
}
