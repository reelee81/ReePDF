package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerTopBarLayoutTest {
    @Test
    fun theBackArrowFillsFiftySixDpWithTheArrowSixteenDpFromTheEdge() {
        assertDp(56f, ViewerTopBarLayout.BACK)
        assertDp(16f, ViewerTopBarLayout.BACK / 2 - ViewerTopBarLayout.ICON / 2)
    }

    @Test
    fun theTitleStartsTwentyDpAfterTheBackArrow() {
        assertDp(20f, ViewerTopBarLayout.TITLE_START - (ViewerTopBarLayout.BACK / 2 + ViewerTopBarLayout.ICON / 2))
    }

    @Test
    fun theTitleEndsTwentyDpBeforeTheFirstIcon() {
        for ((count, width) in listOf(1 to 392f, 3 to 792f)) {
            assertDp(20f, ViewerTopBarLayout.actionCenter(0, count, width) - ViewerTopBarLayout.ICON / 2 - ViewerTopBarLayout.titleEnd(count, width))
        }
    }

    @Test
    fun iconsKeepTwentyDpBetweenTheirDrawings() {
        for ((count, width) in listOf(2 to 392f, 3 to 792f)) {
            for (index in 0 until count - 1) {
                val gap = ViewerTopBarLayout.actionCenter(index + 1, count, width) - ViewerTopBarLayout.actionCenter(index, count, width) - ViewerTopBarLayout.ICON
                assertDp(20f, gap)
            }
        }
    }

    @Test
    fun theLastIconEndsSixteenDpFromTheBarEnd() {
        for ((count, width) in listOf(1 to 392f, 3 to 792f)) {
            assertDp(16f, width - ViewerTopBarLayout.actionCenter(count - 1, count, width) - ViewerTopBarLayout.ICON / 2)
        }
    }

    @Test
    fun theIconAreasFillTheBarFromTheFirstIconToTheEnd() {
        val width = 488f
        for (index in 0 until 2) {
            assertDp(ViewerTopBarLayout.actionLeft(index + 1, 3, width), ViewerTopBarLayout.actionRight(index, 3, width))
        }
        assertDp(width, ViewerTopBarLayout.actionRight(2, 3, width))
        assertDp(22f, ViewerTopBarLayout.actionCenter(0, 3, width) - ViewerTopBarLayout.actionLeft(0, 3, width))
    }

    @Test
    fun withoutIconsTheTitleEndsSixteenDpFromTheBarEnd() {
        assertDp(376f, ViewerTopBarLayout.titleEnd(0, 392f))
        assertDp(316f, ViewerTopBarLayout.titleWidth(0, 392f))
    }

    @Test
    fun aNarrowBarNeverGivesTheTitleANegativeWidth() {
        assertDp(0f, ViewerTopBarLayout.titleWidth(3, 100f))
    }

    private fun assertDp(expected: Float, actual: Float) {
        assertEquals(expected, actual, 0.0001f)
    }
}
