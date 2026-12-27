package hu.reelee81.reepdf.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfRepairSplitTest {
    @Test
    fun photosEndAPartAtTheBudgetBeyondItsFirstPage() {
        val parts = split(fileBytes = 400, List(100) { setOf(it to 4L) })

        assertEquals(List(11) { 9 } + 1, parts.map { it.pages })
        assertEquals(400L, parts.sumOf { it.bytes })
    }

    @Test
    fun aFontCopiedIntoEveryPartDoesNotStopTheSplitting() {
        val font = 100 to 2L

        val parts = split(fileBytes = 402, List(100) { setOf(it to 4L, font) })

        assertEquals(List(11) { 9 } + 1, parts.map { it.pages })
    }

    @Test
    fun pagesSharingOneResourceListStayInOnePart() {
        val everything = 0 to 171L

        val parts = split(fileBytes = 171, List(100) { setOf(everything, it + 1 to 0L) })

        assertEquals(listOf(100), parts.map { it.pages })
    }

    @Test
    fun aPageLargerThanTheBudgetDoesNotTakeTheNextLargeOneWithIt() {
        val parts = split(fileBytes = 300, List(5) { setOf(it to 60L) })

        assertEquals(listOf(2, 2, 1), parts.map { it.pages })
    }

    @Test
    fun largeImagesSharedInTurnAreCopiedOnlyAFewTimes() {
        val fileBytes = 5 * 10L + 1000

        val parts = split(fileBytes, List(1000) { setOf(it % 5 to 10L, 100 + it to 1L) })

        assertTrue("${parts.sumOf { it.bytes }}", parts.sumOf { it.bytes } <= 3 * fileBytes)
        assertEquals(1000, parts.sumOf { it.pages })
    }

    @Test
    fun aSmallDocumentIsNeverSplit() {
        assertEquals(listOf(100), split(fileBytes = 20, List(100) { setOf(it to 0L) }).map { it.pages })
    }

    private class Copied(val pages: Int, val bytes: Long)

    private fun split(fileBytes: Long, pages: List<Set<Pair<Int, Long>>>): List<Copied> {
        val split = PdfRepairSplit(fileBytes, budget = 32)
        val parts = ArrayList<Copied>()
        var next = 0
        while (next < pages.size) {
            val first = next
            val copied = HashSet<Pair<Int, Long>>()
            split.startPart()
            do {
                val new = pages[next++].filter(copied::add)
            } while (!split.endsPart(new.sumOf { (_, bytes) -> bytes }) && next < pages.size)
            parts += Copied(next - first, copied.sumOf { (_, bytes) -> bytes })
        }
        return parts
    }
}
