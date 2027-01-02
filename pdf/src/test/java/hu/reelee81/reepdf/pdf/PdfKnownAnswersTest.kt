package hu.reelee81.reepdf.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfKnownAnswersTest {
    @Test
    fun everyAnswerIsAskedForOnce() {
        val answers = PdfKnownAnswers()
        val asked = ArrayList<Int>()
        for (round in 1..2) for (number in listOf(0, 3, 64, 200_000)) assertEquals("$number, round $round", number % 3 == 0, answers.of(number) { (number % 3 == 0).also { asked += number } })
        assertEquals(listOf(0, 3, 64, 200_000), asked)
    }

    @Test
    fun anAnswerTakesTwoBits() {
        val answers = PdfKnownAnswers()
        answers.keep(0, isPositive = true)
        val taken = TestMemory.allocatedBy { for (number in 1..400_000) answers.keep(number, isPositive = number % 2 == 0) }
        assertTrue("$taken", taken < 300_000)
    }

    @Test
    fun whatIsKeptIsNotAskedFor() {
        val answers = PdfKnownAnswers()
        for (isPositive in listOf(true, false, true)) {
            answers.keep(7, isPositive)
            assertEquals(isPositive, answers.of(7) { !isPositive })
        }
        assertEquals("the ones beside it are not known", listOf(true, false), listOf(6 to true, 8 to false).map { (number, answer) -> answers.of(number) { answer } })
    }
}
