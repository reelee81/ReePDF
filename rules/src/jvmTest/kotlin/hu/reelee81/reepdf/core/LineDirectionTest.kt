package hu.reelee81.reepdf.core

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LineDirectionTest {
    @Test
    fun aLevelLineMeasuresThePageItself() {
        val level = LineDirection.of(7f, 0f)

        assertLevel(level)
        assertPlaces(level, ahead = X, down = Y)
        assertEquals(0f, level.degrees, 0f)
        assertTrue(level.isStraight)
    }

    @Test
    fun theTurnedDirectionsHangTheirLowerSideWithTheText() {
        assertPlaces(LineDirection.of(0f, 3f), ahead = Y, down = -X)
        assertPlaces(LineDirection.of(-2f, 0f), ahead = -X, down = -Y)
        assertPlaces(LineDirection.of(0f, -0.5f), ahead = -Y, down = X)
        assertEquals(listOf(90f, 180f, -90f), listOf(LineDirection.of(0f, 3f), LineDirection.of(-2f, 0f), LineDirection.of(0f, -0.5f)).map { it.degrees })
    }

    @Test
    fun aHardlyTiltedLineIsStraightAndAnyOtherKeepsItsAngle() {
        assertLevel(at(0.05))
        assertLevel(at(-0.05))
        for (quarter in listOf(90.0, 180.0, 270.0)) {
            assertTrue(at(quarter + 0.05).isStraight)
            assertEquals(at(quarter).degrees, at(quarter - 0.05).degrees, 0f)
            assertFalse(at(quarter + 0.07).isStraight)
        }
        assertFalse(at(0.07).isStraight)
        assertEquals(30f, at(30.0).degrees, 1e-4f)
        assertEquals(-135f, at(225.0).degrees, 1e-4f)
    }

    @Test
    fun aPlaceOnATiltedLineIsFoundAgain() {
        for (degrees in listOf(30.0, 110.0, 200.0, 300.0)) {
            val line = at(degrees)
            val ahead = line.ahead(X, Y)
            val down = line.down(X, Y)
            assertEquals(X, line.pointX(ahead, down), 1e-4f)
            assertEquals(Y, line.pointY(ahead, down), 1e-4f)
        }
    }

    @Test
    fun withoutADirectionTheLineIsLevel() {
        assertLevel(LineDirection.of(0f, 0f))
        assertLevel(LineDirection.of(Float.NaN, 1f))
    }

    private fun at(degrees: Double): LineDirection =
        LineDirection.of((5 * cos(Math.toRadians(degrees))).toFloat(), (5 * sin(Math.toRadians(degrees))).toFloat())

    private fun assertLevel(line: LineDirection) = assertSame(LineDirection.RIGHT, line)

    private fun assertPlaces(line: LineDirection, ahead: Float, down: Float) {
        assertEquals(listOf(ahead, down), listOf(line.ahead(X, Y), line.down(X, Y)))
        assertEquals(listOf(X, Y), listOf(line.pointX(ahead, down), line.pointY(ahead, down)))
    }

    private companion object {
        const val X = 12.3f
        const val Y = 45.6f
    }
}
