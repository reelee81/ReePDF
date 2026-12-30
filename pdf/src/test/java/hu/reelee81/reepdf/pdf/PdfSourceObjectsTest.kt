package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
