package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerMotionTest {
    private val frames = BroadcastFrameClock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + frames)
    private val motion = ViewerMotion()

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun takingHoldOfThePageAndLettingItGoAreTouches() {
        motion.touching = true
        motion.touching = true
        assertEquals(1, motion.touchCount)
        assertTrue(motion.busy)
        motion.touching = false
        motion.touching = false
        assertEquals(2, motion.touchCount)
        assertFalse(motion.busy)
    }

    @Test
    fun theEndOfAFlingIsNotATouch() {
        val landing = CompletableDeferred<Unit>()
        motion.touching = true
        motion.start(scope) { landing.await() }
        motion.touching = false
        assertEquals(2, motion.touchCount)
        assertTrue(motion.busy)
        landing.complete(Unit)
        assertFalse(motion.busy)
        assertEquals(2, motion.touchCount)
    }

    @Test
    fun aDoubleTapIsATouchButTheEndOfItsZoomIsNot() {
        val state = ViewerState("test.pdf", true, scope)
        state.open(ViewerWait.Reason.OPENING, 0) { FakeTextDocument(3) }
        state.onSize(VIEW_WIDTH, VIEW_HEIGHT, SPACING)
        val before = checkNotNull(state.viewport).zoom
        motion.doubleTap(state, scope, Offset(VIEW_WIDTH / 2f, VIEW_HEIGHT / 2f))
        assertEquals(1, motion.touchCount)
        assertTrue(motion.busy)
        for (frame in 0..FRAMES) frames.sendFrame(frame * FRAME_NANOS)
        assertFalse(motion.busy)
        assertTrue(checkNotNull(state.viewport).zoom > before)
        assertEquals(1, motion.touchCount)
        state.close()
    }

    private companion object {
        const val VIEW_WIDTH = 1_080
        const val VIEW_HEIGHT = 2_000
        const val SPACING = 16.0
        const val FRAMES = 20
        const val FRAME_NANOS = 16_000_000L
    }
}
