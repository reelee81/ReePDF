package hu.reelee81.reepdf.viewer

import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerBarRowTest {
    @Test
    fun neighborCellsMeetWithoutAGapOrAnOverlap() {
        val honor = Density(2.55f)
        val cells = (0 until 7).map { index -> with(honor) { barPixels(100.3f + 44f * index, 44f) } }
        for (index in 0 until cells.lastIndex) {
            assertEquals(cells[index + 1].x, cells[index].x + cells[index].width)
        }
    }

    @Test
    fun theLastCellEndsExactlyAtTheBarEnd() {
        val width = 1080f / 2.75f
        val last = with(Density(2.75f)) { barPixels(width - 50f, 50f) }
        assertEquals(1080, last.x + last.width)
    }

    @Test
    fun aCellStartsAtItsRoundedLeftEdge() {
        assertPixels(BarPixels(943, 137), with(Density(2.75f)) { barPixels(342.9f, 50f) })
    }

    @Test
    fun aNegativeWidthGivesAnEmptyCell() {
        assertPixels(BarPixels(51, 0), with(Density(2.55f)) { barPixels(20f, -5f) })
    }

    private fun assertPixels(expected: BarPixels, actual: BarPixels) {
        assertEquals(expected, actual)
    }
}
