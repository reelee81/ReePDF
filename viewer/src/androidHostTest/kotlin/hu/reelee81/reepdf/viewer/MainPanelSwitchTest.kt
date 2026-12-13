package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class MainPanelSwitchTest {
    @Test
    fun theSwitchKeepsItsDpSizes() {
        val two = MainSwitchGeometry(POCO, last = 1)
        val three = MainSwitchGeometry(POCO, last = 2)
        assertLengths(
            listOf(210.83f, 54.08f, 119.63f, 113.67f, 179.67f, 46.75f, 38.5f, 264.92f, 233.75f, 173.71f),
            listOf(
                two.width,
                two.range,
                two.thumbCenterX(0f),
                two.pillLeft,
                two.pillRight,
                two.pillTop,
                two.pillHeight,
                three.width,
                three.pillRight,
                three.markX()
            )
        )
    }

    @Test
    fun theProbeReadsTheThumbAndTheTrackOfTheSwitch() {
        val off = mainSwitchParts(POCO, last = 1, position = 0)
        val on = mainSwitchParts(POCO, last = 1, position = 1)
        assertLengths(
            listOf(82.5f, 28.88f, 156.75f, 103.13f, 136.58f, 210.83f, 82.5f, 210.83f),
            listOf(off.thumb.left, off.thumb.top, off.thumb.right, off.thumb.bottom, on.thumb.left, on.thumb.right, on.track.left, on.track.right)
        )
    }

    @Test
    fun theTwoStateSwitchDecidesLikeSwitchCompat() {
        val switch = MainSwitchGeometry(POCO, last = 1)
        assertEquals(
            listOf(1, 0, 0, 1, 1, 0),
            listOf(
                switch.released(0.6f, 0f, MIN_FLING),
                switch.released(0.4f, 0f, MIN_FLING),
                switch.released(0.9f, -200f, MIN_FLING),
                switch.released(0.1f, 200f, MIN_FLING),
                if (switch.clicks(Offset(-5f, 10f), Offset(120f, 66f), SLOP, left = false)) 1 else 0,
                if (switch.clicks(Offset(250f, 10f), Offset(120f, 66f), SLOP, left = false)) 1 else 0
            )
        )
        assertLengths(listOf(1f, 0.5f, 0f), listOf(switch.stepped(0.9f, 27f), switch.stepped(0.4f, 5.4f), switch.stepped(0.1f, -54f)))
    }

    @Test
    fun theThreeStateSwitchDecidesLikeTheOldTriStateSwitch() {
        val switch = MainSwitchGeometry(POCO, last = 2)
        assertEquals(
            listOf(2, 1, 0, 0, 1),
            listOf(
                switch.released(1.6f, 900f, MIN_FLING),
                switch.released(1.4f, 0f, MIN_FLING),
                switch.released(0.4f, 900f, MIN_FLING),
                if (switch.clicks(Offset(150f, 66f), Offset(120f, 66f), SLOP, left = false)) 1 else 0,
                if (switch.clicks(Offset(130f, 5f), Offset(120f, 66f), SLOP, left = false)) 1 else 0
            )
        )
        assertLengths(listOf(1f, 2f, 0f), listOf(switch.detented(0.5f, 30f), switch.detented(1f, 54f), switch.detented(0f, -54f)))
    }

    @Test
    fun theThumbIsHitAroundItsDrawing() {
        val two = MainSwitchGeometry(POCO, last = 1)
        val three = MainSwitchGeometry(POCO, last = 2)
        assertEquals(
            "101010",
            listOf(
                two.hitsThumb(Offset(80f, 66f), 0f, SLOP),
                two.hitsThumb(Offset(55f, 66f), 0f, SLOP),
                two.hitsThumb(Offset(200f, 66f), 1f, SLOP),
                two.hitsThumb(Offset(120f, 130f), 0f, SLOP),
                three.hitsThumb(Offset(200f, 30f), 1f, SLOP),
                three.hitsThumb(Offset(100f, 66f), 2f, SLOP)
            ).joinToString("") { if (it) "1" else "0" }
        )
    }

    @Test
    fun aVerticalMoveOnTheThumbIsLeftToThePage() {
        for (last in 1..2) {
            val switch = MainSwitchGeometry(POCO, last)
            assertEquals(
                "110000",
                listOf(
                    switch.startsDrag(SLOP + 1f, 0f, SLOP),
                    switch.startsDrag(-SLOP - 1f, SLOP, SLOP),
                    switch.startsDrag(SLOP, 0f, SLOP),
                    switch.startsDrag(0f, SLOP + 1f, SLOP),
                    switch.startsDrag(0f, -SLOP - 1f, SLOP),
                    switch.startsDrag(SLOP + 1f, SLOP + 1f, SLOP)
                ).joinToString("") { if (it) "1" else "0" }
            )
        }
    }

    @Test
    fun aTapThatLeftTheTwoStateSwitchDoesNotToggle() {
        val two = MainSwitchGeometry(POCO, last = 1)
        val three = MainSwitchGeometry(POCO, last = 2)
        val down = Offset(120f, 66f)
        assertEquals(
            "1010011",
            listOf(
                two.leaves(Offset(100f, 160f), SLOP),
                two.leaves(Offset(100f, 150f), SLOP),
                two.leaves(Offset(240f, 66f), SLOP),
                two.leaves(Offset(-20f, 66f), SLOP),
                two.clicks(down, down, SLOP, left = true),
                two.clicks(down, down, SLOP, left = false),
                three.clicks(down, down, SLOP, left = true)
            ).joinToString("") { if (it) "1" else "0" }
        )
    }

    @Test
    fun onlyARealReleaseCommitsADrag() {
        val geometry = MainSwitchGeometry(POCO, last = 1)
        val released = dragged()
        val cancelled = dragged()
        val abandoned = dragged()
        val idle = MainSwitchMotion(0)
        val targets = listOf(
            released.release(geometry, 0f, MIN_FLING, cancelled = false),
            cancelled.release(geometry, 0f, MIN_FLING, cancelled = true),
            idle.release(geometry, 0f, MIN_FLING, cancelled = false)
        )
        abandoned.abandon()
        idle.abandon()
        assertEquals(listOf(1, null, null), targets)
        assertEquals(
            listOf(false to 1, false to 1, false to 1, false to 0),
            listOf(released, cancelled, abandoned, idle).map { it.dragging to it.settles }
        )
    }

    @Test
    fun eachActivationStepsFromTheLivePosition() {
        val three = MainSwitchMotion(0)
        val two = MainSwitchMotion(0)
        var threeLive = 0
        var twoLive = 0
        val threeSteps = List(5) { three.next(threeLive, 2).also { threeLive = it } }
        val twoSteps = List(3) { two.next(twoLive, 1).also { twoLive = it } }
        assertEquals(listOf(1, 2, 1, 0, 1), threeSteps)
        assertEquals(listOf(1, 0, 1), twoSteps)
    }

    @Test
    fun aRefusedStepKeepsTheDirection() {
        val motion = MainSwitchMotion(2)
        motion.follow(1)
        assertEquals(listOf(0, 0), List(2) { motion.next(1, 2) })
    }

    @Test
    fun aRunningAnimationNeverMovesAGrabbedThumb() {
        val motion = MainSwitchMotion(0)
        motion.animationFrame(0.3f)
        motion.dragTo(0.9f)
        val beforeGrab = motion.offset
        motion.startDrag()
        motion.animationFrame(0.5f)
        motion.dragTo(0.4f)
        motion.animationFrame(0.6f)
        val grabbed = motion.offset
        motion.abandon()
        motion.dragTo(0.8f)
        motion.animationFrame(0.2f)
        assertLengths(listOf(0.3f, 0.4f, 0.2f), listOf(beforeGrab, grabbed, motion.offset))
    }

    @Test
    fun aScrollThatTookTheGestureEndsATapButNeverARunningDrag() {
        val tapping = MainSwitchMotion(0)
        val dragging = dragged()
        assertEquals(
            listOf(false, true, true, true),
            listOf(
                tapping.keepsGesture(takenElsewhere = true),
                tapping.keepsGesture(takenElsewhere = false),
                dragging.keepsGesture(takenElsewhere = true),
                dragging.keepsGesture(takenElsewhere = false)
            )
        )
    }

    private fun dragged(): MainSwitchMotion = MainSwitchMotion(0).apply {
        startDrag()
        dragTo(0.9f)
    }

    private fun assertLengths(expected: List<Float>, actual: List<Float>) =
        assertEquals(expected.map(::rounded), actual.map(::rounded))

    private fun rounded(length: Float): String = "%.2f".format(Locale.ROOT, length)

    private companion object {
        const val POCO = 2.75f
        const val MIN_FLING = 137.5f
        const val SLOP = 22f
    }
}
