package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DialogScrollTest {
    @Test
    fun theThumbIsAsLongAsTheVisibleShareOfTheTrack() {
        assertThumb(expectedStart = 0f, expectedEnd = 300f, scrollThumb(600f, viewport = 600, max = 600, value = 0, thickness = 11f))
        assertThumb(expectedStart = 75f, expectedEnd = 225f, scrollThumb(300f, viewport = 300, max = 300, value = 150, thickness = 11f))
    }

    @Test
    fun theThumbReachesBothEndsOfTheTrack() {
        assertThumb(expectedStart = 0f, expectedEnd = 200f, scrollThumb(400f, viewport = 400, max = 400, value = 0, thickness = 11f))
        assertThumb(expectedStart = 200f, expectedEnd = 400f, scrollThumb(400f, viewport = 400, max = 400, value = 400, thickness = 11f))
    }

    @Test
    fun aLongContentKeepsTheThumbTwiceItsThickness() {
        assertThumb(expectedStart = 0f, expectedEnd = 22f, scrollThumb(500f, viewport = 100, max = 99_900, value = 0, thickness = 11f))
        assertThumb(expectedStart = 478f, expectedEnd = 500f, scrollThumb(500f, viewport = 100, max = 99_900, value = 99_900, thickness = 11f))
    }

    @Test
    fun aValueOutsideTheRangeStaysOnTheTrack() {
        assertThumb(expectedStart = 0f, expectedEnd = 300f, scrollThumb(600f, viewport = 600, max = 600, value = -5, thickness = 8f))
        assertThumb(expectedStart = 300f, expectedEnd = 600f, scrollThumb(600f, viewport = 600, max = 600, value = 650, thickness = 8f))
    }

    @Test
    fun withoutScrollingOrBeforeMeasuringThereIsNoThumb() {
        assertNull(scrollThumb(600f, viewport = 600, max = 0, value = 0, thickness = 11f))
        assertNull(scrollThumb(600f, viewport = 0, max = Int.MAX_VALUE, value = 0, thickness = 11f))
        assertNull(scrollThumb(600f, viewport = 600, max = Int.MAX_VALUE, value = 0, thickness = 11f))
        assertNull(scrollThumb(0f, viewport = 600, max = 300, value = 0, thickness = 11f))
    }

    @Test
    fun theBarThumbRunsLeftToRightLikeTheDialogThumb() {
        assertThumb(expectedStart = 0f, expectedEnd = 150f, barThumb(300f, viewport = 300, max = 300, value = 0, thickness = 11f, rtl = false))
        assertThumb(expectedStart = 150f, expectedEnd = 300f, barThumb(300f, viewport = 300, max = 300, value = 300, thickness = 11f, rtl = false))
    }

    @Test
    fun theBarThumbIsMirroredRightToLeft() {
        assertThumb(expectedStart = 150f, expectedEnd = 300f, barThumb(300f, viewport = 300, max = 300, value = 0, thickness = 11f, rtl = true))
        assertThumb(expectedStart = 225f, expectedEnd = 325f, barThumb(400f, viewport = 200, max = 600, value = 150, thickness = 8f, rtl = true))
        assertThumb(expectedStart = 0f, expectedEnd = 150f, barThumb(300f, viewport = 300, max = 300, value = 300, thickness = 11f, rtl = true))
    }

    @Test
    fun aBarThatDoesNotScrollHasNoThumb() {
        assertNull(barThumb(300f, viewport = 300, max = 0, value = 0, thickness = 11f, rtl = false))
        assertNull(barThumb(300f, viewport = 300, max = Int.MAX_VALUE, value = 0, thickness = 11f, rtl = true))
    }

    private fun assertThumb(expectedStart: Float, expectedEnd: Float, actual: ClosedFloatingPointRange<Float>?) {
        assertEquals(listOf(expectedStart, expectedEnd), actual?.let { listOf(it.start, it.endInclusive) })
    }
}
