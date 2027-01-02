package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfForeignLayerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class Way(val first: String, val second: String, val kids: String = "3 0 R 4 0 R")

    private data class Edit(val sheet: Int, val page: Int, val marks: List<String>, val hasMore: Boolean)

    @Test
    fun theLayerOfAnotherFileIsOrdinaryContent() {
        for ((way, pages) in WAYS) for ((kind, content) in CONTENTS) for ((config, partPages) in listOf(SINGLE to 1000, SINGLE to 1, PAIR to 1000)) {
            val parts = imported(sample(pages, content), partPages)
            assertEquals("$way, $kind, ${config.rows} on a sheet, $partPages", emptyList<Edit>(), editsIn(sheetsOf(parts, config)))
        }
    }

    @Test
    fun aDrawingBesideTheLayerOfAnotherFileGetsItsOwn() {
        for ((way, pages) in WAYS) for ((kind, content) in CONTENTS) for (page in 0..1) for (order in listOf(intArrayOf(0, 1), intArrayOf(1, 0))) {
            val parts = imported(sample(pages, content), 1000)
            val edited = File(temp.newFolder(), "edited.pdf")
            assertTrue(PdfMarkSave.write(sheetsOf(parts, SINGLE), edited, PdfMarkSave.Plan(added = mapOf(page to listOf(PEN))), 2, { NoProgress }) {})
            val drawn = PdfEditProjection.project(parts, edited, 2, writeStage = { NoProgress }) {}.source
            val moved = drawn.write(SourcePartPlan.reorder(drawn.layout, order), 2, NoProgress)

            val place = order.indexOf(page)
            assertEquals("$way, $kind, page $page to $place", listOf(Edit(place, place, listOf(PEN.id), hasMore = false)), editsIn(sheetsOf(moved, SINGLE)))
        }
    }

    private fun editsIn(sheets: File): List<Edit> = PdfDocument(PdfReader(sheets.path)).use { pdf ->
        RawPdf.assertStrict(sheets)
        assertEquals("written, but nobody uses it", emptyList<Int>(), TestPdfs.unusedIn(pdf))
        (1..pdf.numberOfPages).flatMap { number ->
            PdfEditProjection.editStreams(pdf.getPage(number)).map { layer ->
                val marks = PdfMarkContent.read(layer.bytes)
                val page = checkNotNull(PdfEditProjection.privateData(layer)).getAsNumber(PdfName("Source")).intValue()
                Edit(number - 1, page, marks.map { it.mark.id }, PdfMarkContent.hasOtherContent(layer.bytes, marks))
            }
        }
    }

    private fun sample(pages: Way, content: String): File {
        fun page(entries: String) = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Contents 5 0 R$entries>>"
        fun form(drawing: String, entries: String) = RawPdf.stream(drawing, "/Type/XObject/Subtype/Form/BBox[0 0 595 842]/$entries")
        val layer = form("0 0 1 rg 5 5 9 9 re f", "Resources<<>>/PieceInfo<</hureelee81reepdf<</LastModified(D:20260101)/Private<</Layer true>>>>>>/LastModified(D:20260101)")
        return RawPdf.write(
            temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[${pages.kids}]/Count 2>>", page(pages.first), page(pages.second), RawPdf.stream(content),
            form("0 g 50 50 9 9 re f", "Resources<</ProcSet[/PDF]>>"), layer, layer, form("/L Do", "Resources<</XObject<</L 7 0 R>>>>"), form("/X0 Do", "Resources<</XObject<</X0 6 0 R>>>>"),
            "<<$LIST>>", "<</hureelee81reepdf 13 0 R>>", "<</LastModified(D:20260101)/Private 14 0 R>>", "<</LayerForm 7 0 R$MORE>>", RawPdf.stream("q\n")
        )
    }

    private fun imported(file: File, partPages: Int): PdfSourceParts = PdfImportSource.open(file, null, "no pages").use { incoming ->
        val none = PdfSourceParts.empty(temp.newFolder())
        none.add(SourcePartPlan.append(none.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, incoming.pages - 1)), partPages), incoming, NoProgress)
    }

    private fun sheetsOf(parts: PdfSourceParts, config: NupConfig): File = temp.newFile().also { out ->
        PdfNupBuilder.build(parts, out, config, IntArray(parts.total), IntArray(parts.total) { 5 }, emptyMap(), { NoProgress })
    }

    private object NoProgress : PdfProgress {
        override fun advance(units: Int) = Unit
        override fun idle() = Unit
    }

    private companion object {
        const val LIST = "/XObject<</X0 6 0 R/L 7 0 R/W 9 0 R/V 10 0 R>>"
        const val MORE = "/Wrap 15 0 R/Added 20/ContentForm 6 0 R"
        const val NAMED = "/PieceInfo<</hureelee81reepdf<</LastModified(D:20260101)/Private<</LayerForm 7 0 R$MORE>>>>>>/LastModified(D:20260101)"
        const val RECORD = "/PieceInfo 12 0 R/LastModified(D:20260101)"
        const val COMMON = "/Resources 11 0 R"
        const val OWN = "/Resources<<$LIST/ProcSet[/PDF]>>"
        const val OTHER = "/Resources<<$LIST/ProcSet[/Text]>>"
        val WAYS = mapOf(
            "one page twice" to Way("$COMMON$NAMED", "", kids = "3 0 R 3 0 R"),
            "one list" to Way("$COMMON$NAMED", "$COMMON$NAMED"),
            "one list and one record" to Way("$COMMON$RECORD", "$COMMON$RECORD"),
            "one record" to Way("$OWN$RECORD", "$OTHER$RECORD"),
            "one layer" to Way("$OWN$NAMED", "$OTHER$NAMED"),
            "two equal layers" to Way("$OWN$NAMED", "$OTHER$NAMED".replace("7 0 R", "8 0 R")),
            "named by the first, one list" to Way("$COMMON$NAMED", COMMON),
            "named by the second, one list" to Way(COMMON, "$COMMON$NAMED"),
            "named by the first" to Way("$OWN$NAMED", OTHER),
            "named by the second" to Way(OWN, "$OTHER$NAMED")
        )
        val CONTENTS = mapOf(
            "flat" to "/X0 Do /L Do", "whole" to "BT 0 Tc ET /X0 Do /L Do", "a wrapper made one" to "/W Do Q", "a wrapper taken apart" to "/W Do", "drawn twice" to "/L Do /L Do",
            "not drawn, flat" to "/X0 Do", "not drawn, whole" to "BT 0 Tc ET /X0 Do", "not drawn, a wrapper made one" to "/V Do Q"
        )
        val SINGLE = NupConfig(1, 1, 0, isLandscape = false, drawFrame = false, scaleIndividually = false, fitIndividually = false)
        val PAIR = NupConfig(2, 1, 0, isLandscape = false, drawFrame = false, scaleIndividually = false, fitIndividually = false)
        val PEN = PdfMark("new", PdfMarkKind.PEN, 0xDD0000, 3f, PdfMarkPath.Builder().moveTo(200f, 400f).lineTo(230f, 430f).build())
    }
}
