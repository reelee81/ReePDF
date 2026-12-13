package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MainFieldRevealTest {
    @Test
    fun aFieldInTheVisiblePartStaysWhereItIs() {
        assertScroll(0, top = 100, bottom = 148, visible = 300)
        assertScroll(0, top = 0, bottom = 48, visible = 300)
        assertScroll(0, top = 252, bottom = 300, visible = 300)
    }

    @Test
    fun aFieldReachingBelowScrollsUntilItsBottomShows() {
        assertScroll(20, top = 272, bottom = 320, visible = 300)
        assertScroll(98, top = 350, bottom = 398, visible = 300)
        assertScroll(548, top = 800, bottom = 848, visible = 300)
    }

    @Test
    fun aFieldReachingAboveScrollsBackUntilItsTopShows() {
        assertScroll(-20, top = -20, bottom = 28, visible = 300)
        assertScroll(-400, top = -400, bottom = -352, visible = 300)
    }

    @Test
    fun aFieldTallerThanTheVisiblePartScrollsOnlyUntilItFillsIt() {
        assertScroll(0, top = -5, bottom = 43, visible = 30)
        assertScroll(10, top = 10, bottom = 58, visible = 30)
        assertScroll(-12, top = -30, bottom = 18, visible = 30)
    }

    @Test
    fun aSecondScrollChangesNothing() {
        for (top in -500..500) {
            val first = MainFieldReveal.scroll(top, top + 48, 300)
            assertScroll(0, top = top - first, bottom = top + 48 - first, visible = 300)
        }
    }

    @Test
    fun thePositionIsTheStartUntilTheFieldNeedsAnother() {
        assertEquals(0, MainFieldReveal.position(0, 479, 589, 1721))
        assertEquals(54, MainFieldReveal.position(0, 479, 589, 535))
        assertEquals(54, MainFieldReveal.position(54, 479, 589, 535))
        assertEquals(200, MainFieldReveal.position(200, 479, 589, 535))
        assertEquals(479, MainFieldReveal.position(600, 479, 589, 535))
    }

    @Test
    fun onlyTheOwnScrollCountsBack() {
        val auto = MainAutoScroll(from = 30, to = 54)
        assertEquals(30, auto.before(54, 291))
        assertEquals(80, auto.before(80, 291))
        assertEquals(0, auto.before(0, 291))
    }

    @Test
    fun theOwnScrollCountsBackAlsoWhenTheNewSizeCutItShort() {
        val auto = MainAutoScroll(from = 0, to = 54)
        assertEquals(0, auto.before(20, 20))
        assertEquals(0, auto.before(0, 0))
        assertEquals(291, MainAutoScroll(from = 0, to = 54).before(291, 291))
    }

    private fun assertScroll(expected: Int, top: Int, bottom: Int, visible: Int) {
        assertEquals(expected, MainFieldReveal.scroll(top, bottom, visible))
    }
}
