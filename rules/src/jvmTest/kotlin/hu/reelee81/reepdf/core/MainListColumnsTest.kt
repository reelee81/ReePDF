package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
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

    private fun assertColumns(expected: Int, innerWidthDp: Float) {
        assertEquals(expected, MainListColumns.count(innerWidthDp))
    }
}
