package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerTooltipPlacementTest {
    private val area = IntRect(44, 112, 1036, 2224)

    private fun place(anchor: IntRect, bubble: IntSize = IntSize(300, 90)) = ViewerTooltipPlacement.place(anchor, bubble, area, GAP)

    @Test
    fun theBubbleSitsCenteredAboveTheAnchor() {
        assertEquals(IntOffset(390, 368), place(IntRect(500, 480, 580, 600)))
    }

    @Test
    fun withoutRoomAboveItGoesBelowTheAnchor() {
        assertEquals(IntOffset(390, 284), place(IntRect(500, 130, 580, 262)))
    }

    @Test
    fun touchingTheTopEdgeStillCountsAsRoomAbove() {
        assertEquals(IntOffset(390, 112), place(IntRect(500, 224, 580, 300)))
        assertEquals(IntOffset(390, 322), place(IntRect(500, 223, 580, 300)))
    }

    @Test
    fun theBubbleStaysInsideTheAreaSideways() {
        assertEquals(IntOffset(44, 368), place(IntRect(0, 480, 60, 600)))
        assertEquals(IntOffset(736, 368), place(IntRect(1000, 480, 1080, 600)))
    }

    @Test
    fun aBubbleWiderThanTheAreaStartsAtItsLeftEdge() {
        assertEquals(IntOffset(44, 368), place(IntRect(500, 480, 580, 600), IntSize(1200, 90)))
    }

    @Test
    fun anOddWidthDifferenceRoundsHalfUpLikeComposeCentering() {
        assertEquals(IntOffset(473, 368), place(IntRect(500, 480, 545, 600), IntSize(100, 90)))
        assertEquals(IntOffset(522, 368), place(IntRect(500, 480, 545, 600), IntSize(2, 90)))
    }

    @Test
    fun aFullWidthScreenKeepsItsOwnSideEdge() {
        assertArea(IntRect(22, 44, 1058, 2356), ViewerTooltipPlacement.area(1080, 2400, 22, 44, null))
    }

    @Test
    fun aDialogPanelLimitsTheAreaToItsEdges() {
        assertArea(IntRect(44, 44, 1036, 2356), ViewerTooltipPlacement.area(1080, 2400, 22, 44, IntRect(44, 900, 1036, 1500)))
    }

    @Test
    fun aNarrowerColumnLimitsTheAreaSideways() {
        assertArea(IntRect(316, 112, 1658, 2224), ViewerTooltipPlacement.inColumn(IntRect(44, 112, 2356, 2224), 316, 1658))
    }

    @Test
    fun theScreenEdgeWinsWhereTheColumnReachesBeyondIt() {
        assertArea(IntRect(44, 112, 1036, 2224), ViewerTooltipPlacement.inColumn(area, 0, 1080))
        assertArea(IntRect(200, 112, 1036, 2224), ViewerTooltipPlacement.inColumn(area, 200, 1200))
    }

    @Test
    fun anEmptyColumnLeavesTheScreenArea() {
        assertArea(area, ViewerTooltipPlacement.inColumn(area, 600, 600))
        assertArea(area, ViewerTooltipPlacement.inColumn(area, 1100, 1300))
    }

    @Test
    fun aBubbleNearTheColumnEdgeStaysInsideTheColumn() {
        val column = ViewerTooltipPlacement.inColumn(IntRect(44, 112, 2356, 2224), 316, 1658)
        assertEquals(IntOffset(316, 368), ViewerTooltipPlacement.place(IntRect(330, 480, 410, 600), IntSize(300, 90), column, GAP))
        assertEquals(IntOffset(1358, 368), ViewerTooltipPlacement.place(IntRect(1600, 480, 1680, 600), IntSize(300, 90), column, GAP))
        assertEquals(IntOffset(316, 368), ViewerTooltipPlacement.place(IntRect(60, 480, 140, 600), IntSize(300, 90), column, GAP))
    }

    @Test
    fun anAnchorIsTheItemItselfByDefault() {
        assertEquals(IntRect(100, 201, 221, 355), ViewerTooltipPlacement.anchor(Offset(100.4f, 200.6f), IntSize(121, 154), null, null))
    }

    @Test
    fun anAnchorCanBeCenteredOnTheIconInsteadOfTheItem() {
        assertEquals(IntRect(17, 0, 138, 154), ViewerTooltipPlacement.anchor(Offset.Zero, IntSize(121, 154), 77.25f, null))
    }

    @Test
    fun anAnchorCanSpanTheWholeBarAroundASmallerItem() {
        assertEquals(IntRect(10, 267, 98, 421), ViewerTooltipPlacement.anchor(Offset(10f, 300f), IntSize(88, 88), null, 154f))
    }

    @Test
    fun aTopBarIconGetsItsBubbleBelowTheWholeBar() {
        val anchor = ViewerTooltipPlacement.anchor(Offset(800f, 33f), IntSize(88, 88), null, 154f)
        assertEquals(IntOffset(694, 176), ViewerTooltipPlacement.place(anchor, IntSize(300, 86), IntRect(44, 44, 1036, 2224), GAP))
    }

    @Test
    fun aBubbleKeptInsideTheVisiblePartGoesBelowOnlyWhereItFitsAndElseStaysAbove() {
        assertEquals(IntOffset(390, 368), placeInside(IntRect(500, 480, 580, 600)))
        assertEquals(IntOffset(390, 422), placeInside(IntRect(500, 320, 580, 400)))
        assertEquals(IntOffset(390, 208), placeInside(IntRect(500, 320, 580, 950)))
        assertEquals(IntOffset(390, 972), ViewerTooltipPlacement.place(IntRect(500, 320, 580, 950), IntSize(300, 90), VISIBLE, GAP))
    }

    @Test
    fun theVisiblePartNarrowsTheAreaAndAnEmptyOneLeavesIt() {
        assertArea(IntRect(44, 300, 1036, 1000), ViewerTooltipPlacement.within(area, IntRect(0, 300, 1080, 1000)))
        assertArea(IntRect(44, 112, 1036, 900), ViewerTooltipPlacement.within(area, IntRect(0, -500, 1080, 900)))
        assertArea(area, ViewerTooltipPlacement.within(area, IntRect(0, 2300, 1080, 2400)))
    }

    private fun placeInside(anchor: IntRect) = ViewerTooltipPlacement.place(anchor, IntSize(300, 90), VISIBLE, GAP, keepsInside = true)

    private fun assertArea(expected: IntRect, actual: IntRect) = assertEquals(expected, actual)

    private companion object {
        const val GAP = 22
        val VISIBLE = IntRect(44, 300, 1036, 1000)
    }
}
