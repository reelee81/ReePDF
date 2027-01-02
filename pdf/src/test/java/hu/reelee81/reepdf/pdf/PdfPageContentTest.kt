package hu.reelee81.reepdf.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfPageContentTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val nothing = "<</A 1>>"

    private fun <T> contentOf(pieces: List<String>, check: (PdfPageContent) -> T): T {
        val written = pieces.map { if (it == nothing) it else RawPdf.stream(it) }
        val file = RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *written.toTypedArray())
        return PdfObjectSource.open(file).use { check(PdfPageContent(it, pieces.indices.map { index -> 4 + index })) }
    }

    private fun textOf(vararg pieces: String): String = contentOf(pieces.toList()) { content -> PdfByteText().also { assertTrue(content.readInto(it, Int.MAX_VALUE)) }.toByteArray().decodeToString() }

    @Test
    fun aSpaceStandsBetweenThePiecesAndALineEndBehindTheLast() {
        assertEquals("0 g\n", textOf("0 g"))
        assertEquals("a text cut in two", "(A B) Tj\n", textOf("(A", "B) Tj"))
        assertEquals("what stands behind a note", "% a 0 g\n1 g\n", textOf("% a", "0 g\n1 g"))
        assertEquals("an empty piece", "(A  B) Tj\n", textOf("(A", "", "B) Tj"))
        assertEquals("pieces that are no streams", "(A B) Tj\n", textOf(nothing, "(A", nothing, "B) Tj", nothing))
        assertEquals("nothing to read", "", textOf(nothing))
        assertEquals("no piece at all", "", textOf())
    }

    @Test
    fun theLimitHoldsForEverythingThatIsRead() {
        for ((limit, fits) in listOf(8 to false, 9 to true)) contentOf(listOf("(A", "B) Tj")) { content ->
            val text = PdfByteText()
            assertEquals("$limit", fits, content.readInto(text, limit))
            if (fits) assertEquals("(A B) Tj\n", text.toByteArray().decodeToString()) else assertFalse(text.size > limit)
        }
    }

    @Test
    fun whoeverStopsGetsNothingMore() {
        for (most in 1..5) contentOf(listOf("(A", "B) Tj")) { content ->
            val read = ArrayList<String>()
            content.forEachBlock { bytes, count ->
                read += bytes.decodeToString(0, count)
                read.size < most
            }
            assertEquals(listOf("(A", " ", "B) Tj", "\n").take(most), read)
        }
    }
}
