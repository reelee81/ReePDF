package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PageBatchTest {
    @Test
    fun withoutABudgetTheBatchSizeEndsTheBatch() {
        assertEnd(5, PageBatch.end(1, 100, 5, Long.MAX_VALUE) { _, _ -> 10 })
        assertEnd(3, PageBatch.end(1, 3, 5, Long.MAX_VALUE) { _, _ -> 10 })
        assertEnd(7, PageBatch.end(7, 7, 5, Long.MAX_VALUE) { _, _ -> 10 })
    }

    @Test
    fun theBudgetEndsTheBatchAtThePageThatReachesIt() {
        assertEnd(3, PageBatch.end(1, 100, 20, 30) { _, _ -> 10 })
        assertEnd(4, PageBatch.end(1, 100, 20, 31) { _, _ -> 10 })
        assertEnd(12, PageBatch.end(10, 100, 20, 22) { page, _ -> if (page == 12) 20 else 3 })
    }

    @Test
    fun aPageLargerThanTheBudgetIsABatchOfItsOwn() {
        assertEnd(1, PageBatch.end(1, 100, 20, 10) { _, _ -> 1_000 })
        assertEnd(4, PageBatch.end(4, 100, 20, 0) { _, _ -> 1 })
    }

    @Test
    fun pagesThatAddAlmostNothingStayInAFullBatch() {
        fun end(added: Long) = PageBatch.end(1, 100, 20, 800) { page, _ -> if (page == 1) 5_000 else added }

        assertEnd(20, end(5))
        assertEnd(11, end(10))
        assertEnd(2, end(100))
        assertEnd(1, end(101))
    }

    @Test
    fun imagesSharedFromTheSecondPageOnAreTakenOnce() {
        assertEnd(20, PageBatch.end(1, 100, 20, 800) { page, _ -> if (page == 2) 5_000 else 1 })
    }

    @Test
    fun thePageAfterAFullBatchIsMeasuredOnlyUpToTheSpare() {
        val measured = ArrayList<Pair<Int, Long>>()
        PageBatch.end(2, 100, 20, 30) { page, limit -> measured += page to limit; 10 }
        assertEquals(listOf(2 to Long.MAX_VALUE, 3 to Long.MAX_VALUE, 4 to Long.MAX_VALUE, 5 to 3L), measured)
    }

    @Test
    fun nothingIsMeasuredAfterTheLastPageOfTheBatch() {
        val measured = ArrayList<Int>()
        PageBatch.end(2, 100, 3, 30) { page, _ -> measured += page; 10 }
        assertEquals(listOf(2, 3, 4), measured)
    }

    @Test
    fun aNegativeCostCountsAsNothingAndABadBatchSizeAsOnePage() {
        assertEnd(3, PageBatch.end(1, 100, 20, 5) { page, _ -> if (page == 1) -100 else 3 })
        assertEnd(1, PageBatch.end(1, 100, 0, Long.MAX_VALUE) { _, _ -> 1 })
        assertEnd(Int.MAX_VALUE, PageBatch.end(Int.MAX_VALUE - 1, Int.MAX_VALUE, 20, Long.MAX_VALUE) { _, _ -> 1 })
    }

    @Test
    fun anEmptyRangeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { PageBatch.end(5, 4, 20, 10) { _, _ -> 1 } }
    }

    private fun assertEnd(expected: Int, actual: Int) {
        assertEquals(expected, actual)
    }
}
