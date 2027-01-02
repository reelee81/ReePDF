package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfIndirectReference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfFormKeysTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun theLettersOfADrawnFontArePartsOnlyWhereItHasNoListOfItsOwn() {
        val letters = "/CharProcs<</a 4 0 R/b 5 0 R/c 6 0 R>>"
        val file = RawPdf.write(
            temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>",
            RawPdf.stream("0 g"), RawPdf.stream("1 g"), "<<>>", "<<$letters>>", "<<$letters/Resources<<>>>>", "<<$letters/Resources 99 0 R>>", "<</Type/Font>>"
        )
        PdfObjectSource.open(file).use { source ->
            val objects = PdfSourceObjects(source)
            val parts = (7..10).map { font -> PdfFormKeys.partsOf(PdfFormKeys.CATEGORIES.indexOf(PdfFormKeys.FONT), PdfIndirectReference(font), objects).map { it.number } }
            assertEquals(listOf(listOf(4, 5), emptyList(), listOf(4, 5), emptyList()), parts)
        }
    }
}
