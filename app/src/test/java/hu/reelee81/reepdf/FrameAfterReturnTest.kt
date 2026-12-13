package hu.reelee81.reepdf

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameAfterReturnTest {
    private var requests = 0
    private val frames = FrameAfterReturn { requests++ }

    @Test
    fun theFirstDrawAfterTheStartRequestsOneFrame() {
        frames.onStarted()
        assertEquals(0, requests)
        repeat(3) { frames.onDrawn() }
        assertEquals(1, requests)
    }

    @Test
    fun aDrawBeforeTheStartRequestsNothing() {
        repeat(3) { frames.onDrawn() }
        assertEquals(0, requests)
    }

    @Test
    fun everyReturnRequestsAgain() {
        repeat(3) {
            frames.onStarted()
            repeat(2) { frames.onDrawn() }
        }
        assertEquals(3, requests)
    }

    @Test
    fun aStartWithoutADrawDoesNotAddUp() {
        repeat(3) { frames.onStarted() }
        repeat(2) { frames.onDrawn() }
        assertEquals(1, requests)
    }

    @Test
    fun aFrameDrawnByTheRequestItselfDoesNotRequestAnother() {
        var asked = 0
        lateinit var looping: FrameAfterReturn
        looping = FrameAfterReturn {
            asked++
            looping.onDrawn()
        }
        looping.onStarted()
        looping.onDrawn()
        assertEquals(1, asked)
    }
}
