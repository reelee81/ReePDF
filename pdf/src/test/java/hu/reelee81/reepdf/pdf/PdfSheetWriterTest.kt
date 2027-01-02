package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfIndirectReference
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import hu.reelee81.reepdf.core.NupBox
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfSheetWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class Form(val content: String, val dictionary: PdfDictionary)

    private class Sheet(val content: String, val forms: List<Form>, val page: PdfDictionary, val text: String)

    private val opened = ArrayList<PdfDocument>()

    @After
    fun closeSheets() = opened.forEach(PdfDocument::close)

    @Test
    fun theVisibleBoxIsWhatBothBoxesShowAndABadOneIsReplaced() {
        val whole = NupBox(0f, 0f, 200f, 300f)
        val letter = NupBox(0f, 0f, 612f, 792f)
        val expected = mapOf(
            "/MediaBox[0 0 200 300]" to whole,
            "/MediaBox[210 320 10 20]" to NupBox(10f, 20f, 200f, 300f),
            "/MediaBox[0 0 200 300]/CropBox[50 60 900 100]" to NupBox(50f, 60f, 150f, 40f),
            "/MediaBox[0 0 200 300]/CropBox[900 100 50 -60]" to NupBox(50f, 0f, 150f, 100f),
            "/MediaBox[0 0 200 300]/CropBox[300 0 400 100]" to whole,
            "/MediaBox[0 0 200 300]/CropBox[0 0 0 100]" to whole,
            "/MediaBox[0 0 200 300]/CropBox[0 0 (a) 100]" to whole,
            "/MediaBox[0 0 200 300]/CropBox[0 0 100 100 5]" to whole,
            "/MediaBox[0 0 200 300]/CropBox[0 0 (a) 100 100]" to whole,
            "/MediaBox[0 0 0 300]" to letter,
            "/MediaBox[0 0 200]" to letter,
            "" to letter
        )

        for ((boxes, box) in expected) assertEquals(boxes, box, TestSheets.shownBox(source("<</Type/Page/Parent 2 0 R$boxes>>", "null")))
    }

    @Test
    fun aForeignPageIsOneFormWhateverItDraws() {
        val contents = listOf(
            "", "/X0 Do", "q 2 0 0 2 10 20 cm /X0 Do Q", "1 0 0 rg 0 0 10 10 re f /X0 Do /X0 Do", "/Im0 Do", "/X0 Do BT 0 Tc ET", "/Nothing Do", "/X0 Do 5", "0 0 10 10 re /X0 Do f", "/X0 Do Q",
            "BI /W 1 /H 1 /BPC 8 /CS /G ID x EI", "/X0 Do " + "[".repeat(100_000)
        )
        for (content in contents) for (isWholeSheet in listOf(true, false)) {
            val sheet = sheetOf(page(), stream(content), isWholeSheet = isWholeSheet)
            assertEquals(content.take(50), listOf(content), sheet.forms.map { it.content })
            assertEquals("q\n1 0 0 1 0 0 cm\n/ReePDF1 Do\n$END", sheet.content)
        }
        assertEquals("[10.0 20.0 110.0 150.0 ]", "${sheetOf(page("/CropBox[10 20 110 150]"), stream("/X0 Do")).forms.single().dictionary.getAsArray(PdfName.BBox)}")
    }

    @Test
    fun aSheetOfOurOwnIsTakenApartAndKeepsEveryByteOfIt() {
        val drawn = "q\n0.80000 0 0 .8 +30 40.10 cm\n/A Do\n0 0 m\nn\nBT\nET\nQ\n0 0 0 RG\n1 w\n5 5 50 50 re\nS\nq 1 0 0 1 0 0 cm /X0 Do Q\n"
        val sheet = own(drawn, box = "/CropBox[10 20 110 150]", matrix = HALF)

        assertEquals("q\n0.5 0 0 0.5 7 8 cm\n10 20 100 130 re W n\n${drawn.replace("/X0", "/ReePDF2").replace("/A", "/ReePDF1")}\n$END", sheet.content)
        assertEquals(listOf("BT 0 Tc ET /B Do", "0 g"), sheet.forms.map { it.content })
        val twice = own("/X0 Do /A Do /X0 Do")
        assertEquals("one name for one part, in the order of the drawing", "/ReePDF1 Do /ReePDF2 Do /ReePDF1 Do", inBox(twice))
        assertEquals(listOf("0 g", "BT 0 Tc ET /B Do"), twice.forms.map { it.content })
    }

    @Test
    fun onlyWhatWeHaveWrittenOurselvesIsTakenApart() {
        val content = "/A Do /X0 Do"
        fun isTakenApart(entries: String, contents: String = "4 0 R", isWholeSheet: Boolean = false, drawn: String = content): Boolean {
            val sheet = sheetOf(page(entries, PARTS, contents), stream(drawn), wrapper("BT 0 Tc ET /B Do", resources = "/Font<<>>"), stream("q\n"), stream("BT\nET\nQ\n/X0 Do"), isWholeSheet = isWholeSheet)
            assertTrue("something is placed", sheet.forms.isNotEmpty())
            return sheet.forms.size > 1
        }
        fun record(length: Int, more: String = "") = "/PieceInfo ${piece("/Base<</Streams 1/Length $length>>$more")}"
        val edited = "[8 0 R 4 0 R 9 0 R]"
        val added = "q\n".length + "BT\nET\nQ\n/X0 Do".length

        assertTrue(isTakenApart(record(content.length)))
        for (length in listOf(content.length - 1, content.length + 1, 0)) assertFalse("another program has changed it: $length", isTakenApart(record(length)))
        assertFalse("another program has added to it", isTakenApart(record(content.length), "[4 0 R 8 0 R]"))
        assertFalse("nobody has told how much is ours", isTakenApart(record(content.length), edited))
        assertTrue("the editor has told it", isTakenApart(record(content.length, "/Added $added"), edited))
        for (wrong in listOf(added - 1, added + 1)) assertFalse("$wrong", isTakenApart(record(content.length, "/Added $wrong"), edited))
        for (entries in listOf("", "/PieceInfo<<>>", "/PieceInfo ${piece("/OwnRotate 90")}", "/PieceInfo ${piece("/Base<<>>")}", "/PieceInfo ${piece("/Base<</Length(a)>>")}")) assertFalse(entries, isTakenApart(entries))
        assertTrue("its content stands in a form of ours", isTakenApart("/PieceInfo ${piece("/ContentForm 6 0 R")}"))
        assertFalse("the form of another page", isTakenApart("/PieceInfo ${piece("/ContentForm 8 0 R")}"))
        assertFalse("there is nothing in it", isTakenApart(record(0), "null"))
        for (drawn in listOf("1 w", "/A Do /Missing Do", "/A Do /Null Do", "/A Do BT /F0 9 Tf ET")) assertFalse(drawn, isTakenApart(record(drawn.length), drawn = drawn))
    }

    @Test
    fun whatAnotherProgramAddsToTheListOfASheetKeepsItsMeaning() {
        fun sheet(list: String) = sheetOf(page("/PieceInfo ${piece("/Base<</Streams 1/Length 6>>")}", "$PARTS$list"), stream("/X0 Do"), wrapper("1 w")).forms.single()

        for (spaces in listOf("<</DefaultRGB[/CalRGB<</WhitePoint[1 1 1]>>]>>", "<</DefaultGray/DeviceGray>>", "<</DefaultCMYK/DeviceCMYK>>", "9 0 R")) {
            val whole = sheet("/ColorSpace $spaces")
            assertEquals("the colors of the whole sheet depend on it: $spaces", "/X0 Do", whole.content)
            assertTrue(spaces, whole.dictionary.getAsDictionary(PdfName.Resources).containsKey(PdfName.ColorSpace))
        }
        for (list in listOf("", "/ProcSet[/PDF]", "/Font<</F0<<>>>>", "/ExtGState<</G0<<>>>>", "/Pattern<<>>", "/Shading<<>>", "/Properties<<>>")) assertEquals("nobody asks for it: $list", "0 g", sheet(list).content)
    }

    @Test
    fun aSheetInItsOldPlaceIsTheSameSheet() {
        val drawn = "q 0.5 0 0 0.5 0 0 cm /ReePDF1 Do Q q /ReePDF2 Do Q\n"
        val (box, parts) = "/MediaBox[0 0 595 842]" to "/XObject<</ReePDF1 6 0 R/ReePDF2 7 0 R>>"
        fun placed(box: String, matrix: DoubleArray = IDENTITY, isWholeSheet: Boolean = true) = sheetOf(
            "<</Type/Page/Parent 2 0 R$box/Resources<<$parts>>/Contents 4 0 R/PieceInfo ${piece("/Base<</Streams 1/Length ${drawn.length}>>")}>>",
            stream(drawn), wrapper("BT 0 Tc ET", resources = "/Font<<>>"), matrix = matrix, isWholeSheet = isWholeSheet
        ).content

        assertEquals(drawn, placed(box))
        val framed = { matrix: String, clip: String -> "q\n${matrix}cm\n${clip}re W n\n$drawn\n$END" }
        assertEquals("moved", framed("1 0 0 1 0 0.000001 ", "0 0 595 842 "), placed(box, matrix = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.000001)))
        assertEquals("cropped", framed("1 0 0 1 0 0 ", "0 0 595 841 "), placed("$box/CropBox[0 0 595 841]"))
        assertEquals("of another size", framed("1 0 0 1 0 0 ", "0 0 842 595 "), placed("/MediaBox[0 0 842 595]"))
        assertEquals("beside others", framed("1 0 0 1 0 0 ", "0 0 595 842 "), placed(box, isWholeSheet = false))
        val moved = sheetOf("<</Type/Page/Parent 2 0 R$box/Resources<<$parts>>/Contents 4 0 R/PieceInfo ${piece("/ContentForm 6 0 R")}>>", stream(drawn), wrapper("1 w"))
        assertEquals("an edited page may leave something open", framed("1 0 0 1 0 0 ", "0 0 595 842 "), moved.content)
    }

    @Test
    fun aSheetIsTakenApartUpToFourMegabytes() {
        val limit = 4 * 1024 * 1024
        for ((size, forms) in mapOf(limit - 1 to "0 g", limit to "/X0 Do")) assertEquals("$size", forms, own("/X0 Do".padEnd(size)).forms.single().content.trimEnd())
    }

    @Test
    fun theGroupOfAnEarlierSheetGoesToASheetOfItsOwnOnly() {
        val group = "/Group<</S/Transparency/CS/DeviceRGB/I true>>"
        val alone = own("/X0 Do", group)
        val beside = own("/X0 Do", group, isWholeSheet = false)

        assertEquals(PdfName.DeviceRGB, alone.page.getAsDictionary(PdfName.Group).getAsName(PdfName.CS))
        assertEquals(listOf("0 g"), alone.forms.map { it.content })
        assertNull(beside.page.get(PdfName.Group))
        assertEquals(PdfName.DeviceRGB, beside.forms.single().dictionary.getAsDictionary(PdfName.Group).getAsName(PdfName.CS))
        assertNull(own("/X0 Do", "/Group null").page.get(PdfName.Group))
        val foreign = sheetOf(page(group), stream("/X0 Do"))
        assertEquals(null to PdfName.DeviceRGB, foreign.page.get(PdfName.Group) to foreign.forms.single().dictionary.getAsDictionary(PdfName.Group).getAsName(PdfName.CS))
        val record = "/PieceInfo ${piece("/Base<</Streams 1/Length 6>>")}"
        for (second in listOf(page(record), page())) {
            assertEquals(listOf(true, false), sheets("[3 0 R 7 0 R]", page("$group$record"), stream("/X0 Do"), second).map { it.page.get(PdfName.Group) != null })
        }
    }

    @Test
    fun aPageThatOnlyPlacesPartsTakesNoOtherOfTheList() {
        val fonts = "/Font<</F0<<>>>>/ExtGState<</G0<<>>>>"
        fun listed(content: String, second: String = wrapper("2 w")): Pair<Set<String>, Set<String>> {
            val list = "/XObject<</X0 6 0 R/Im0 5 0 R/A 7 0 R/B 8 0 R/Null 99 0 R>>"
            val resources = sheetOf(page(resources = "$list$fonts"), stream(content), wrapper("1 w"), second, "<<>>").forms.single().dictionary.getAsDictionary(PdfName.Resources)
            return resources.getAsDictionary(PdfName.XObject).keySet().mapTo(HashSet()) { it.value } to resources.keySet().mapTo(HashSet()) { it.value }
        }
        val all = setOf("X0", "Im0", "A", "B", "Null")
        val categories = setOf("XObject", "Font", "ExtGState")

        for ((content, taken) in mapOf("/A Do" to setOf("A"), "q 2 0 0 2 0 0 cm /B Do Q /Im0 Do /B Do" to setOf("B", "Im0"), "0 0 9 9 re f" to emptySet(), "/Missing Do /A Do" to setOf("A"), "/Null Do" to setOf("Null"))) {
            assertEquals(content, taken to categories, listed(content))
        }
        for (content in listOf("/A Do BT /F0 9 Tf ET", "/G0 gs /A Do", "/X0 Do /Im0 Do /A Do /B Do /Null Do")) assertEquals(content, all to categories, listed(content))
        val bareForm = stream("/A Do", "/Type/XObject/Subtype/Form/BBox[0 0 9 9]")
        assertEquals("a part without a list of its own may ask for any", all to categories, listed("/A Do /B Do", bareForm))
        assertEquals("only what is placed is asked", setOf("A") to categories, listed("/A Do", bareForm))
        for (resources in listOf("9 0 R", "<<>>")) {
            assertEquals(resources, setOf("B") to categories, listed("/B Do", stream("/A Do", "/Type/XObject/Subtype/Form/BBox[0 0 9 9]/Resources $resources")))
        }
    }

    @Test
    fun aListThatIsTakenWholeIsTakenAsItStands() {
        fun listOf(content: String, parts: String): Pair<Boolean, Set<String>> {
            val sheet = sheetOf("<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources 7 0 R/Contents 4 0 R>>", stream(content), "<</XObject<<$parts>>>>")
            val head = sheet.text.lines().single { "/Type/XObject/Subtype/Form/BBox[" in it }
            assertEquals(content, 1, head.split("/Resources").size - 1)
            val dictionary = sheet.forms.single().dictionary
            return (dictionary.get(PdfName.Resources, false) is PdfIndirectReference) to dictionary.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.XObject).keySet().mapTo(HashSet()) { it.value }
        }

        assertEquals("the same list for every page", true to setOf("X0", "Im0"), listOf("/X0 Do /Im0 Do", "/X0 6 0 R/Im0 5 0 R"))
        assertEquals("a text may use anything", true to setOf("X0", "Im0"), listOf("BT 0 Tc ET /F0 9 Tf", "/X0 6 0 R/Im0 5 0 R"))
        assertEquals("one part is not worth it", true to setOf("X0"), listOf("0 0 9 9 re f", "/X0 6 0 R"))
        assertEquals(false to setOf("X0"), listOf("/X0 Do", "/X0 6 0 R/Im0 5 0 R"))
    }

    @Test
    fun whatIsLeftOfACommonListIsWrittenOnce() {
        val colors = (0 until 2_000).joinToString("") { "/C$it/DeviceGray" }
        fun lists(resources: (Int) -> String, vararg common: String): List<PdfDictionary> {
            val pages = List(20) { page(resources = "").replace("/Resources<<>>", "/Resources ${resources(it)}").replace("4 0 R", "${if (it % 2 == 0) 4 else 7} 0 R") }
            val first = 9 + common.size
            val sheets = sheets("[${pages.indices.joinToString(" ") { "${first + it} 0 R" }}]", "null", stream("/X0 Do"), stream("/Im0 Do"), "<</X0 6 0 R/Im0 5 0 R>>", *common, *pages.toTypedArray())
            return sheets.map { it.forms.single().dictionary.getAsDictionary(PdfName.Resources) }
        }
        fun numbers(lists: List<PdfDictionary>, key: PdfName) = lists.map { checkNotNull(it.get(key, false)).let { value -> if (value is PdfIndirectReference) value.objNumber else 0 } }.distinct()

        val common = lists({ "9 0 R" }, "<</XObject 8 0 R/ColorSpace<<$colors>>/Font<</F0 10 0 R>>/ProcSet[/PDF]>>", "<</Type/Font>>")
        val alike = lists({ "<</XObject 8 0 R/ColorSpace<<$colors>>/Font<</F$it<<>>>>>>" })
        for (lists in listOf(common, alike)) {
            assertEquals(1, numbers(lists, PdfName.ColorSpace).size)
            assertTrue(numbers(lists, PdfName.ColorSpace).single() > 0)
            assertEquals(List(20) { if (it % 2 == 0) setOf("X0") else setOf("Im0") }, lists.map { list -> list.getAsDictionary(PdfName.XObject).keySet().mapTo(HashSet()) { it.value } })
            assertEquals(2_000, lists.last().getAsDictionary(PdfName.ColorSpace).size())
        }
        assertEquals(PdfName.Font, common.last().getAsDictionary(PdfName.Font).getAsDictionary(PdfName("F0")).getAsName(PdfName.Type))
        assertEquals("[/PDF ]", "${common.last().getAsArray(PdfName.ProcSet)}")
        assertEquals(20, numbers(alike, PdfName.Font).size)

        val others = (0 until 2_000).joinToString("") { "/N$it 5 0 R" }
        for (lists in listOf("/XObject<</X0 6 0 R/Im0 5 0 R>>/ColorSpace<<$colors>>", "/XObject<</X0 6 0 R$others>>")) {
            val (few, many) = listOf(10, 210).map { count ->
                val kids = (0 until count).joinToString(" ") { "${9 + it} 0 R" }
                val pages = Array(count) { page(resources = "").replace("/Resources<<>>", "/Resources 7 0 R") }
                val file = source(page(resources = ""), stream("/X0 Do"), "<<$lists>>", "null", *pages, pages = "[$kids]")
                TestMemory.allocatedBy { TestSheets.flat(file, temp.newFile(), IDENTITY) }
            }
            assertTrue("a long list costs nothing more on the next pages: ${(many - few) / 200} bytes a page", (many - few) / 200 < 60_000)
        }
    }

    @Test
    fun theLayerOfTheEditorIsMarkedWhereverItStands() {
        val layer = wrapper("0 0 1 rg", layer(), resources = "/Font<<>>")
        fun sheet(data: String, content: String = "/X0 Do /L Do", list: String = "/XObject<</X0 6 0 R/L 7 0 R>>", form: String = layer) = sheetOf(page("/PieceInfo ${piece(data)}", list), stream(content), form)
        val own = sheet("/LayerForm 7 0 R/Base<</Length 12>>")
        val whole = sheet("/LayerForm 7 0 R")
        val moved = sheet("/LayerForm 7 0 R/ContentForm 6 0 R")

        for (taken in listOf(own, moved)) assertEquals(listOf("0 g", "0 0 1 rg"), taken.forms.map { it.content })
        assertEquals(listOf("/X0 Do /L Do"), whole.forms.map { it.content })
        val inside = whole.forms.single().dictionary.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.XObject).getAsStream(PdfName("L"))
        for (marked in listOf(own.forms.last().dictionary, moved.forms.last().dictionary, inside)) {
            val data = checkNotNull(PdfEditProjection.privateData(marked))
            assertEquals(0 to true, data.getAsNumber(PdfName("Source")).intValue() to data.getAsBool(PdfName("Layer")))
            assertEquals(36, data.getAsString(PdfName("Gen")).value.length)
        }
        for (taken in listOf(own, whole, moved)) assertEquals("the page's record and the layer's one", 2, taken.text.split("/PieceInfo").size - 1)
        fun marks(sheet: Sheet) = sheet.text.split("/Source 0").size - 1
        assertEquals(1, marks(sheet("/LayerForm 7 0 R", "BT 0 Tc ET /X0 Do /L Do", form = wrapper("0 0 1 rg", resources = "/Font<<>>"))))
        assertEquals("the layer of another page", 0, marks(sheet("/LayerForm 7 0 R", "/X0 Do", "/XObject<</X0 6 0 R>>")))
        assertEquals("a page without one", 0, marks(sheet("/OwnRotate 90", "/X0 Do /L Do")))
    }

    @Test
    fun aWholePageTakesOnlyWhatIsDrawn() {
        val entries = "/Metadata 7 0 R/PieceInfo<</A<</Private 1>>>>/LastModified(D:2026)/Thumb 7 0 R/Tabs/S/TrimBox[1 1 2 2]/Matrix[5 0 0 5 0 0]"
        val form = sheetOf(page(entries, resources = "/Font<</F0 7 0 R>>"), stream("BT 0 Tc ET"), "<</Type/Font>>").forms.single()

        val keys = setOf("Type", "Subtype", "BBox", "Resources", "Filter", "Length")
        assertEquals(keys, form.dictionary.keySet().map { it.value }.toSet())
        val bare = sheetOf("<</Type/Page/Parent 2 0 R/MediaBox[0.0001 20 110 220]/Contents 4 0 R>>", stream("BT 0 Tc ET"))
        assertEquals(keys, bare.forms.single().dictionary.keySet().map { it.value }.toSet())
        assertEquals("[0.00010 20.0 110.0 220.0 ]", "${bare.forms.single().dictionary.getAsArray(PdfName.BBox)}")
        assertEquals(PdfName.Font, form.dictionary.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.Font).getAsDictionary(PdfName("F0")).getAsName(PdfName.Type))
    }

    @Test
    fun everyReadablePieceOfTheContentIsKept() {
        val packed = deflated((1..400).joinToString("\n") { "$it 0 0 rg" })
        val pieces = arrayOf(
            binary("/Filter/FlateDecode", packed.copyOf(packed.size / 2)), stream("0 0 1 rg"), "null", "<</Not 1>>",
            binary("/Filter[/ASCIIHexDecode/FlateDecode]", hex(deflated("1 g"))), stream("302067>", "/Filter/ASCIIHexDecode"), stream("")
        )
        val content = sheetOf(page(contents = "[7 0 R 8 0 R 9 0 R 10 0 R 99 0 R 11 0 R 12 0 R 13 0 R]"), stream("unused"), *pieces).forms.single().content

        assertTrue(content.take(40), content.startsWith("1 0 0 rg\n2 0 0 rg\n3 0 0 rg\n"))
        assertTrue(content.takeLast(40), content.endsWith(" 0 0 1 rg 1 g 0 g "))
        assertEquals("BT 0 Tc ET", sheetOf(page(contents = "7 0 R"), stream("unused"), "[8 0 R]", stream("BT 0 Tc ET")).forms.single().content)
        for (contents in listOf("99 0 R", "7 0 R", "null", "(a)")) assertEquals(contents, "", sheetOf(page(contents = contents), stream("unused"), "<<>>").forms.single().content)
    }

    @Test
    fun aLargePageIsWrittenBlockByBlockAndStillSharedByItsContent() {
        val large = "BT 0 Tc ET " + "0 0 m 9 9 l S\n".repeat(310_000)
        val file = temp.newFile()
        RawPdf.write(
            file, "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R 4 0 R]/Count 2>>",
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Contents 5 0 R>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Contents[5 0 R]>>", stream(large)
        )
        val out = TestSheets.flat(file, temp.newFile(), IDENTITY)

        PdfDocument(PdfReader(out)).use { pdf ->
            val forms = (1..2).map { pdf.getPage(it).resources.pdfObject.getAsDictionary(PdfName.XObject).getAsStream(PdfName("ReePDF1")) }
            assertTrue("$large\n" == String(forms[0].bytes, Charsets.ISO_8859_1))
            assertEquals(forms[0].indirectReference, forms[1].indirectReference)
        }
    }

    @Test
    fun aSheetRecordsWhereItsPagesStand() {
        val out = TestSheets.flat(source(page("/CropBox[10 20 110 150]"), stream("BT 0 Tc ET")), temp.newFile(), doubleArrayOf(0.123456789, 0.0, 0.0, 0.5, 7.0, 8.0))

        PdfDocument(PdfReader(out)).use { pdf ->
            val page = pdf.getPage(1)
            val base = checkNotNull(PdfEditProjection.privateData(page.pdfObject)).getAsDictionary(PdfName("Base"))
            assertEquals(1, base.getAsNumber(PdfName("Streams")).intValue())
            assertEquals(page.contentBytes.size, base.getAsNumber(PdfName("Length")).intValue())
            assertEquals(listOf("0", "0.123457", "0", "0", "0.5", "7", "8"), base.getAsArray(PdfName("Cells")).map { "$it" })
            assertEquals(36, base.getAsString(PdfName("Gen")).value.length)
            val cell = PdfEditProjection.cells(base).single()
            assertEquals(NupBox(10f, 20f, 100f, 130f) to NupBox(0f, 0f, 595f, 842f), cell.box to cell.slot)
            assertTrue(page.pdfObject.getAsString(PdfName.LastModified).value.startsWith("D:2"))
            assertEquals("${page.mediaBox}", "${page.pdfObject.getAsRectangle(PdfName.TrimBox)}")
            assertNull(pdf.catalog.pdfObject.get(PdfName.OCProperties))
        }
        RawPdf.assertStrict(out)
    }

    @Test
    fun aSheetListsOnlyTheLayerItUses() {
        val file = RawPdf.write(
            temp.newFile(), "<</Type/Catalog/Pages 2 0 R/OCProperties<</OCGs[6 0 R]/D<</Order[6 0 R]>>>>>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>",
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources<</Properties<</M0 6 0 R>>>>/Contents 4 0 R>>", stream("/OC /M0 BDC BT 0 Tc ET EMC"), "null",
            "<</Type/OCG/Name(a)>>"
        )
        PdfDocument(PdfReader(TestSheets.flat(file, temp.newFile(), IDENTITY))).use { pdf ->
            val layers = pdf.catalog.pdfObject.getAsDictionary(PdfName.OCProperties)
            assertEquals(listOf("Visible"), layers.getAsArray(PdfName.OCGs).map { "${(it as PdfDictionary).getAsString(PdfName.Name)}" })
            assertEquals("none of them is off, and none stands in the panel of a reader", 0, layers.getAsDictionary(PdfName.D).size())
        }
    }

    private fun sheetOf(vararg objects: String, matrix: DoubleArray = IDENTITY, isWholeSheet: Boolean = true): Sheet =
        sheets("[3 0 R]", *objects, matrix = matrix, isWholeSheet = isWholeSheet).single()

    private fun sheets(pages: String, vararg objects: String, matrix: DoubleArray = IDENTITY, isWholeSheet: Boolean = true): List<Sheet> {
        val out = TestSheets.flat(source(*objects, pages = pages), temp.newFile(), matrix, isWholeSheet = isWholeSheet)
        RawPdf.assertStrict(out)
        val pdf = PdfDocument(PdfReader(out)).also(opened::add)
        assertEquals("written, but nobody uses it", emptyList<Int>(), TestPdfs.unusedIn(pdf))
        return (1..pdf.numberOfPages).map { number ->
            val page = pdf.getPage(number).pdfObject
            val forms = page.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.XObject)
            val placed = forms.keySet().map { name -> forms.getAsStream(name).let { Form(String(it.bytes, Charsets.ISO_8859_1).removeSuffix("\n"), it) } }
            Sheet(String(pdf.getPage(number).contentBytes, Charsets.ISO_8859_1), placed, page, out.readText(Charsets.ISO_8859_1))
        }
    }

    private fun inBox(sheet: Sheet): String =
        sheet.content.removePrefix("q\n1 0 0 1 0 0 cm\n0 0 200 200 re W n\n").removeSuffix("\n$END")

    private fun own(content: String, entries: String = "", box: String = "", matrix: DoubleArray = IDENTITY, isWholeSheet: Boolean = true): Sheet = sheetOf(
        page("$box$entries/PieceInfo ${piece("/Base<</Streams 1/Length ${content.length}>>")}", PARTS), stream(content), wrapper("BT 0 Tc ET /B Do", resources = "/Font<<>>"),
        matrix = matrix, isWholeSheet = isWholeSheet
    )

    private fun source(vararg objects: String, pages: String = "[3 0 R]"): File =
        RawPdf.write(
            temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids$pages/Count ${pages.split(" 0 R").size - 1}>>", objects[0], objects[1],
            "<</Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceGray/BitsPerComponent 8/Length 1>>\nstream\nx\nendstream",
            stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<<>>"), *objects.drop(2).toTypedArray()
        )

    private fun page(entries: String = "", resources: String = "/XObject<</X0 6 0 R/Im0 5 0 R>>", contents: String = "4 0 R") =
        "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources<<$resources>>/Contents $contents$entries>>"

    private fun wrapper(content: String, entries: String = "", box: String = "[0 0 200 200]", resources: String = "/XObject<</X0 6 0 R>>") =
        stream(content, "/Type/XObject/Subtype/Form/BBox$box$entries" + if ("/Resources" in entries) "" else "/Resources<<$resources>>")

    private fun layer() = "/PieceInfo ${piece("/Layer true/Gen(old)")}/LastModified(D:20260101)"

    private fun piece(entries: String) = "<</hureelee81reepdf<</LastModified(D:20260101)/Private<<$entries>>>>>>"

    private fun stream(content: String, entries: String = "") = RawPdf.stream(content, entries)

    private fun binary(entries: String, content: ByteArray) = RawPdf.stream(String(content, Charsets.ISO_8859_1), entries)

    private fun hex(content: ByteArray) = (content.joinToString("") { "%02X".format(java.util.Locale.ROOT, it) } + ">").toByteArray()

    private fun deflated(content: String): ByteArray {
        val out = ByteArrayOutputStream()
        val block = ByteArray(content.length + 100)
        Deflater().run {
            setInput(content.toByteArray())
            finish()
            out.write(block, 0, deflate(block))
            end()
        }
        return out.toByteArray()
    }

    private companion object {
        const val END = "0 0 m\nn\nBT\nET\nQ\n"
        const val PARTS = "/XObject<</A 7 0 R/X0 6 0 R/Null 99 0 R>>"
        val IDENTITY = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        val HALF = doubleArrayOf(0.5, 0.0, 0.0, 0.5, 7.0, 8.0)
    }
}
