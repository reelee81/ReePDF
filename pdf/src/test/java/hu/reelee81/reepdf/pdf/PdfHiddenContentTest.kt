package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Matrix
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfReader
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfHiddenContentTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun hiddenTextLeavesOnlyThePlaceThatTheVisibleOneNeeds() {
        val first = (System.getProperty("firstSeed") ?: "0").toInt()
        val seeds = (System.getProperty("seeds") ?: "400").toInt()
        val wrong = (first until first + seeds).asSequence().filter { seed ->
            val made = HiddenText(seed)
            val page = imported(made.text)
            val content = contentOf(page)
            val isKept = made.kept.all { "($it)" in content } && made.dropped.none { it !in made.kept && "($it)" in content }
            !isKept || differs(made.picture, drawn(page))
        }
        assertEquals("seeds", emptyList<Int>(), wrong.take(3).toList())
    }

    @Test
    fun whatPaintsOnAHiddenLayerIsLeftOutAndEverythingElseStaysByteForByte() {
        val changed = mapOf(
            "/X Do" to "", "/S sh" to "", "BI /W 1 /H 1 /CS /G /BPC 8 ID x EI" to "", "BI/W 1/H 1/F/A85 ID EI~> EI" to "", "0 0 5 5 re W n /X Do" to "0 0 5 5 re W n", "0 0 5 5 re W f" to "0 0 5 5 re W\nn",
            "q 1 0 0 1 5 5 cm 1 0 0 rg /G gs /X Do Q" to "q 1 0 0 1 5 5 cm 1 0 0 rg /G gs Q", "/Span BMC /X Do EMC /X Do" to "/Span BMC EMC", "/OC /Q BDC /X Do EMC" to "/OC /Q BDC EMC", "/OC /P BDC /X Do EMC /X Do" to ""
        ) + PdfContentRules.PAINT.associate { "0 0 5 5 re $it" to "0 0 5 5 re\nn" }
        for ((hidden, left) in changed) for ((before, after) in listOf("" to "", "1 g " to " EMC", "EMC 0 0 9 9 re f /X Do " to " EMC /X Do EMC f")) {
            val written = "$before/OC /P BDC $hidden$after"
            assertEquals(written, before.trimEnd() + (if (left.isEmpty()) "" else " $left") + after.removePrefix(" EMC"), without(written, "P"))
        }
        val nothing = listOf(
            "", "q Q", "0 0 5 5 re f", "/OC /P BDC EMC", "/OC /P BDC 1 0 0 rg 0 0 5 5 re W n q Q EMC", "/OC /P BDC EMC 0 0 5 5 re f", "/OC /Q BDC 0 0 5 5 re f EMC", "/Span /P BDC 0 0 5 5 re f EMC", "/OC /P DP 0 0 5 5 re f", "/P BMC /X Do EMC",
            "/OC <</P /P>> BDC /X Do EMC", "/OC BDC /X Do EMC", "/P /OC BDC /X Do EMC", "(/OC /P BDC) Tj /X Do", "% /OC /P BDC\n/X Do", "EMC EMC /X Do"
        )
        for (content in nothing) assertEquals(content, null, without(content, "P"))
        assertEquals("two names", " /OC /R BDC /X Do EMC", without("/OC /P BDC /X Do EMC /OC /Q BDC /X Do EMC /OC /R BDC /X Do EMC", "P", "Q"))
    }

    @Test
    fun aVisiblePictureInTheContentKeepsItsBytes() {
        for (data in listOf("\u0000\u00FF", "EMC", "(", "xEI(", "/OC /P BDC", "Q\nEI\u0001", "\r\n")) {
            val picture = "q 9 0 0 9 1 1 cm\nBI /W ${data.length} /H 1 /CS /G /BPC 8\nID $data\nEI Q"
            assertEquals(data, "$picture $picture", without("$picture /OC /P BDC /X Do EMC $picture", "P"))
        }
    }

    @Test
    fun theLinesOfAHiddenTextStayWhereTheTextBehindThemNeedsThem() {
        val lines = mapOf(
            "(A) Tj EMC (B) Tj" to "\n3 Tr (A) Tj\n0 Tr (B) Tj", "[(A) 5 (C)] TJ EMC [(B)] TJ" to "\n3 Tr [(A) 5 (C)] TJ\n0 Tr [(B)] TJ", "(A) Tj (C) Tj EMC (B) Tj" to "\n3 Tr (A) Tj\n0 Tr\n3 Tr (C) Tj\n0 Tr (B) Tj",
            "(A) Tj EMC 2 Tc 3 Tw 90 Tz 9 TL 4 Ts /F 5 Tf 1 Tr 1 g (B) Tj" to "\n3 Tr (A) Tj\n0 Tr 2 Tc 3 Tw 90 Tz 9 TL 4 Ts /F 5 Tf 1 Tr 1 g (B) Tj", "2 Tr (A) Tj EMC (B) Tj" to " 2 Tr\n3 Tr (A) Tj\n2 Tr (B) Tj",
            "(A) ' EMC (B) Tj" to "\n3 Tr (A) '\n0 Tr (B) Tj", "3 2 (A) \" EMC (B) Tj" to "\n3 Tr 3 2 (A) \"\n0 Tr (B) Tj", "(A) Tj (C) ' EMC (B) Tj" to "\n3 Tr (C) '\n0 Tr (B) Tj",
            "(A) Tj EMC" to "", "(A) ' EMC" to "\nT*", "3 2 (A) \" EMC" to "\n3 Tw 2 Tc T*", "3.5 -2 (A) \" EMC (B) '" to "\n3.5 Tw -2 Tc T* (B) '", "(A) \" EMC" to "\n0 Tw 0 Tc T*", "(A) Tj EMC ET 0 0 5 5 re f" to " ET 0 0 5 5 re f"
        ) + listOf("5 0 Td", "5 0 TD", "1 0 0 1 5 5 Tm", "T*", "ET BT").associate { "(A) Tj EMC $it (B) Tj" to " $it (B) Tj" } + mapOf("(A) Tj EMC (B) '" to " (B) '", "(A) Tj EMC 3 2 (B) \"" to " 3 2 (B) \"", "(A) Tj T* (C) Tj EMC (B) Tj" to " T*\n3 Tr (C) Tj\n0 Tr (B) Tj")
        for ((written, left) in lines) {
            assertEquals(written, "BT /F 9 Tf$left ET", without("BT /F 9 Tf /OC /P BDC $written ET", "P"))
        }
    }

    @Test
    fun aHiddenTextThatClipsStillClipsButADrawnFontNeverDoes() {
        for (mode in 0..7) for ((font, isDrawn) in listOf("F" to false, "T3" to true)) {
            val clips = mode >= 4 && !isDrawn
            val before = "BT /$font 9 Tf $mode Tr"
            val alone = if (clips) "$before\n7 Tr (A) Tj\n$mode Tr ET" else "$before ET"
            assertEquals("$font $mode", alone.takeIf { mode != 7 || isDrawn }, without("$before /OC /P BDC (A) Tj EMC ET", "P"))
            val followed = if (clips) "$before\n7 Tr (A) Tj\n$mode Tr (B) Tj ET" else "$before\n3 Tr (A) Tj\n$mode Tr (B) Tj ET"
            assertEquals("$font $mode", followed.takeIf { mode != 7 || isDrawn }, without("$before /OC /P BDC (A) Tj EMC (B) Tj ET", "P"))
        }
        val states = mapOf(
            "/F 9 Tf q 5 Tr Q /OC /P BDC (A) Tj" to "/F 9 Tf q 5 Tr Q", "/F 9 Tf 5 Tr q 0 Tr Q /OC /P BDC (A) Tj" to "/F 9 Tf 5 Tr q 0 Tr Q\n7 Tr (A) Tj\n5 Tr", "/T3 9 Tf 5 Tr q /F 9 Tf Q /OC /P BDC (A) Tj" to "/T3 9 Tf 5 Tr q /F 9 Tf Q",
            "5 Tr /F 9 Tf /OC /P BDC (A) Tj" to "5 Tr /F 9 Tf\n7 Tr (A) Tj\n5 Tr", "/F 9 Tf 5.0 Tr Q /OC /P BDC (A) Tj" to "/F 9 Tf 5.0 Tr Q\n7 Tr (A) Tj\n5 Tr", "/F 9 Tf 5 Tr Tr /OC /P BDC (A) Tj" to "/F 9 Tf 5 Tr Tr", "0 Tr /OC /P BDC (A) Tj 5 Tr (C) Tj" to "0 Tr\n3 Tr (A) Tj\n0 Tr 5 Tr\n7 Tr (C) Tj\n5 Tr"
        )
        for ((written, left) in states) assertEquals(written, left, without(written, "P"))
    }

    private fun contentOf(file: File): String = PdfDocument(PdfReader(file.path)).use { String(it.getPage(1).contentBytes, Charsets.ISO_8859_1) }

    private fun differs(expected: IntArray, drawn: IntArray): Boolean = expected.indices.any { at ->
        (0..16 step 8).any { abs((expected[at] shr it and 255) - (drawn[at] shr it and 255)) > 2 }
    }

    private fun drawn(file: File): IntArray {
        val document = MuPdfStart.document(file.path)
        val loaded = document.loadPage(0)
        val picture = loaded.toPixmap(Matrix(1f), ColorSpace.DeviceRGB, false)
        val samples = picture.samples
        return IntArray(HiddenText.SIZE * HiddenText.SIZE) { at ->
            val from = ((HiddenText.SIZE - 1 - at / HiddenText.SIZE) * HiddenText.SIZE + at % HiddenText.SIZE) * 3
            (0..2).fold(0) { color, index -> color shl 8 or (samples[from + index].toInt() and 255) }
        }.also {
            picture.destroy()
            loaded.destroy()
            document.destroy()
        }
    }

    private fun imported(content: String): File {
        val source = RawPdf.write(
            File(temp.root, "source.pdf"), "<</Type/Catalog/Pages 2 0 R/OCProperties<</OCGs[11 0 R 12 0 R]/D<</OFF[11 0 R]>>>>>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>",
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${HiddenText.SIZE} ${HiddenText.SIZE}]/Contents 4 0 R/Resources<</Font<</F 5 0 R>>/Properties<</P 11 0 R/Q 12 0 R>>>>>>", RawPdf.stream(content),
            HiddenText.FONT, HiddenText.WIDTHS, HiddenText.ENCODING, HiddenText.GLYPHS, RawPdf.stream(HiddenText.LETTER), RawPdf.stream(HiddenText.SPACE), "<</Type/OCG/Name(Off)>>", "<</Type/OCG/Name(On)>>"
        )
        val into = PdfSourceParts.empty(File(temp.root, "parts"))
        return PdfImportSource.open(source, null, "no pages").use { incoming ->
            into.add(SourcePartPlan.append(into.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, 0))), incoming, NoProgress).file(0).also(RawPdf::assertStrict)
        }
    }

    private fun without(content: String, vararg hidden: String): String? {
        val text = PdfByteText().apply { add(content) }
        return PdfHiddenContent.without(hidden.map(::PdfName).toSet(), text) { it == PdfName("T3") }?.let { String(it.bytes, 0, it.size, Charsets.ISO_8859_1) }
    }

    private object NoProgress : PdfProgress {
        override fun advance(units: Int) = Unit
        override fun idle() = Unit
    }
}
