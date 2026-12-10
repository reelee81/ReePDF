package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MainListHeightTest {
    @Test
    fun lessRoomThanTheMinimumKeepsTheMinimum() {
        assertHeight(1155, minimum = 1155, listTop = 861, scrolled = 0, panelTop = 1725)
        assertHeight(1071, minimum = 1071, listTop = 799, scrolled = 0, panelTop = 1818)
    }

    @Test
    fun roomOfExactlyTheMinimumKeepsTheMinimum() {
        assertHeight(1071, minimum = 1071, listTop = 799, scrolled = 0, panelTop = 1870)
    }

    @Test
    fun moreRoomThanTheMinimumReachesThePanel() {
        assertHeight(1087, minimum = 1071, listTop = 799, scrolled = 0, panelTop = 1886)
        assertHeight(2000, minimum = 1155, listTop = 861, scrolled = 0, panelTop = 2861)
    }

    @Test
    fun aPanelAboveTheListKeepsTheMinimum() {
        assertHeight(1071, minimum = 1071, listTop = 799, scrolled = 0, panelTop = 546)
        assertHeight(1155, minimum = 1155, listTop = 861, scrolled = 0, panelTop = -40)
    }

    @Test
    fun theScrolledScreenGivesTheSameHeightAsTheUnscrolledOne() {
        for (scrolled in 0..1200) {
            assertHeight(1087, minimum = 1071, listTop = 799 - scrolled, scrolled = scrolled, panelTop = 1886)
            assertHeight(1155, minimum = 1155, listTop = 861 - scrolled, scrolled = scrolled, panelTop = 1725)
        }
    }

    private fun assertHeight(expected: Int, minimum: Int, listTop: Int, scrolled: Int, panelTop: Int) {
        assertEquals(expected, MainListHeight.of(minimum, listTop, scrolled, panelTop))
    }
}
