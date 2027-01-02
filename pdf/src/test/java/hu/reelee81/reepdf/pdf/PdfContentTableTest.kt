package hu.reelee81.reepdf.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PdfContentTableTest {
    @Test
    fun everyContentIsFoundAgainWhileTheTableGrows() {
        val table = PdfContentTable()
        for (index in 1..20_000) {
            table.look("content $index")
            assertEquals(0, table.number())
            table.remember(index)
        }

        assertEquals(20_000, table.entries)
        for (index in 1..20_000) {
            table.look("content $index")
            assertEquals(index, table.number())
        }
    }

    @Test
    fun aFullTableStillFindsWhatItHas() {
        val table = PdfContentTable(maxEntries = 10)
        for (index in 1..20) {
            table.look("content $index")
            table.remember(index)
        }

        val found = (1..20).map { index ->
            table.look("content $index")
            table.number()
        }
        assertEquals(List(20) { if (it < 10) it + 1 else 0 }, found)
        assertEquals(10, table.entries)
    }

    @Test
    fun theTableAnswersLikeAMapInAnyOrder() {
        val random = Random(1)
        val table = PdfContentTable(maxEntries = 9_000)
        val model = HashMap<Int, Int>()
        for (number in 1..60_000) {
            val content = random.nextInt(12_000)
            table.look("content $content")
            assertEquals(model[content] ?: 0, table.number())
            if (random.nextInt(3) == 0) continue
            if (model.size < 9_000) model[content] = number
            table.remember(number)
        }

        assertEquals(9_000, model.size)
        assertEquals(9_000, table.entries)
    }

    @Test
    fun theMemoryFollowsTheEntries() {
        val content = PdfByteText()
        fun takenBy(entries: Int) = TestMemory.allocatedBy {
            val table = PdfContentTable()
            for (index in 1..entries) {
                content.clear()
                content.add(index)
                table.begin(content, isStream = false)
                table.finish()
                table.remember(index)
            }
        }

        takenBy(1)
        val empty = takenBy(0)
        val filled = takenBy(180_000)

        assertTrue("an empty table: $empty bytes", empty < 300_000)
        assertTrue("180,000 entries: $filled bytes", filled < 180_000 * 80)
    }

    @Test
    fun aStreamDiffersFromAnObjectOfTheSameText() {
        val table = PdfContentTable()
        table.look("<<>>")
        table.remember(1)

        table.look("<<>>", isStream = true)
        assertEquals(0, table.number())
        table.look("<<>>", isStream = true, data = "data")
        assertEquals(0, table.number())
    }

    @Test
    fun anOutlineIsNewOnce() {
        val table = PdfContentTable()

        assertTrue(table.isNewOutline(text("<</A 1"), 100_000))
        assertTrue(table.isNewOutline(text("<</A 1"), 100_001))
        assertTrue(table.isNewOutline(text("<</A 2"), 100_000))
        assertFalse(table.isNewOutline(text("<</A 1"), 100_000))
    }

    private fun PdfContentTable.look(content: String, isStream: Boolean = false, data: String = "") {
        begin(text(content), isStream)
        if (data.isNotEmpty()) update(data.toByteArray(), 0, data.length)
        finish()
    }

    private fun text(content: String) = PdfByteText().apply { add(content) }
}
