package hu.reelee81.reepdf.viewer

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import hu.reelee81.reepdf.core.MainField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerTooltipStateTest {
    private val anchor = IntRect(0, 0, 10, 10)

    @Test
    fun liftingAFingerWithoutABubbleCountsNothing() {
        val tooltip = ViewerTooltipState()
        tooltip.release()
        assertNull(tooltip.current)
        assertEquals(0, tooltip.releases)
    }

    @Test
    fun everyLiftWhileShownRestartsTheHideTimer() {
        val tooltip = ViewerTooltipState()
        tooltip.show("Pen", anchor)
        assertEquals("Pen", tooltip.current?.text)
        assertEquals(0, tooltip.releases)
        tooltip.release()
        tooltip.release()
        assertEquals(2, tooltip.releases)
    }

    @Test
    fun aNewBubbleReplacesTheOldOneAndWaitsForItsOwnLift() {
        val tooltip = ViewerTooltipState()
        tooltip.show("Pen", anchor)
        tooltip.release()
        tooltip.show("Eraser", anchor)
        assertEquals("Eraser", tooltip.current?.text)
        assertEquals(0, tooltip.releases)
    }

    @Test
    fun aBubbleShownByCodeStartsItsHideTimerOverItsTargetInsideTheVisiblePart() {
        val tooltip = ViewerTooltipState()
        tooltip.host = FakeCoordinates(IntSize(1080, 2000), top = 100f)
        tooltip.announce("Not allowed in file names: /", FakeCoordinates(IntSize(992, 138), top = 900f), null, IntRect(0, 91, 1080, 1200), MainField.NAME)
        val tip = tooltip.current
        assertEquals("Not allowed in file names: /", tip?.text)
        assertEquals(IntRect(0, 800, 992, 938), tip?.anchor)
        assertEquals(IntRect(0, -9, 1080, 1100), tip?.bounds)
        assertEquals(1, tooltip.releases)
        assertTrue(tooltip.showing(MainField.NAME))
        assertFalse(tooltip.showing(MainField.ROWS))
    }

    @Test
    fun aDetachedTargetGetsNoBubble() {
        val tooltip = ViewerTooltipState()
        tooltip.host = FakeCoordinates()
        tooltip.announce("Not allowed in file names: /", FakeCoordinates().apply { isAttached = false }, null, null, MainField.NAME)
        assertNull(tooltip.current)
    }

    @Test
    fun theOwnerCountsAsShowingUntilItsBubbleHasFadedOut() {
        val tooltip = ViewerTooltipState()
        tooltip.host = FakeCoordinates()
        tooltip.announce("Not allowed in file names: /", FakeCoordinates(), null, null, MainField.NAME)
        val tip = tooltip.current!!
        tooltip.appeared(tip)
        tooltip.dismiss()
        val fading = tooltip.showing(MainField.NAME)
        tooltip.faded(tip)
        assertEquals(listOf(true, false), listOf(fading, tooltip.showing(MainField.NAME)))
    }

    @Test
    fun announcedBubblesTakeTurnsBetweenTheTwoAnnouncersSoTheSameTextIsReadAgain() {
        val tooltip = ViewerTooltipState()
        tooltip.host = FakeCoordinates()
        tooltip.announce("Not allowed in file names: /", FakeCoordinates(), null, null, MainField.NAME)
        val first = tooltip.announcers()
        tooltip.announce("Not allowed in file names: :", FakeCoordinates().apply { isAttached = false }, null, null, MainField.NAME)
        tooltip.announce("Not allowed in file names: /", FakeCoordinates(), null, null, MainField.NAME)
        val second = tooltip.announcers()
        tooltip.announce("Not allowed in file names: ?", FakeCoordinates(), null, null, MainField.NAME)
        assertEquals(
            listOf(listOf("Not allowed in file names: /", ""), listOf("", "Not allowed in file names: /"), listOf("Not allowed in file names: ?", "")),
            listOf(first, second, tooltip.announcers())
        )
    }

    @Test
    fun theAnnouncersFallSilentWhenTheBubbleGoesAndNeverReadALongPress() {
        val tooltip = ViewerTooltipState()
        tooltip.host = FakeCoordinates()
        tooltip.announce("Not allowed in file names: /", FakeCoordinates(), null, null, MainField.NAME)
        tooltip.dismiss()
        val dismissed = tooltip.announcers()
        tooltip.announce("Not allowed in file names: /", FakeCoordinates(), null, null, MainField.NAME)
        tooltip.show("Pen", anchor)
        assertEquals(listOf(listOf("", ""), listOf("", "")), listOf(dismissed, tooltip.announcers()))
    }

    @Test
    fun aBubbleOfALongPressHasNoOwner() {
        val tooltip = ViewerTooltipState()
        tooltip.show("Pen", anchor)
        assertNull(tooltip.current?.owner)
        assertFalse(tooltip.showing(MainField.NAME))
    }

    @Test
    fun aDismissedBubbleIgnoresLaterLifts() {
        val tooltip = ViewerTooltipState()
        tooltip.show("Pen", anchor)
        tooltip.dismiss()
        tooltip.release()
        assertNull(tooltip.current)
        assertEquals(0, tooltip.releases)
    }

    private fun ViewerTooltipState.announcers(): List<String> = listOf(announced(0), announced(1))
}
