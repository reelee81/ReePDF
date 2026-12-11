package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.Offset
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerPressedLookTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val source = MutableInteractionSource()
    private var pressed = false

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun aQuickTapStaysPressedForTheShortestPress() {
        follow()
        val press = PressInteraction.Press(Offset.Zero)
        source.tryEmit(press)
        source.tryEmit(PressInteraction.Release(press))
        scheduler.runCurrent()
        val atOnce = pressed
        advance(99)
        val before = pressed
        advance(1)
        assertEquals(listOf(true, true, false), listOf(atOnce, before, pressed))
    }

    @Test
    fun aLongPressStaysPressedUntilItsRelease() {
        follow()
        val press = PressInteraction.Press(Offset.Zero)
        source.tryEmit(press)
        advance(300)
        val held = pressed
        source.tryEmit(PressInteraction.Release(press))
        scheduler.runCurrent()
        assertEquals(listOf(true, false), listOf(held, pressed))
    }

    @Test
    fun aCancelledPressLeavesAtOnce() {
        follow()
        val press = PressInteraction.Press(Offset.Zero)
        source.tryEmit(press)
        advance(20)
        val held = pressed
        source.tryEmit(PressInteraction.Cancel(press))
        scheduler.runCurrent()
        assertEquals(listOf(true, false), listOf(held, pressed))
    }

    @Test
    fun aNewPressKeepsThePressedLookAndRestartsTheShortestPress() {
        follow()
        val first = PressInteraction.Press(Offset.Zero)
        source.tryEmit(first)
        source.tryEmit(PressInteraction.Release(first))
        advance(50)
        val second = PressInteraction.Press(Offset.Zero)
        source.tryEmit(second)
        advance(20)
        source.tryEmit(PressInteraction.Release(second))
        advance(60)
        val afterTheFirstShortest = pressed
        advance(19)
        val before = pressed
        advance(1)
        assertEquals(listOf(true, true, false), listOf(afterTheFirstShortest, before, pressed))
    }

    private fun follow() {
        scope.launch { showPresses(source) { pressed = it } }
        scheduler.runCurrent()
    }

    private fun advance(ms: Long) {
        scheduler.advanceTimeBy(ms.milliseconds)
        scheduler.runCurrent()
    }
}
