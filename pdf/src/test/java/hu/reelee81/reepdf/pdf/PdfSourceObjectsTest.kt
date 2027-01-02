package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfSourceObjectsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val form = RawPdf.stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 9 9]")
    private val picture = RawPdf.stream("x", "/Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceGray/BitsPerComponent 8")
    private val fillers = Array(70) { "<</Key(${"$it ".repeat(1_500)})>>" }

    private fun file(vararg objects: String): File =
        RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *objects)

    private fun PdfSourceObjects.forgetEverything(first: Int) = fillers.indices.forEach { dictionary(PdfIndirectReference(first + it)) }

    @Test
    fun aFormIsKnownFromThenOnAndSoIsEverythingElse() {
        PdfObjectSource.open(file(form, picture, "4 0 R", "5 0 R", "<</Subtype/Form>>", *fillers)).use { source ->
            val objects = PdfSourceObjects(source)
            repeat(3) { round ->
                val numbers = listOf(4, 5, 6, 7, 8, 999, 0).map { objects.form(PdfIndirectReference(it))?.number }
                assertEquals("round $round", listOf(4, null, 4, null, null, null, null), numbers)
                for (number in listOf(4, 6)) assertEquals("[0 0 9 9]", objects.form(PdfIndirectReference(number))?.dictionary?.get(PdfFormKeys.BOX).toString())
                objects.forgetEverything(9)
            }
            assertNull(objects.form(PdfDictionary()))
            assertNull(objects.form(null))
        }
    }

    @Test
    fun aStreamIsNoDictionary() {
        PdfObjectSource.open(file(form, "<</A 1>>", "4 0 R", "5 0 R")).use { source ->
            val objects = PdfSourceObjects(source)
            assertEquals(listOf("null", "<</A 1>>", "null", "<</A 1>>"), (4..7).map { "${objects.dictionary(PdfIndirectReference(it))}" })
            assertEquals(listOf(4, null, 4, null), (4..7).map { objects.stream(PdfIndirectReference(it))?.number })
        }
    }

    @Test
    fun theCatalogGivesItsEntriesHoweverTheyAreReferredTo() {
        val objects = arrayOf("<</Pages 3 0 R/Direct<</A 1>>/Referred 4 0 R/Chained 5 0 R/Text(a)>>", "<</Type/Pages/Kids[6 0 R]/Count 1>>", "<</B 2>>", "4 0 R", "<</Type/Page/Parent 3 0 R>>")
        for ((first, root) in listOf(objects to "/Root 2 0 R", arrayOf("2 0 R") to "/Root 1 0 R")) {
            val file = if (first === objects) RawPdf.write(temp.newFile(), "null", *objects, trailer = root) else RawPdf.write(temp.newFile(), *first, *objects, trailer = root)
            PdfObjectSource.open(file).use { source ->
                val known = PdfSourceObjects(source)
                assertEquals(listOf("<</A 1>>", "<</B 2>>", "<</B 2>>", "<61>", "null"), listOf("Direct", "Referred", "Chained", "Text", "Missing").map { "${known.catalogEntry(PdfName(it))}" })
            }
        }
    }

    @Test(timeout = 10_000)
    fun aReferenceIsFollowedThroughNineOthersAndInACircleItLeadsNowhere() {
        val chain = (5..13).map { "$it 0 R" } + "<</A 1>>"
        PdfObjectSource.open(file(*chain.toTypedArray(), "4 0 R", "15 0 R", "17 0 R", "16 0 R")).use { source ->
            val objects = PdfSourceObjects(source)
            assertEquals(listOf("<</A 1>>", "null", "null", "null"), listOf(4, 14, 15, 16).map { "${objects.value(PdfIndirectReference(it))}" })
            assertEquals(listOf(13, 0, 0, 0), listOf(4, 14, 15, 16).map { objects.placeOf(PdfIndirectReference(it)) })
        }
    }

    @Test
    fun whatCannotBeReadIsNothingForWhoeverTakesItSo() {
        PdfObjectSource.open(file("<</A 1) ) )/Length 1>>", "4 0 R", form)).use { source ->
            val broken = ArrayList<String?>()
            val lenient = PdfSourceObjects(source) { broken += it.message }
            for (number in listOf(4, 5)) {
                val reference = PdfIndirectReference(number)
                assertEquals("null", "${lenient.value(reference)}")
                assertNull(lenient.dictionary(reference) ?: lenient.number(reference) ?: lenient.form(reference) ?: lenient.stream(reference))
                assertThrows(PdfObjectSource.BrokenObjectException::class.java) { PdfSourceObjects(source).value(reference) }
            }
            assertEquals("read once", 1, broken.size)
            assertEquals(6, lenient.form(PdfIndirectReference(6))?.number)
        }
    }

    @Test
    fun whatIsKnownToBeNoFormIsNotReadAgain() {
        val large = RawPdf.stream("x", "/Type/XObject/Subtype/Image/Key(${"9 ".repeat(50_000)})")
        PdfObjectSource.open(file(large, *fillers)).use { source ->
            val objects = PdfSourceObjects(source)
            assertNull(objects.form(PdfIndirectReference(4)))
            objects.forgetEverything(5)
            assertTrue(TestMemory.allocatedBy { assertNull(objects.form(PdfIndirectReference(4))) } < 10_000)
        }
    }

    @Test
    fun aContentIsUnpackedOnceForAllWhoNeedItOneAfterTheOther() {
        PdfObjectSource.open(file(RawPdf.stream("1 g"), RawPdf.stream("2 g"))).use { source ->
            val objects = PdfSourceObjects(source)
            val first = checkNotNull(objects.contentInPassing(4, 100))
            val kept = objects.content(4, 100)
            assertSame("in passing first", first, kept)
            assertSame(first, objects.contentInPassing(4, 100))
            assertEquals("2 g\n", objects.contentInPassing(5, 100)?.text())
            assertEquals("what is kept stays as it is", "1 g\n", kept?.text())
            val second = objects.content(4, 100)
            assertNotSame("only the latest is known", first, second)
            assertSame("kept first", second, objects.contentInPassing(4, 100))
            assertEquals("2 g\n", objects.contentInPassing(5, 100)?.text())
            assertEquals("1 g\n" to "1 g\n", kept?.text() to second?.text())
        }
    }

    @Test
    fun whatIsReadInPassingLeavesNoRoomTaken() {
        fun content(kilobytes: Int) = RawPdf.stream("%".padEnd(kilobytes * 1024))
        PdfObjectSource.open(file(content(900), content(800), content(2_000), content(1), content(5_000))).use { source ->
            val objects = PdfSourceObjects(source)
            fun passing(number: Int) = checkNotNull(objects.contentInPassing(number, Int.MAX_VALUE))
            val small = passing(4)
            assertSame("one place for all of them", small, passing(5))
            val large = passing(6)
            assertSame("a large one can still be had", large, objects.contentInPassing(6, Int.MAX_VALUE))
            assertNotSame("but the next one gives its place up", large, passing(7))
            passing(8)
            val again = TestMemory.allocatedBy { objects.content(8, Int.MAX_VALUE) }
            assertTrue("a very large one is not even known: $again", again > 5_000_000)
        }
    }

    @Test
    fun aContentBeyondTheLimitIsNone() {
        PdfObjectSource.open(file(RawPdf.stream("%".padEnd(100_000)), RawPdf.stream("1 g"))).use { source ->
            val objects = PdfSourceObjects(source)
            for (read in listOf(objects::content, objects::contentInPassing)) {
                assertNull(read(4, 1_000))
                assertEquals("another limit", 100_001, read(4, 200_000)?.size)
                assertNull("known by now", read(4, 100_000))
                assertEquals("1 g\n", read(5, 100)?.text())
            }
        }
    }

    private fun PdfByteText.text() = String(toByteArray(), Charsets.ISO_8859_1)

    @Test
    fun aFormThatARepairReplacedIsEmptyAndStopsNothing() {
        val damaged = file(form, "<<>>\nendobj\n4 0 obj\n<</New 1>>", "<</Found 1>>", *fillers)
        val text = damaged.readText(Charsets.ISO_8859_1)
        val entries = Regex("\\d{10} \\d{5} n \n").findAll(text).map { it.value }.toList()
        damaged.writeText(text.replace(entries[5], entries[2]), Charsets.ISO_8859_1)

        PdfObjectSource.open(damaged).use { source ->
            val objects = PdfSourceObjects(source)
            assertEquals(4, objects.form(PdfIndirectReference(4))?.number)
            assertEquals("the repair", setOf(PdfName("Found")), objects.dictionary(PdfIndirectReference(6))?.keys)
            objects.forgetEverything(7)
            assertEquals(emptySet<PdfName>(), objects.form(PdfIndirectReference(4))?.dictionary?.keys)
        }
    }
}
