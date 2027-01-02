package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Matrix
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.DeflaterOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfIdentityMapsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val space = "1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n"
    private val head = "/CMapType 1 def\n/WMode 0 def\n"
    private val pairs = (0x41..0x44).joinToString("") { "${code(it)} ${code(it - 0x40)}\n" }
    private val letters = "4 beginbfchar\n${pairs}endbfchar\n"
    private val word = (0x41..0x44).joinToString("") { "${it.toChar()}" }

    private fun code(value: Int) = "<%04X>".format(Locale.ROOT, value)

    private fun map(letters: String = this.letters, space: String = this.space, head: String = this.head, before: String = "") =
        "/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n$before$head$space${letters}endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend"

    private fun row(kind: String, entry: String) = "1 begin${kind}range\n$entry\nend${kind}range\n"

    @Test
    fun onlyATableThatNamesAGlyphForEveryCodeIsPutRight() {
        val right = mapOf(
            "as the faulty programs write it" to map(), "small digits" to map(letters.lowercase()), "spaces in the codes" to map(letters.replace("<00", "< 00 ")), "a remark" to map(before = "% (open < bracket [\n"),
            "a code twice" to map("5 beginbfchar\n$pairs<0041> <0002>\nendbfchar\n"), "two blocks" to map("$letters 1 beginbfchar\n<0045> <0005>\nendbfchar\n"), "nested values" to map(before = "/A ${"[".repeat(33)}${"]".repeat(33)} def\n"),
            "a stray bracket" to map(before = "/A 1 ] def\n"), "cut after the letters" to map().substringBefore("endcmap"), "cut in the count of the next block" to map(letters + "2 ").substringBefore("endcmap"), "a long remark" to map(before = "% ${"x".repeat(300_000)}\n")
        )
        val left = mapOf(
            "it names glyphs rightly" to map("4 begincidchar\n${(1..4).joinToString("") { "${code(0x40 + it)} $it\n" }}endcidchar\n"), "glyphs in a row" to map(row("cid", "<0041> <0044> 1")), "letters in a row" to map(row("bf", "<0041> <0044> <0001>")),
            "both ways" to map("$letters 1 begincidchar\n<0045> 5\nendcidchar\n"), "letters and glyphs in a row" to map("$letters ${row("cid", "<0045> <0046> 5")}"), "letters one by one and in a row" to map("$letters ${row("bf", "<0045> <0046> <0005>")}"), "a table for texts" to map(head = "/CMapType 2 def\n/WMode 0 def\n"), "no type" to map(head = ""), "a name for a type" to map(head = "/CMapType /A def\n"),
            "upright" to map(head = "/CMapType 1 def\n/WMode 1 def\n"), "a name for a direction" to map(head = "/CMapType 1 def\n/WMode /A def\n"), "no space" to map(space = ""), "one byte" to map(space = "1 begincodespacerange\n<00> <FF>\nendcodespacerange\n"),
            "half a space" to map(space = "1 begincodespacerange\n<0000> <7FFF>\nendcodespacerange\n"), "two spaces" to map(space = "2 begincodespacerange\n<0000> <7FFF> <8000> <FFFF>\nendcodespacerange\n"), "numbers for a space" to map(space = "1 begincodespacerange\n0 65535\nendcodespacerange\n"),
            "no letters" to map(""), "an odd one" to map("5 beginbfchar\n$pairs<0045>\nendbfchar\n"), "a short code" to map("5 beginbfchar\n$pairs<45> <0005>\nendbfchar\n"), "a long glyph" to map("5 beginbfchar\n$pairs<0045> <000005>\nendbfchar\n"),
            "a number for a glyph" to map("5 beginbfchar\n$pairs<0045> 5\nendbfchar\n"), "a list for a glyph" to map("5 beginbfchar\n$pairs<0045> [5]\nendbfchar\n"), "an open list" to map(before = "/A [1 2 def\n"), "endless nesting" to map(before = "/A ${"[".repeat(300)}"),
            "nothing" to "", "junk" to "\u00FF\u0000(((".repeat(50), "a picture" to map(before = "BI /W 1 ID x EI\n"), "cut in the first block" to map().substringBefore("<0043>"), "cut in the second block" to map(letters + letters).substringBeforeLast("<0044>")
        )
        for ((what, table) in right + left) assertEquals(what, what in right, mapsOf(font(), table) != null)
    }

    @Test
    fun onlyAFontWhoseGlyphsAreItsOwnIsPutRight() {
        val own = "/CIDSystemInfo<</Registry(Adobe)/Ordering(Identity)/Supplement 0>>"
        val right = listOf(font(), font(descendants = " 7 0 R"), font(descendants = "[8 0 R]"), font(descendants = "[6 0 R 10 0 R]"), font(unicode = " 9 0 R"), font(encoding = "11 0 R"), font(descendants = "[<</Subtype/CIDFontType2$own>>]"), font(type = "/Type/Font/Subtype 14 0 R"), font(descendants = "[15 0 R]"))
        val left = listOf(
            font(unicode = "/Identity-V"), font(unicode = " 5 0 R"), font(unicode = " null"), font(unicode = "(Identity-H)"), font(encoding = "/Identity-H"), font(encoding = "null"), font(encoding = "99 0 R"), font(encoding = "6 0 R"),
            font(descendants = "[]"), font(descendants = " 6 0 R"), font(descendants = "[7]"), font(descendants = "[10 0 R 6 0 R]"), font(descendants = "[12 0 R]"), font(descendants = "[13 0 R]"), font(type = "/Type/Font/Subtype/TrueType"), font(type = "/Type/Font"),
            font(descendants = "[<</Subtype/CIDFontType2>>]"), font(descendants = "[<</Subtype/CIDFontType2/CIDSystemInfo 7>>]"), font(descendants = "[<</Subtype/CIDFontType2/CIDSystemInfo<</Ordering/Identity>>>>]")
        )
        val others = arrayOf("[6 0 R]", "6 0 R", "/Identity-H", "<</Subtype/CIDFontType0$own>>", "5 0 R", "<</Subtype/CIDFontType2/CIDSystemInfo<</Ordering(Japan1)>>>>", "<<$own>>", "/Type0", "<</Subtype/CIDFontType2/CIDSystemInfo 16 0 R>>", "<</Ordering 17 0 R>>", "(Identity)")
        for (font in right + left) assertEquals(font, font in right, mapsOf(font, map(), *others) != null)
    }

    @Test
    fun everyGlyphKeepsItsCodeAndEveryCodeIsItsOwnLetter() {
        for (count in listOf(1, 99, 100, 101, 4096, 4097, 65_536)) for (inBlocksOf in listOf(100, 65_536)) {
            val glyphs = (0 until count).map { it to (it * 7 + 1) % 65_536 }
            val blocks = glyphs.chunked(inBlocksOf).joinToString("") { block -> "${block.size} beginbfchar\n${block.joinToString("") { (code, glyph) -> "${code(code)} ${code(glyph)}\n" }}endbfchar\n" }
            val maps = checkNotNull(mapsOf(font(), map(blocks)))
            val (encoding, unicode) = listOf(maps.encoding, maps.unicode).map { String(it.toByteArray(), Charsets.ISO_8859_1) }
            assertEquals("$count", glyphs, entriesOf(encoding, "cid").map { (code, glyph) -> code.toInt(16) to glyph.toInt() })
            assertEquals("$count", glyphs.map { (code, _) -> code to code }, entriesOf(unicode, "bf").map { (code, letter) -> code.toInt(16) to letter.removeSurrounding("<", ">").toInt(16) })
        }
        val tooMany = (0..65_536).joinToString("", "65537 beginbfchar\n", "endbfchar\n") { "${code(it % 65_536)} <0001>\n" }
        assertNull(mapsOf(font(), map(tooMany)))
        assertNull(mapsOf(font(), map(tooMany.replace("<0001>\n<7", "<0001>\nendbfchar\n9 beginbfchar\n<7"))))
    }

    @Test
    fun aTableOfNothingButNumbersTakesLittleRoom() {
        val table = map(before = "1 ".repeat(1_900_000))
        mapsOf(font(), table)
        val taken = TestMemory.allocatedBy { assertNull(mapsOf(font(), table)) }
        assertTrue("$taken", taken < 50_000_000)
    }

    private fun entriesOf(map: String, kind: String): List<Pair<String, String>> {
        assertEquals("1 begincodespacerange <0000> <FFFF> endcodespacerange", map.lines().single { "<FFFF>" in it })
        return Regex("(\\d+) begin${kind}char\n((?:<[0-9a-f]{4}> \\S+\n)+)end${kind}char\n").findAll(map).flatMap { block ->
            val entries = block.groupValues[2].trimEnd().lines().map { line -> line.substring(1, 5) to line.substring(7) }
            assertEquals(entries.size, block.groupValues[1].toInt())
            assertTrue("no more than a hundred at once", entries.size <= 100)
            entries
        }.toList()
    }

    @Test
    fun theTextCanBeReadWhereverTheFontStands() {
        val program = TestPdfs.roboto()
        val (faulty, whole) = listOf(map(glyphs("beginbfchar", ::code)), map(glyphs("begincidchar") { "$it" })).map { table -> listOf(font(), packed(table.toByteArray(), ""), descendant("/FontDescriptor 7 0 R/CIDToGIDMap/Identity/DW 600"), DESCRIPTOR, packed(program, "/Length1 ${program.size}")) }
        val text = "BT /F 40 Tf 10 30 Td <0041004200430044> Tj ET"
        val form = "/Type/XObject/Subtype/Form/BBox[0 0 200 100]"
        val ways = mapOf(
            "on the page" to listOf("/Font<</F 4 0 R>>", text), "written in place" to listOf("/Font<</F${font()}>>", text), "in a list of its own" to listOf("/Font 11 0 R", text, "<</F 4 0 R>>"), "written in place in a list of its own" to listOf("/Font 11 0 R", text, "<</F${font()}>>"),
            "behind two references" to listOf("/Font<</F 11 0 R>>", text, "4 0 R"), "in a form" to listOf("/XObject<</X 11 0 R>>", "/X Do", RawPdf.stream(text, "$form/Resources<</Font<</F 4 0 R>>>>")),
            "written in place in a form" to listOf("/XObject<</X 11 0 R>>", "/X Do", RawPdf.stream(text, "$form/Resources<</Font<</F${font()}>>>>")), "in the list of all lists" to listOf("/XObject<</X 11 0 R>>", "/X Do", RawPdf.stream(text, "$form/Resources 12 0 R"), "<</Font<</F${font()}>>>>")
        )
        for ((way, written) in ways) for (layers in listOf("", "/OCProperties<</OCGs[1 0 R]>>")) {
            val (source, expected) = listOf(faulty, whole).map { objects -> sample(layers, written, objects) }
            val imported = imported(source)
            assertNotEquals("the sample shows the fault", word, runCatching { textOf(source) }.getOrNull())
            assertEquals("$way $layers", word, textOf(imported))
            val samples = listOf(imported, expected).map(::drawn)
            assertArrayEquals("$way $layers", samples[1], samples[0])
            assertTrue("$way is drawn", samples[0].any { it.toInt() == 0 })
            assertFont("$way $layers", imported, program)
        }
    }

    private fun assertFont(way: String, file: File, program: ByteArray) = PdfDocument(PdfReader(file.path)).use { pdf ->
        val font = fontsIn(pdf.getPage(1).pdfObject.getAsDictionary(PdfName.Resources)).single()
        assertEquals(way, "/Sample", "${font.get(PdfName.BaseFont)}")
        assertEquals(way, listOf("/ReePDFIdentityEncoding", "/ReePDFIdentityUnicode"), listOf(PdfName.Encoding, PdfName.ToUnicode).map { "${font.getAsStream(it).get(PdfName.CMapName)}" })
        assertEquals(way, listOf("Identity", "UCS"), listOf(PdfName.Encoding, PdfName.ToUnicode).map { font.getAsStream(it).getAsDictionary(PdfName.CIDSystemInfo).getAsString(PdfName.Ordering).toUnicodeString() })
        assertArrayEquals(way, program, font.getAsArray(PdfName.DescendantFonts).getAsDictionary(0).getAsDictionary(PdfName.FontDescriptor).getAsStream(PdfName.FontFile2).bytes)
        assertEquals(way, emptyList<Int>(), TestPdfs.unusedIn(pdf))
    }

    private fun fontsIn(holder: PdfDictionary): List<PdfDictionary> =
        if (holder.getAsName(PdfName.Subtype) == PdfName.Type0) listOf(holder) else holder.values().filterIsInstance<PdfDictionary>().flatMap(::fontsIn)

    private fun glyphs(kind: String, written: (Int) -> String) = (0..3).joinToString("", "4 $kind\n", "${kind.replace("begin", "end")}\n") { "${code(0x41 + it)} ${written(37 + it)}\n" }

    private fun sample(layers: String, written: List<String>, objects: List<String>): File = RawPdf.write(
        temp.newFile(), "<</Type/Catalog/Pages 2 0 R$layers>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 100]/Contents 9 0 R/Resources 10 0 R>>",
        *objects.toTypedArray(), RawPdf.stream(written[1]), "<<${written[0]}>>", *written.drop(2).toTypedArray()
    )

    private fun imported(source: File): File {
        val into = PdfSourceParts.empty(temp.newFolder())
        return PdfImportSource.open(source, null, "no pages").use { incoming ->
            into.add(SourcePartPlan.append(into.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, 0))), incoming, NoProgress).file(0).also(RawPdf::assertStrict)
        }
    }

    private fun textOf(file: File): String = PdfDocument(PdfReader(file.path)).use { PdfTextExtractor.getTextFromPage(it.getPage(1)) }

    private fun drawn(file: File): ByteArray {
        val document = MuPdfStart.document(file.path)
        val page = document.loadPage(0)
        val picture = page.toPixmap(Matrix(1f), ColorSpace.DeviceGray, false)
        return picture.samples.also {
            picture.destroy()
            page.destroy()
            document.destroy()
        }
    }

    private fun packed(content: ByteArray, entries: String): String {
        val bytes = ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(content) } }.toByteArray()
        return RawPdf.stream(String(bytes, Charsets.ISO_8859_1), "$entries/Filter/FlateDecode")
    }

    private fun font(type: String = "/Type/Font/Subtype/Type0", encoding: String = "5 0 R", descendants: String = "[6 0 R]", unicode: String = "/Identity-H") =
        "<<$type/BaseFont/Sample/Encoding $encoding/DescendantFonts$descendants/ToUnicode$unicode>>"

    private fun descendant(entries: String = "") = "<</Type/Font/Subtype/CIDFontType2/BaseFont/Sample/CIDSystemInfo<</Registry(Adobe)/Ordering(Identity)/Supplement 0>>$entries>>"

    private fun mapsOf(font: String, table: String, vararg others: String): PdfIdentityMaps? {
        val file = RawPdf.write(
            File(temp.root, "font.pdf"), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R>>", font, packed(table.toByteArray(Charsets.ISO_8859_1), ""), descendant(), *others
        )
        return PdfObjectSource.open(file).use { source ->
            val objects = PdfSourceObjects(source)
            PdfIdentityMaps.of(checkNotNull(objects.dictionary(PdfIndirectReference(4))), objects)
        }
    }

    private object NoProgress : PdfProgress {
        override fun advance(units: Int) = Unit
        override fun idle() = Unit
    }

    private companion object {
        const val DESCRIPTOR = "<</Type/FontDescriptor/FontName/Sample/Flags 4/FontBBox[0 0 1000 1000]/ItalicAngle 0/Ascent 1000/Descent 0/CapHeight 1000/StemV 80/FontFile2 8 0 R>>"
    }
}
