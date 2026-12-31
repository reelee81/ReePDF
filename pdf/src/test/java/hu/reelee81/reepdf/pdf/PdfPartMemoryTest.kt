package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.WorkFiles
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfPartMemoryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun written(file: File, text: String, time: Long): File = file.also {
        it.writeText(text)
        assertTrue(it.setLastModified(time))
    }

    @Test
    fun aFileKeepsItsMemoryUntilItChanges() {
        val file = written(temp.newFile(), "one", 1_000_000)
        val other = written(temp.newFile(), "one", 1_000_000)
        val first = PdfPartMemory.of(file)

        assertNotSame(first, PdfPartMemory.of(other))
        assertSame(first, PdfPartMemory.of(File(file.path)))
        val later = PdfPartMemory.of(written(file, "two", 1_001_000))
        assertNotSame("written later", first, later)
        assertNotSame("another length", later, PdfPartMemory.of(written(file, "three", 1_001_000)))
        assertNotSame("the first one is gone", first, PdfPartMemory.of(written(file, "one", 1_000_000)))
    }

    @Test
    fun aFilePutInItsPlaceIsAnotherOneEvenWithItsLengthAndTime() {
        val file = written(temp.newFile(), "one", 1_000_000)
        val first = PdfPartMemory.of(file)
        WorkFiles.replace(written(temp.newFile(), "two", 1_000_000), file)

        assertNotSame(first, PdfPartMemory.of(file))
    }

    @Test
    fun onlySoManyNamesAreKeptButEveryPartThatNeedsNone() {
        fun names(count: Int) = (1..count).associate { PdfName("F$it") to 1 }
        val memory = PdfPartMemory()
        val half = PdfPartMemory.MAX_NAMES / 2
        for ((number, count) in listOf(1 to half, 2 to half - 1, 3 to 2, 4 to 1, 5 to 1, 6 to 0)) memory.keep(number, names(count))

        assertEquals(listOf(half, half - 1, null, 1, null, null), (1..6).map { memory.neededBy(it)?.size })
        assertEquals(listOf(6), (1..7).filter(memory::needsNothing))
    }

    @Test
    fun aFileThatIsGoneIsForgottenWithTheNextNewOne() {
        val file = temp.newFile()
        val elsewhere = File(temp.root, "elsewhere")
        val first = PdfPartMemory.of(file)
        for (isAnotherAsked in listOf(false, true)) {
            assertTrue(file.renameTo(elsewhere))
            if (isAnotherAsked) PdfPartMemory.of(temp.newFile())
            assertTrue(elsewhere.renameTo(file))
            assertEquals("another one asked: $isAnotherAsked", isAnotherAsked, first !== PdfPartMemory.of(file))
        }
    }
}
