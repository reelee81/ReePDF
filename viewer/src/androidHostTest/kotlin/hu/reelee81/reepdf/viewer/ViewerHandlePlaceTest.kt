package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import hu.reelee81.reepdf.core.LineDirection
import hu.reelee81.reepdf.viewer.ViewerSelection.Handle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerHandlePlaceTest {
    @Test
    fun aHandleHangsFromItsCornerOnTheLowerSideOfTheText() {
        assertCenters(RIGHT, behind = Offset(-24f, 24f), ahead = Offset(24f, 24f), under = Offset(0f, DROP))
        assertCenters(DOWN, behind = Offset(-24f, -24f), ahead = Offset(-24f, 24f), under = Offset(-DROP, 0f))
        assertCenters(LEFT, behind = Offset(24f, -24f), ahead = Offset(-24f, -24f), under = Offset(0f, -DROP))
        assertCenters(UP, behind = Offset(24f, 24f), ahead = Offset(24f, -24f), under = Offset(DROP, 0f))
    }

    @Test
    fun theHandlesOfABoxHangAwayFromItsSelectionAndTheDropUnderItsCaret() {
        assertEquals(listOf(ViewerHandleHang.BEHIND, ViewerHandleHang.AHEAD, ViewerHandleHang.UNDER), Handle.entries.map(ViewerHandleHang::of))
        for (kind in Handle.entries) {
            val place = ViewerHandlePlace.under(CORNER - Offset(0f, 20f), CORNER, kind)
            assertEquals(ViewerHandleHang.of(kind), place.hangs)
            assertEquals(place.hangs, place.movedTo(Offset.Zero).hangs)
        }
    }

    @Test
    fun theRoomAHandleNeedsAboveAndBelowFollowsItsDirection() {
        for (hangs in ViewerHandleHang.entries) {
            assertReach(0f, 48f, hangs, RIGHT)
            assertReach(48f, 0f, hangs, LEFT)
        }
        assertReach(48f, 0f, ViewerHandleHang.BEHIND, DOWN)
        assertReach(0f, 48f, ViewerHandleHang.AHEAD, DOWN)
        assertReach(0f, 48f, ViewerHandleHang.BEHIND, UP)
        assertReach(48f, 0f, ViewerHandleHang.AHEAD, UP)
        for (along in listOf(DOWN, UP)) assertReach(19.88f, 19.88f, ViewerHandleHang.UNDER, along)
    }

    @Test
    fun theWindowOfAHandleHoldsAllOfIt() {
        for (text in TurnedText.all()) {
            for (hangs in ViewerHandleHang.entries) {
                val place = ViewerHandlePlace(CORNER, text.along, hangs)
                val window = Rect(ViewerSelectionHandles.windowCorner(place, SIDE), ViewerSelectionHandles.windowSide(text.along, SIDE).let { Size(it, it) })
                val center = ViewerSelectionHandles.center(place, RADIUS)
                val round = if (hangs == ViewerHandleHang.UNDER) 19.8f else RADIUS
                assertTrue("${text.degrees} $hangs", window.inflate(0.01f).let { it.contains(center - Offset(round, round)) && it.contains(center + Offset(round, round)) && it.contains(CORNER) })
                if (text.along.isStraight) assertEquals(SIDE, window.width, 0f)
            }
        }
    }

    @Test
    fun aHandleIsTouchedWhereItHangsAndNotOnTheOtherSideOfTheLine() {
        for (text in TurnedText.all()) {
            for (hangs in ViewerHandleHang.entries) {
                val place = ViewerHandlePlace(CORNER, text.along, hangs)
                assertTrue(touched(ViewerSelectionHandles.center(place, RADIUS), place))
                assertTrue(touched(place.at(if (hangs == ViewerHandleHang.BEHIND) -30f else if (hangs == ViewerHandleHang.AHEAD) 30f else 0f, 70f), place))
                assertFalse("${text.degrees} $hangs", touched(place.at(0f, -30f), place))
            }
        }
    }

    @Test
    fun theMagnifierRisesOnlyWhenTheFingerIsAboveTheLine() {
        assertLift(0f, ViewerHandleHang.AHEAD, RIGHT)
        assertLift(24f + 15f, ViewerHandleHang.AHEAD, LEFT)
        assertLift(24f, ViewerHandleHang.BEHIND, DOWN)
        assertLift(0f, ViewerHandleHang.AHEAD, DOWN)
        assertLift(0f, ViewerHandleHang.BEHIND, UP)
        assertLift(24f, ViewerHandleHang.AHEAD, UP)
        assertLift(0f, ViewerHandleHang.UNDER, DOWN)
        assertLift(DROP + 15f, ViewerHandleHang.UNDER, LEFT)
    }

    @Test
    fun theDirectionOfACaretLineIsThatOfItsText() {
        for (text in TurnedText.all()) {
            val place = ViewerHandlePlace(CORNER, text.along, ViewerHandleHang.UNDER)
            val found = ViewerHandlePlace.under(place.at(0f, -31.7f), CORNER, Handle.CARET)
            assertEquals(CORNER, found.corner)
            assertEquals(text.along.x, found.along.x, if (text.along.isStraight) 0f else 1e-4f)
            assertEquals(text.along.y, found.along.y, if (text.along.isStraight) 0f else 1e-4f)
        }
    }

    private fun assertCenters(along: LineDirection, behind: Offset, ahead: Offset, under: Offset) {
        for ((hangs, wanted) in listOf(ViewerHandleHang.BEHIND to behind, ViewerHandleHang.AHEAD to ahead, ViewerHandleHang.UNDER to under)) {
            val center = ViewerSelectionHandles.center(ViewerHandlePlace(CORNER, along, hangs), RADIUS) - CORNER
            assertEquals("$hangs", wanted.x, center.x, 0.01f)
            assertEquals("$hangs", wanted.y, center.y, 0.01f)
        }
    }

    private fun assertReach(above: Float, below: Float, hangs: ViewerHandleHang, along: LineDirection) {
        val reach = ViewerSelectionHandles.reach(along, hangs, RADIUS)
        assertEquals(above, reach.above, 0.01f)
        assertEquals(below, reach.below, 0.01f)
    }

    private fun assertLift(expected: Float, hangs: ViewerHandleHang, along: LineDirection) {
        val place = ViewerHandlePlace(CORNER, along, hangs)
        assertEquals(expected, ViewerSelectionHandles.lift(place, ViewerHandleGrab(Handle.END, place, 30f).line(), RADIUS), 0.01f)
    }

    private fun touched(position: Offset, place: ViewerHandlePlace): Boolean =
        ViewerSelectionHandles.nearest(position, RADIUS, 24f, SIDE) { if (it == Handle.START) place else null } == Handle.START

    private companion object {
        const val RADIUS = 24f
        const val SIDE = 80f
        const val DROP = 28.12f
        val CORNER = Offset(512.5f, 731.25f)
        val RIGHT = LineDirection.RIGHT
        val DOWN = LineDirection.of(0f, 1f)
        val LEFT = LineDirection.of(-1f, 0f)
        val UP = LineDirection.of(0f, -1f)
    }
}
