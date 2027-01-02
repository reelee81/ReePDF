package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfSourceObjectsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val form = RawPdf.stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 9 9]")

    private fun file(vararg objects: String): File =
        RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *objects)

    @Test
    fun aStreamIsNoDictionary() {
        PdfObjectSource.open(file(form, "<</A 1>>", "4 0 R", "5 0 R")).use { source ->
            val objects = PdfSourceObjects(source)
            assertEquals(listOf("null", "<</A 1>>", "null", "<</A 1>>"), (4..7).map { "${objects.dictionary(PdfIndirectReference(it))}" })
            assertEquals(listOf(4, null, 4, null), (4..7).map { objects.stream(PdfIndirectReference(it)) })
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
                assertNull(lenient.dictionary(reference) ?: lenient.number(reference) ?: lenient.stream(reference))
                assertThrows(PdfObjectSource.BrokenObjectException::class.java) { PdfSourceObjects(source).value(reference) }
            }
            assertEquals("read once", 1, broken.size)
            assertEquals(6, lenient.stream(PdfIndirectReference(6)))
        }
    }

    @Test
    fun aContentBeyondTheLimitIsNone() {
        PdfObjectSource.open(file(RawPdf.stream("%".padEnd(100_000)), RawPdf.stream("1 g"))).use { source ->
            val objects = PdfSourceObjects(source)
            assertEquals(listOf(null, 100_001, null), listOf(1_000, 200_000, 100_000).map { objects.content(4, it)?.size })
            assertEquals("1 g\n", objects.content(5, 100)?.toByteArray()?.decodeToString())
        }
    }
}
