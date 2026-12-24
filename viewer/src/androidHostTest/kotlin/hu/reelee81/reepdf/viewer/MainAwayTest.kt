package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MainAwayTest {
    private val opened = mutableListOf<String>()
    private var isCovered = false
    private var questions = 0
    private val away = MainAway {
        questions++
        isCovered
    }

    @Test
    fun onlyOneWindowIsOpenedUntilItAnswers() {
        assertTrue(away.open { opened += "viewer" })
        assertFalse(away.open { opened += "cropper" })
        assertTrue(away.isOpen)

        away.answered()

        assertFalse(away.isOpen)
        assertTrue(away.open { opened += "placer" })
        assertEquals(listOf("viewer", "placer"), opened)
    }

    @Test
    fun aWindowAskedForWhileAnotherIsBeingOpenedDoesNotOpen() {
        away.open {
            opened += "viewer"
            assertFalse(away.open { opened += "cropper" })
        }

        assertEquals(listOf("viewer"), opened)
        assertTrue(away.isOpen)
    }

    @Test
    fun aWindowThatCannotBeOpenedLeavesTheWayFreeAndReportsWhy() {
        val error = assertThrows(IllegalStateException::class.java) { away.open { error("no app can open it") } }

        assertEquals("no app can open it", error.message)
        assertFalse(away.isOpen)
        assertTrue(away.open { opened += "viewer" })
        away.answered()
        assertFalse(away.isOpen)
        assertEquals(0, questions)
    }

    @Test
    fun aReturnFreesTheScreenOnlyWhenNothingIsAboveIt() {
        away.open { opened += "viewer" }
        isCovered = true

        away.returned()
        assertTrue(away.isOpen)
        assertFalse(away.open { opened += "cropper" })

        isCovered = false
        away.returned()
        assertFalse(away.isOpen)
        assertTrue(away.open { opened += "placer" })
        assertEquals(listOf("viewer", "placer"), opened)
    }

    @Test
    fun theLateAnswerOfAWindowThatIsGoneDoesNotEndTheNextOne() {
        away.open { opened += "cropper" }
        assertLateAnswerEndsNothing()
    }

    @Test
    fun theLateAnswerOfAWindowTheScreenWasRecreatedUnderDoesNotEndTheNextOne() {
        away.restore(true)
        assertLateAnswerEndsNothing()
    }

    @Test
    fun aWindowThatNeverAnsweredDoesNotDelayTheAnswerOfTheNextOne() {
        away.open { opened += "cropper" }
        away.returned()
        away.open { opened += "viewer" }

        away.answered()
        assertFalse(away.isOpen)
    }

    @Test
    fun theAnswerOfAWindowTheScreenWasRecreatedUnderEndsIt() {
        away.restore(true)
        isCovered = true

        away.answered()
        assertFalse(away.isOpen)
        assertEquals(0, questions)
    }

    @Test
    fun aScreenRecreatedUnderAWindowStaysUnderItUntilTheWindowIsGone() {
        away.restore(true)
        isCovered = true
        away.returned()
        assertTrue(away.isOpen)

        isCovered = false
        away.returned()
        assertFalse(away.isOpen)
    }

    @Test
    fun theSystemIsAskedOnlyWhenTheAnswerMatters() {
        away.returned()
        away.answered()
        away.open { opened += "viewer" }
        away.answered()
        away.returned()
        away.restore(false)
        away.returned()
        away.open { opened += "cropper" }
        away.answered()
        assertEquals(0, questions)

        away.restore(true)
        away.returned()
        assertEquals(1, questions)
        assertFalse(away.isOpen)
    }

    @Test
    fun aStepLeftForTheReturnRunsOnceAndOnlyWhenNothingIsAboveTheScreen() {
        var steps = 0
        away.afterReturn { steps++ }
        isCovered = true
        away.returned()
        assertEquals(0, steps)

        isCovered = false
        away.returned()
        away.returned()
        assertEquals(1, steps)
        assertEquals(2, questions)
    }

    @Test
    fun aStepLeftForTheReturnFindsTheScreenFreeAndMayLeaveAnother() {
        val steps = mutableListOf<String>()
        away.restore(true)
        away.afterReturn {
            steps += "first"
            away.afterReturn { steps += "second" }
            assertTrue(away.open { opened += "viewer" })
        }

        away.returned()
        assertEquals(listOf("first"), steps)
        assertTrue(away.isOpen)

        away.returned()
        assertEquals(listOf("first", "second"), steps)
        assertFalse(away.isOpen)
    }

    private fun assertLateAnswerEndsNothing() {
        away.returned()
        assertTrue(away.open { opened += "viewer" })
        isCovered = true

        away.answered()
        assertTrue(away.isOpen)

        away.answered()
        assertFalse(away.isOpen)
    }
}
