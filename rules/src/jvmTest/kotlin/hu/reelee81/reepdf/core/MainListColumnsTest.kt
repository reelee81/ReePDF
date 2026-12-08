package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainListColumnsTest {
    @Test
    fun theColumnPitchIsHalfTheListOfTheWidestPhoneColumn() {
        assertEquals(230f, MainListColumns.PITCH_DP, 0f)
    }

    @Test
    fun everyAndroidListHasTwoColumns() {
        assertColumns(2, innerWidthDp = 0f)
        assertColumns(2, innerWidthDp = 296f)
        assertColumns(2, innerWidthDp = 460f)
    }

    @Test
    fun aWiderListGetsAsManyColumnsAsTheWidestPhoneColumnPitchAllows() {
        assertColumns(2, innerWidthDp = 689.9f)
        assertColumns(3, innerWidthDp = 690f)
        assertColumns(3, innerWidthDp = 919f)
        assertColumns(4, innerWidthDp = 920f)
        assertColumns(8, innerWidthDp = 1900f)
    }

    @Test
    fun theWidthsSplitLikeTheOldGridAndGiveTheSparePixelsToTheLaterColumns() {
        assertWidths(listOf(457, 457), total = 914, columns = 2)
        assertWidths(listOf(457, 458), total = 915, columns = 2)
        assertWidths(listOf(676, 677), total = 1353, columns = 2)
        assertWidths(listOf(3, 3, 4), total = 10, columns = 3)
        assertWidths(listOf(4, 3, 4), total = 11, columns = 3)
        assertWidths(listOf(14, 14, 15, 14, 14, 14, 15), total = 100, columns = 7)
    }

    @Test
    fun theWidthsAlwaysFillTheWholeListAndDifferByAtMostOnePixel() {
        for (columns in 1..9) {
            for (total in 0..400) {
                val widths = MainListColumns.widths(total, columns)
                assertEquals(total, widths.sum())
                assertTrue(widths.max() - widths.min() <= 1)
            }
        }
    }

    private fun assertColumns(expected: Int, innerWidthDp: Float) {
        assertEquals(expected, MainListColumns.count(innerWidthDp))
    }

    private fun assertWidths(expected: List<Int>, total: Int, columns: Int) {
        assertEquals(expected, MainListColumns.widths(total, columns))
    }
}
