package hu.reelee81.reepdf.viewer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Test

class MainListMetricsTest {
    @Test
    fun theIconsTakeTheRoundedSizeOfTheOldVectorDrawables() {
        assertIcon(66, 66f / 44f, metrics(POCO_DENSITY))
        assertIcon(61, 61f / 41f, metrics(HONOR_DENSITY))
        assertIcon(65, 65f / 43f, metrics(DENSITY_430_DPI))
    }

    @Test
    fun theTextTakesTheWholePixelSizeOfTheOldTextView() {
        assertEquals(30, metrics(POCO_DENSITY).textSize)
        assertEquals(28, metrics(HONOR_DENSITY).textSize)
        assertEquals(39, metrics(DENSITY_560_DPI).textSize)
    }

    @Test
    fun theCellTextIsDrawnAtTheWholePixelSizeWhateverTheFontScale() {
        assertTextPx(30f, Density(POCO_DENSITY))
        assertTextPx(28f, Density(HONOR_DENSITY))
        assertTextPx(39f, Density(DENSITY_560_DPI))
        assertTextPx(30f, Density(POCO_DENSITY, LARGE_FONT_SCALE))
    }

    @Test
    fun theScrollerKeepsTheOldTruncatedMarginsAndWidth() {
        assertScroller(margin = 11, side = 19, width = 49, metrics(POCO_DENSITY))
        assertScroller(margin = 10, side = 17, width = 45, metrics(HONOR_DENSITY))
    }

    @Test
    fun theScrollerThumbIsAsLargeAsTheOldOne() {
        assertThumb(49, 74, metrics(POCO_DENSITY))
        assertThumb(45, 67, metrics(HONOR_DENSITY))
        assertThumb(48, 73, metrics(DENSITY_430_DPI))
    }

    private fun metrics(density: Float) = MainListMetrics(Density(density))

    private fun assertIcon(size: Int, aspect: Float, metrics: MainListMetrics) {
        assertEquals(size, metrics.icon)
        assertEquals(aspect, metrics.scrollerAspect, 0f)
    }

    private fun assertTextPx(px: Float, density: Density) {
        val style = MainListMetrics(density).text(Color.Black, FontFamily.Default)
        assertEquals(px, with(density) { style.fontSize.toPx() }, PX_TOLERANCE)
    }

    private fun assertScroller(margin: Int, side: Int, width: Int, metrics: MainListMetrics) {
        assertEquals(listOf(margin, side, width), listOf(metrics.scrollerMargin, metrics.scrollerSide, metrics.scrollerWidth))
    }

    private fun assertThumb(width: Int, height: Int, metrics: MainListMetrics) {
        assertEquals(width to height, MainListGeometry.thumbSize(metrics.track(LIST_HEIGHT), metrics.scrollerAspect))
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
