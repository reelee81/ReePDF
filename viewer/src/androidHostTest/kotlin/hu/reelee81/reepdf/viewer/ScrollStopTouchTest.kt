package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollStopTouchTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val state = MainScreenState(
        scope, FakeSettings(), FakeProfiles(), FakeShell(), runner, FakeWork(runner, calls), FakeStartup(calls), MainOperationBackup(),
        FakeDialogShell(calls), FakeSignatureShell(calls), FakeOwnShell(calls), FakeListShell(calls), FakeRenderer(calls), "3.35"
    )
    private val view = MainListView(object : MainListPlatform {
        override val now = 0L

        override fun later(block: () -> Unit) = Unit

        override fun after(delayMs: Long, block: () -> Unit): () -> Unit = {}

        override fun redraw() = Unit
    })
    private val metrics = MainListMetrics(2f)
    private val scroller = MainListScroller(state.list, view, metrics)
    private val reorder = MainListReorder(state, view, metrics)
    private val haptics = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
    }
    private val onThumb = metrics.track(0).let { track ->
        val thumb = MainListGeometry.thumb(track, 0, MainListGeometry.thumbTop(track, 0, 0))
        Offset(thumb.left.toFloat(), thumb.top.toFloat())
    }

    init {
        state.list.loaded(MainListCells(4, null, null, 595f, 842f))
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun theTouchThatStoppedThePageLeavesTheListScrollerAlone() {
        val dragged = mutableListOf<Boolean>()
        val look = Step.Check { dragged += scroller.dragging }
        touchList(down(onThumb, taken = true), look, lift(onThumb), down(onThumb), look, lift(onThumb))
        assertEquals(listOf(false, true), dragged)
    }

    @Test
    fun theTouchThatStoppedThePageIsNoLongPressInTheList() {
        val stopping = touchList(down(PLACE, taken = true), lift(PLACE))
        assertEquals(0, stopping.longPresses)
        val next = touchList(down(PLACE, taken = true), lift(PLACE), down(PLACE), lift(PLACE))
        assertEquals(1, next.longPresses)
    }

    @Test
    fun aBubbleThatIgnoresTheStoppingTouchWaitsForTheNextOne() {
        assertTrue(press(ignoresScrollStop = true, down(PLACE, taken = true), lift(PLACE), down(PLACE), Step.Held))
        assertFalse(press(ignoresScrollStop = true, down(PLACE), lift(PLACE)))
    }

    @Test
    fun anyOtherBubbleCountsEveryTouch() {
        assertTrue(press(ignoresScrollStop = false, down(PLACE, taken = true), Step.Held))
        assertFalse(press(ignoresScrollStop = false, down(PLACE, taken = true), lift(PLACE)))
    }

    private fun touchList(vararg steps: Step): Fingers {
        val fingers = Fingers(ArrayDeque(steps.toList()))
        var end: Result<Unit>? = null
        suspend { ListInput(fingers).watchList(reorder, scroller, scope, haptics) }.startCoroutine(Continuation(EmptyCoroutineContext) { end = it })
        assertTrue("$end", end?.exceptionOrNull() is NoMoreTouches)
        return fingers
    }

    private fun press(ignoresScrollStop: Boolean, vararg steps: Step): Boolean {
        val fingers = Fingers(ArrayDeque(steps.toList()))
        var end: Result<PointerId?>? = null
        val press: suspend AwaitPointerEventScope.() -> PointerId? = { awaitTooltipPress(ignoresScrollStop) }
        press.startCoroutine(fingers, Continuation(EmptyCoroutineContext) { end = it })
        val pointer = checkNotNull(end) { "The press never ended" }.getOrThrow()
        assertTrue("Some steps never ran", fingers.isDone)
        return pointer != null
    }

    private fun down(at: Offset, taken: Boolean = false) = Step.Finger(at, pressed = true, taken)

    private fun lift(at: Offset) = Step.Finger(at, pressed = false)

    private sealed interface Step {
        class Finger(val at: Offset, val pressed: Boolean, val taken: Boolean = false) : Step

        class Check(val block: () -> Unit) : Step

        data object Held : Step
    }

    private class LongPressIsDue : RuntimeException()

    private class NoMoreTouches : RuntimeException()

    private class ListInput(private val fingers: Fingers) : PointerInputScope, Density by fingers {
        override val size = fingers.size
        override val viewConfiguration = fingers.viewConfiguration

        override suspend fun <R> awaitPointerEventScope(block: suspend AwaitPointerEventScope.() -> R): R =
            suspendCancellableCoroutine { block.startCoroutine(fingers, it) }
    }

    private class Fingers(private val steps: ArrayDeque<Step>) : AwaitPointerEventScope {
        var longPresses = 0
            private set
        val isDone: Boolean
            get() = steps.isEmpty()

        private var time = 0L
        override val density = 2f
        override val fontScale = 1f
        override val size = IntSize(1_000, 1_000)
        override var currentEvent = PointerEvent(emptyList())
        override val viewConfiguration = object : ViewConfiguration {
            override val longPressTimeoutMillis = 400L
            override val doubleTapTimeoutMillis = 300L
            override val doubleTapMinTimeMillis = 40L
            override val touchSlop = 16f
        }

        override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent {
            while (true) {
                when (val step = steps.removeFirstOrNull() ?: throw NoMoreTouches()) {
                    is Step.Check -> step.block()
                    Step.Held -> throw LongPressIsDue()
                    is Step.Finger -> {
                        currentEvent = PointerEvent(listOf(change(step)))
                        return currentEvent
                    }
                }
            }
        }

        override suspend fun <T> withTimeoutOrNull(timeMillis: Long, block: suspend AwaitPointerEventScope.() -> T): T? {
            longPresses++
            return try {
                block()
            } catch (_: LongPressIsDue) {
                null
            }
        }

        private fun change(step: Step.Finger): PointerInputChange {
            val before = currentEvent.changes.firstOrNull()
            val since = time
            time += 10
            return PointerInputChange(
                id = PointerId(1),
                uptimeMillis = time,
                position = step.at,
                pressed = step.pressed,
                previousUptimeMillis = since,
                previousPosition = before?.position ?: step.at,
                previousPressed = before?.pressed == true,
                isInitiallyConsumed = step.taken
            )
        }
    }

    private class FakeShell : MainScreenShell {
        override val templates = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
        override val languages = listOf(templates)
        override val hasWorkFile = true

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit
    }

    private class FakeSettings : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = throw UnsupportedOperationException()
    }

    private class FakeProfiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = throw UnsupportedOperationException()

        override suspend fun save(values: Map<String, SettingsValue>) = Unit

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }

    private companion object {
        val PLACE = Offset(500f, 500f)
    }
}
