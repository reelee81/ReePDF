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
        assertTrue(open("viewer"))
        assertFalse(open("cropper"))
        assertTrue(away.isOpen)

        away.answered()

        assertFalse(away.isOpen)
        assertTrue(open("placer"))
        assertEquals(listOf("viewer", "placer"), opened)
    }

    @Test
    fun aWindowAskedForWhileAnotherIsBeingOpenedDoesNotOpen() {
        away.open {
            opened += "viewer"
            assertFalse(open("cropper"))
        }

        assertEquals(listOf("viewer"), opened)
        assertTrue(away.isOpen)
    }

    @Test
    fun aWindowThatCannotBeOpenedLeavesTheWayFreeAndReportsWhy() {
        val error = assertThrows(IllegalStateException::class.java) { away.open { error("no app can open it") } }

        assertEquals("no app can open it", error.message)
        assertFalse(away.isOpen)
        assertEquals(0, questions)
        assertTrue(open("viewer"))
        away.answered()
        assertFalse(away.isOpen)
    }

    @Test
    fun aReturnFreesTheScreenOnlyWhenNothingIsAboveIt() {
        open("viewer")

        away.returned()
        assertTrue(away.isOpen)
        assertFalse(open("cropper"))

        isCovered = false
        away.returned()
        assertFalse(away.isOpen)
        assertTrue(open("placer"))
        assertEquals(listOf("viewer", "placer"), opened)
    }

    @Test
    fun aWindowTheSystemDidNotTellAboutIsEndedOnlyByItsOwnAnswer() {
        open("viewer", tells = false)

        repeat(2) { away.returned() }
        assertTrue(away.isOpen)
        assertFalse(open("cropper"))

        away.answered()
        assertFalse(away.isOpen)
        assertEquals(1, questions)
    }

    @Test
    fun aRecreatedScreenKeepsWhetherTheSystemToldAboutItsWindow() {
        away.restore(open = true, seen = false)
        away.returned()
        assertTrue(away.isOpen)
        assertEquals(0, questions)
        away.answered()
        assertFalse(away.isOpen)

        away.restore(open = true, seen = true)
        away.returned()
        assertFalse(away.isOpen)
        assertEquals(1, questions)
    }

    @Test
    fun theLateAnswerOfAWindowThatIsGoneDoesNotEndTheNextOne() {
        for (tells in listOf(true, false)) {
            open("cropper")
            assertLateAnswerEndsNothing(tells)
        }
    }

    @Test
    fun theLateAnswerOfAWindowTheScreenWasRecreatedUnderDoesNotEndTheNextOne() {
        for (tells in listOf(true, false)) {
            away.restore(open = true, seen = true)
            assertLateAnswerEndsNothing(tells)
        }
    }

    @Test
    fun aWindowThatNeverAnsweredDoesNotDelayTheAnswerOfTheNextOne() {
        open("cropper")
        isCovered = false
        away.returned()
        open("viewer")
        isCovered = false

        away.answered()
        assertFalse(away.isOpen)
    }

    @Test
    fun theAnswerOfAWindowTheScreenWasRecreatedUnderEndsIt() {
        away.restore(open = true, seen = true)
        isCovered = true

        away.answered()
        assertFalse(away.isOpen)
        assertEquals(0, questions)
    }

    @Test
    fun aScreenRecreatedUnderAWindowStaysUnderItUntilTheWindowIsGone() {
        away.restore(open = true, seen = true)
        isCovered = true
        away.returned()
        assertTrue(away.isOpen)

        isCovered = false
        away.returned()
        assertFalse(away.isOpen)
    }

    @Test
    fun theSystemIsAskedAfterAnOpeningAndThenOnlyWhenTheAnswerMatters() {
        away.returned()
        away.answered()
        assertEquals(0, questions)
        open("viewer")
        assertEquals(1, questions)
        away.answered()
        away.returned()
        away.restore(open = false, seen = false)
        away.returned()
        assertEquals(1, questions)

        isCovered = false
        away.restore(open = true, seen = true)
        away.returned()
        assertEquals(2, questions)
        assertFalse(away.isOpen)
    }

    private fun open(name: String, tells: Boolean = true): Boolean = away.open {
        opened += name
        isCovered = tells
    }

    private fun assertLateAnswerEndsNothing(tells: Boolean) {
        isCovered = false
        away.returned()
        assertTrue(open("viewer", tells))

        away.answered()
        assertTrue(away.isOpen)

        away.answered()
        assertFalse(away.isOpen)
    }
}
