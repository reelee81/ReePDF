package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfImportSourceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class Imported(val parts: PdfSourceParts, val turns: List<Int>, val lost: Int)

    private data class Shape(val media: String?, val crop: String?, val isDrawn: Boolean)

    @Test
    fun onlyFourNumbersWithAnAreaAreAPageSize() {
        val sizes = listOf("200", "[0 0 200 300]", "6 0 R")
        for (box in listOf("[0 0 200 300]", "[200 300 0 0]", "[-10.5 0 200.25 300]", "[0 0 900000000 1.5]")) {
            assertEquals(box, Shape(box, null, isDrawn = true), shapeOf("/MediaBox$box"))
        }
        for (box in listOf("[0 0 5 0 R 300]", "6 0 R", "7 0 R", "[0 0 200 300 9]", "[0 0 200 300/A]")) {
            assertEquals(box, Shape("[0 0 200 300]", null, isDrawn = true), shapeOf("/MediaBox $box", sizes))
        }
        val senseless = listOf(
            "", "/MediaBox[0 0 0 0]", "/MediaBox[0 0 200 0]", "/MediaBox[5 5 5 300]", "/MediaBox[0 0 200]", "/MediaBox[0 0/A 300]", "/MediaBox[]", "/MediaBox(text)",
            "/MediaBox null", "/MediaBox 99 0 R", "/MediaBox[0 0 1000000000 300]", "/MediaBox[0 0 1${"0".repeat(45)} 300]", "/MediaBox[0 0 1${"0".repeat(45)}.0 300]"
        )
        for (entry in senseless) assertEquals(entry, Shape("[0 0 612 792]", null, isDrawn = true), shapeOf(entry))
    }

    @Test
    fun aCropThatLeavesNothingMakesAnEmptyPageAndASenselessOneCropsNothing() {
        val whole = "[0 0 200 300]"
        for (crop in listOf("[10 20 100 200]", "[-50 -50 500 500]", "[100 200 10 20]", "[199 0 400 300]", whole)) {
            assertEquals(crop, Shape(whole, crop, isDrawn = true), shapeOf("/MediaBox$whole/CropBox$crop"))
        }
        for (crop in listOf("[300 0 400 300]", "[200 0 400 300]", "[-100 0 0 300]", "[0 300 200 400]", "[0 -50 200 0]")) {
            assertEquals(crop, Shape(whole, null, isDrawn = false), shapeOf("/MediaBox$whole/CropBox$crop"))
        }
        for (crop in listOf("[5 5 5 5]", "[0 0 10]", "[0 0/A 10]", "(text)", "null")) {
            assertEquals(crop, Shape(whole, null, isDrawn = true), shapeOf("/MediaBox$whole/CropBox $crop"))
        }
        assertEquals(Shape("[0 0 612 792]", null, isDrawn = false), shapeOf("/MediaBox[0 0 0 0]/CropBox[700 0 800 100]"))
    }

    @Test
    fun aQuarterTurnOfThePageBecomesARotationOfOurs() {
        val turned = mapOf("90" to 3, "180" to 2, "270" to 1, "-90" to 1, "450" to 3, "90.0" to 3, "5 0 R" to 3)
        for ((written, turns) in turned) {
            val imported = imported(onePage("/Rotate $written", listOf("90")))
            val page = firstPage(imported)
            assertEquals(written, listOf(turns), imported.turns)
            assertNull(written, page.get(PdfName.Rotate))
            assertEquals(written, 360 - turns * 90, privateData(page)?.getAsNumber(PdfName("OwnRotate"))?.intValue())
            assertEquals(written, "${page.get(PdfName.LastModified)}", "${ownPiece(page)?.get(PdfName.LastModified)}")
        }
        for (written in listOf("0", "360", "-720", "/90", "(90)", "null", "[90]")) {
            val imported = imported(onePage("/Rotate $written"))
            assertEquals(written, listOf(0), imported.turns)
            assertEquals(written, setOf("Type", "Parent", "MediaBox", "Resources", "Contents"), firstPage(imported).keySet().mapTo(HashSet()) { it.value })
        }
        for (written in listOf("45", "91", "-1")) {
            val imported = imported(onePage("/Rotate $written"))
            assertEquals(written, listOf(0), imported.turns)
            assertEquals(written, "${firstPage(imported).get(PdfName.Rotate)}")
        }
    }

    @Test
    fun noTwoPagesShareWhatIsKeptForOneOfThem() {
        for ((rotate, kept) in listOf("/Rotate 90" to "90", "" to "null")) {
            val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 300]/PieceInfo 5 0 R/LastModified(D:2020)$rotate>>"
            val source = raw(
                "<</Type/Pages/Kids[3 0 R 4 0 R]/Count 2>>", page, page, "<</Other 6 0 R/hureelee81reepdf 7 0 R>>", "<</Private(text)>>",
                "<</LastModified(D:2020)/Private 8 0 R>>", "<</Base 9 0 R/OwnRotate 180>>", "<</Found true>>"
            )
            opened(imported(source).parts.file(0)) { pdf ->
                val pages = (1..2).map { pdf.getPage(it).pdfObject }
                for (written in pages) {
                    val data = checkNotNull(privateData(written))
                    assertEquals(rotate, listOf(null, null, null), listOf(written.getAsDictionary(PdfName.PieceInfo), ownPiece(written), data).map { it?.indirectReference })
                    assertTrue(rotate, data.getAsDictionary(PdfName("Base")).getAsBool(PdfName("Found")))
                    assertEquals(rotate, kept, "${data.get(PdfName("OwnRotate"))}")
                    assertEquals(rotate, rotate.isEmpty(), "${written.get(PdfName.LastModified)}" == "D:2020")
                    assertEquals(rotate, rotate.isEmpty(), "${ownPiece(written)?.get(PdfName.LastModified)}" == "D:2020")
                }
                val (first, second) = pages.map { it.getAsDictionary(PdfName.PieceInfo).get(PdfName("Other"), false) }
                assertEquals(rotate, "$first", "$second")
                assertTrue(rotate, first.isIndirectReference)
            }
        }
    }

    @Test
    fun whatOnlyTheWorkspaceMayTellOfAPageDoesNotComeAlong() {
        val own = "/LayerForm 5 0 R/ContentForm 5 0 R/Wrap 4 0 R/Added 5/OwnRotate 90"
        val others = listOf(RawPdf.stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 9 9]"), "<<$own/Base 7 0 R/Other(a)>>", "<</Length 1>>", "<</Private 6 0 R>>", "<</hureelee81reepdf 8 0 R>>")
        for (written in listOf("<</hureelee81reepdf<</Private<<$own/Base 7 0 R/Other(a)>>>>>>", "<</hureelee81reepdf<</Private 6 0 R>>>>", "<</hureelee81reepdf 8 0 R>>", "9 0 R")) {
            val page = firstPage(imported(onePage("/PieceInfo $written", others)))
            assertEquals(written, setOf("Base", "Other"), checkNotNull(privateData(page)).keySet().mapTo(HashSet()) { it.value })
        }
        for (key in own.split("/").drop(1)) {
            val page = firstPage(imported(onePage("/PieceInfo<</hureelee81reepdf<</Private<</$key>>>>>>", others)))
            assertEquals(key, 0, checkNotNull(privateData(page)).size())
        }
    }

    @Test
    fun privateDataThatIsNoneIsLeftOut() {
        for (written in listOf("5", "(text)", "[1]", "null", "99 0 R")) {
            assertNull(written, firstPage(imported(onePage("/PieceInfo $written"))).get(PdfName.PieceInfo))
        }
        for (written in listOf("5", "(text)", "<</Private 5>>", "99 0 R")) {
            val page = firstPage(imported(onePage("/PieceInfo<</hureelee81reepdf $written>>/Rotate 270")))
            assertEquals(written, "270", "${privateData(page)?.get(PdfName("OwnRotate"))}")
        }
    }

    @Test
    fun onlyStreamsStayInTheContents() {
        val others = listOf(RawPdf.stream("B"), "[4 0 R 5 0 R]", "6 0 R", "4 0 R", "<</Found true>>", "[4 0 R]")
        val expected = mapOf(
            "4 0 R" to "A", "8 0 R" to "A", "[4 0 R]" to "A", "10 0 R" to "A", "[8 0 R]" to "A",
            "[4 0 R 5 0 R]" to "AB", "6 0 R" to "AB", "7 0 R" to "AB", "[5 0 R 4 0 R 5 0 R]" to "BAB", "[null 4 0 R 5(x) 9 0 R 99 0 R[4 0 R]6 0 R 5 0 R]" to "AB",
            "[]" to "", "99 0 R" to "", "9 0 R" to "", "null" to "", "(x)" to "", "[99 0 R 9 0 R]" to ""
        )
        for ((written, streams) in expected) for (extra in listOf("", "/Extra[9 0 R 6 0 R]")) {
            opened(imported(onePage(extra, others, contents = written)).parts.file(0)) { pdf ->
                val contents = pdf.getPage(1).pdfObject.get(PdfName.Contents, false)
                assertEquals(written, streams, (0 until pdf.getPage(1).contentStreamCount).joinToString("") { String(pdf.getPage(1).getContentStream(it).bytes) })
                assertEquals(written, streams.length, if (contents is PdfArray) contents.size() else if (contents == null) 0 else 1)
                assertEquals(written, streams.length > 1, contents is PdfArray)
            }
        }
    }

    @Test
    fun whatIsNoStreamIsRememberedOnTheNextPageToo() {
        val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 300]/Extra 5 0 R/Contents[5 0 R 7 0 R 6 0 R]>>"
        val source = raw("<</Type/Pages/Kids[3 0 R 4 0 R]/Count 2>>", page, page, "<</Found true>>", RawPdf.stream("A"), "5 0 R")

        opened(imported(source).parts.file(0)) { pdf ->
            val pages = (1..2).map { pdf.getPage(it) }
            assertEquals(listOf(1, 1), pages.map { it.contentStreamCount })
            assertEquals(1, pages.map { "${it.pdfObject.get(PdfName.Contents, false)}" }.toSet().size)
            assertEquals(1, pages.map { "${it.pdfObject.get(PdfName("Extra"), false)}" }.toSet().size)
        }
    }

    @Test
    fun whatCannotBeReadIsMissingFromThePageButDoesNotStopTheImport() {
        val damaged = "<</A 1) ) )/Length 1>>"
        for (entries in listOf("/PieceInfo 5 0 R", "/Rotate 5 0 R", "/CropBox 5 0 R", "/CropBox[0 0 5 0 R 100]", "/PieceInfo<</hureelee81reepdf 5 0 R>>", "/Extra 5 0 R", "/LastModified 5 0 R")) {
            val page = firstPage(imported(onePage(entries, listOf(damaged))))
            assertEquals(entries, "[0 0 200 300]", textOf(page.get(PdfName.MediaBox)))
            assertNull(entries, page.get(PdfName.Rotate) ?: page.get(PdfName.CropBox))
        }
        for (contents in listOf("5 0 R", "[5 0 R]", "6 0 R")) assertNull(contents, firstPage(imported(onePage("", listOf(damaged, "[5 0 R]"), contents))).get(PdfName.Contents))
        assertEquals(Shape("[0 0 612 792]", null, isDrawn = true), shapeOf("/MediaBox 5 0 R", listOf(damaged)))

        val imported = imported(raw("<</Type/Pages/Kids[3 0 R 99 0 R]/Count 5 0 R>>", sized(100), sized(200), damaged))
        assertEquals(1, imported.lost)
    }

    @Test
    fun whatCountsPagesDoesNotStayOnAPage() {
        for (entries in listOf("/Kids[]/Count 0", "/Kids[null]/Count 7", "/Count 3")) {
            val page = firstPage(imported(onePage(entries)))
            assertEquals(entries, emptyList<PdfObject>(), listOfNotNull(page.get(PdfName.Kids), page.get(PdfName.Count)))
        }
    }

    @Test
    fun aPageThatCannotBeReadIsLeftOutAndCounted() {
        val damaged = "<</Type/Page/Parent 2 0 R) )/MediaBox[0 0 50 50]>>"
        val cases = listOf(
            "[3 0 R 99 0 R 4 0 R]/Count 3" to 1, "[3 0 R 99 0 R 4 0 R]/Count 10" to 8, "[3 0 R 99 0 R 4 0 R]/Count 1" to 1, "[3 0 R 99 0 R 4 0 R]" to 1,
            "[3 0 R 5 0 R 4 0 R 5 0 R]/Count 4" to 2, "[3 0 R 5 0 R 4 0 R]/Count 6 0 R" to 7, "[3 0 R 4 0 R]/Count 10" to 0, "[3 0 R 4 0 R]/Count 1" to 0
        )
        for ((kids, lost) in cases) {
            val imported = imported(raw("<</Type/Pages/Kids$kids>>", sized(100), sized(200), damaged, "9"))
            assertEquals(kids, listOf(listOf(100, 200)), widths(imported.parts))
            assertEquals(kids, lost, imported.lost)
            assertEquals(kids, 2, imported.turns.size)
        }
    }

    @Test
    fun aFileWithoutAReadablePageDoesNotOpenAndIsClosed() {
        val descriptors = File("/proc/self/fd")
        val files = listOf("<</Type/Pages/Kids[]/Count 0>>", "<</Type/Pages/Kids[99 0 R]/Count 1>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "null").map { pages ->
            raw(pages, "<</Type/Page/Parent 2 0 R) )/MediaBox[0 0 50 50]>>").copyTo(temp.newFile(), overwrite = true)
        }
        assertThrows(IOException::class.java) { PdfImportSource.open(files[0], null, "no pages") }

        val before = checkNotNull(descriptors.list()).size
        repeat(3) { for (file in files) assertEquals("no pages", assertThrows(IOException::class.java) { PdfImportSource.open(file, null, "no pages") }.message) }
        assertEquals(before, checkNotNull(descriptors.list()).size)
    }

    @Test
    fun aPartWithoutAReadablePageIsNotWritten() {
        val first = imported(raw("<</Type/Pages/Kids[3 0 R 4 0 R 5 0 R 90 0 R 91 0 R 92 0 R 6 0 R]>>", *Array(4) { sized(100 + it) }), partPages = 3)
        assertEquals(listOf(listOf(100, 101, 102), listOf(103)), widths(first.parts))
        assertEquals(listOf("0001.pdf", "0003.pdf"), first.parts.dir.list().orEmpty().sorted())
        assertEquals(3, first.lost)
        assertEquals(first.parts.layout.pageCounts, PdfSourceParts.open(first.parts.dir).layout.pageCounts)

        val second = imported(raw("<</Type/Pages/Kids[90 0 R 91 0 R 3 0 R 4 0 R]>>", sized(200), sized(201)), partPages = 3, into = first.parts)
        assertEquals(listOf(listOf(100, 101, 102), listOf(103), listOf(200, 201)), widths(second.parts))
        assertEquals(listOf("0001.pdf", "0003.pdf", "0004.pdf"), second.parts.dir.list().orEmpty().sorted())
        assertEquals(listOf(1), first.parts.layout.pageCounts.drop(1))
    }

    @Test
    fun whatANewFileHoldsInCommonWithThePagesBeforeItIsWrittenOnce() {
        val file = { onePage("/Resources<</Font<</F0 5 0 R>>>>", listOf("<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>")) }
        val second = imported(file(), into = imported(file()).parts)

        val fonts = opened(second.parts.file(0)) { pdf ->
            (1..pdf.numberOfPages).map { pdf.getPage(it).resources.pdfObject.getAsDictionary(PdfName.Font).getAsDictionary(PdfName("F0")).indirectReference.objNumber }
        }
        assertEquals("two pages with one font", 2 to 1, fonts.size to fonts.distinct().size)
    }

    @Test
    fun aPageThatIsLeftOutCountsInTheProgressToo() {
        var advanced = 0
        val counting = object : PdfProgress {
            override fun advance(units: Int) {
                advanced += units
            }

            override fun idle() = Unit
        }

        PdfImportSource.open(raw("<</Type/Pages/Kids[3 0 R 90 0 R 91 0 R 4 0 R]>>", sized(100), sized(101)), null, "no pages").use { incoming ->
            val parts = PdfSourceParts.empty(temp.newFolder())
            val written = parts.add(SourcePartPlan.append(parts.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, incoming.pages - 1))), incoming, counting)
            assertEquals(listOf(listOf(100, 101)), widths(written))
            assertEquals(4, advanced)
        }
    }

    @Test
    fun whatTwoPartsHoldInCommonIsWrittenIntoBoth() {
        val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 300]/Resources 7 0 R/Contents 8 0 R>>"
        val imported = imported(
            raw("<</Type/Pages/Kids[3 0 R 4 0 R 5 0 R 6 0 R]>>", page, page, page, page, "<</Font<</F 9 0 R>>>>", RawPdf.stream("A"), "<</Type/Font/Subtype/Type1/BaseFont/Courier>>"),
            partPages = 2
        )
        for (part in 0..1) opened(imported.parts.file(part)) { pdf ->
            val fonts = (1..2).map { pdf.getPage(it).pdfObject.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.Font).getAsDictionary(PdfName("F")) }
            assertEquals(listOf("/Courier", "/Courier"), fonts.map { "${it.get(PdfName.BaseFont)}" })
            assertEquals(1, fonts.map { it.indirectReference.objNumber }.toSet().size)
        }
        assertNotEquals(imported.parts.file(0), imported.parts.file(1))
    }

    @Test
    fun aCancelStopsInsideALargePage() {
        val into = PdfSourceParts.empty(temp.newFolder())
        var checks = 0
        val cancelling = object : PdfProgress {
            override fun advance(units: Int) {
                if (++checks == 4) throw CancellationException("cancelled")
            }

            override fun idle() = Unit
        }
        val source = raw("<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/Contents 4 0 R>>", RawPdf.stream("0 g ".repeat(100_000)))

        PdfImportSource.open(source, null, "no pages").use { incoming ->
            val plan = SourcePartPlan.append(into.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, 0)))
            assertThrows(CancellationException::class.java) { into.add(plan, incoming, cancelling) }
            assertEquals("the page has not ended yet", emptyList<Int>(), incoming.quarterTurns.asList())
        }
        assertEquals(emptyList<String>(), into.dir.list().orEmpty().asList())
    }

    private fun shapeOf(entries: String, others: List<String> = emptyList()): Shape {
        val page = firstPage(imported(onePage(entries, others, size = "")))
        return Shape(textOf(page.get(PdfName.MediaBox)), textOf(page.get(PdfName.CropBox)), page.get(PdfName.Contents) != null)
    }

    private fun textOf(box: PdfObject?): String? = box?.let { "$it".replace(" ]", "]") }

    private fun ownPiece(page: PdfDictionary): PdfDictionary? = page.getAsDictionary(PdfName.PieceInfo)?.getAsDictionary(PdfName("hureelee81reepdf"))

    private fun privateData(page: PdfDictionary): PdfDictionary? = ownPiece(page)?.getAsDictionary(PdfName("Private"))

    private fun onePage(entries: String, others: List<String> = emptyList(), contents: String = "4 0 R", size: String = "/MediaBox[0 0 200 300]"): File =
        raw("<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R$size/Contents $contents$entries>>", RawPdf.stream("A"), *others.toTypedArray())

    private fun sized(width: Int) = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 $width 300]>>"

    private fun raw(vararg objects: String): File = RawPdf.write(File(temp.root, "source.pdf"), "<</Type/Catalog/Pages 2 0 R>>", *objects)

    private fun imported(source: File, partPages: Int = SourcePartPlan.PART_PAGES, into: PdfSourceParts = PdfSourceParts.empty(temp.newFolder())): Imported =
        PdfImportSource.open(source, null, "no pages").use { incoming ->
            val plan = SourcePartPlan.append(into.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, incoming.pages - 1)), partPages)
            val parts = into.add(plan, incoming, NoProgress)
            for (part in 0 until parts.layout.parts) {
                RawPdf.assertStrict(parts.file(part))
                TestPdfs.assertWorkFile(parts.file(part))
                opened(parts.file(part)) { pdf -> assertEquals("written, but nobody uses it", emptyList<Int>(), TestPdfs.unusedIn(pdf)) }
            }
            Imported(parts, incoming.quarterTurns.asList(), incoming.lostPages)
        }

    private fun firstPage(imported: Imported): PdfDictionary = opened(imported.parts.file(0)) { it.getPage(1).pdfObject.clone() as PdfDictionary }

    private fun widths(parts: PdfSourceParts): List<List<Int>> = (0 until parts.layout.parts).map { part ->
        opened(parts.file(part)) { pdf -> (1..pdf.numberOfPages).map { pdf.getPage(it).mediaBox.width.toInt() } }
    }

    private fun <T> opened(file: File, look: (PdfDocument) -> T): T = PdfDocument(PdfReader(file.path)).use(look)

    private object NoProgress : PdfProgress {
        override fun advance(units: Int) = Unit
        override fun idle() = Unit
    }
}
