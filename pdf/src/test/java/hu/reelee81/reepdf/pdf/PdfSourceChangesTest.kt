package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Matrix
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfSourceChangesTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun whatAHiddenLayerDrawsStaysHiddenWhereverItStandsAndWhateverIsDoneWithThePage() {
        val resources = "/Resources<</Properties<</P 5 0 R/Q<</Type/OCMD/OCGs[5 0 R 6 0 R]/P/AnyOff>>>>>>"
        val hidden = "/OC /P BDC $RED EMC"
        val mask = "$FORM/Group<</S/Transparency/CS/DeviceGray>>$resources"
        val picture = "/Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceRGB/BitsPerComponent 8"
        val ways = mapOf(
            "on the page" to listOf(NAMED, hidden),
            "in a form" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(hidden, "$FORM$resources")),
            "in a form without lists" to listOf("/XObject<</X 7 0 R>>$NAMED", "/X Do", RawPdf.stream(hidden, FORM)),
            "in a pattern" to listOf("/Pattern<</M 7 0 R>>", "/Pattern cs /M scn $AREA f", RawPdf.stream(hidden, "$PATTERN$resources")),
            "in a mask" to listOf("/ExtGState<</G<</SMask<</S/Luminosity/G 7 0 R>>>>>>", "q /G gs $RED Q", RawPdf.stream("/OC /P BDC 1 g 0 0 100 100 re f EMC", mask)),
            "in a letter" to listOf("/Font<</F 7 0 R>>", "BT /F 1 Tf (a) Tj ET", font(resources), RawPdf.stream("0 0 d0 $hidden")),
            "in a letter of a font written in place" to listOf("/Font<</F${font(resources)}>>", "BT /F 1 Tf (a) Tj ET", "null", RawPdf.stream("0 0 d0 $hidden")),
            "as a letter" to listOf("/Font<</F 7 0 R>>$NAMED", "/OC /P BDC BT 1 0 0 rg /F 40 Tf 40 40 Td (a) Tj ET EMC", font("/Resources<<>>"), RawPdf.stream("1 0 0 0 1 1 d1 0 0 1 1 re f")),
            "as a form" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(RED, "$FORM/OC 5 0 R")),
            "as a form of a membership" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(RED, "$FORM/OC<</Type/OCMD/OCGs[5 0 R]>>")),
            "as a picture" to listOf("/XObject<</X 7 0 R>>", "q 40 0 0 40 40 40 cm /X Do Q", RawPdf.stream("\u00FF\u0000\u0000", "$picture/OC 5 0 R"))
        )
        val wrong = ArrayList<String>()
        for ((way, written) in ways) for (isShown in listOf(false, true)) {
            val properties = if (isShown) "/OCProperties<</OCGs[5 0 R 6 0 R]>>" else PROPERTIES
            val source = sample(written[0], written[1], *written.drop(2).toTypedArray(), properties = properties, kids = "[3 0 R 3 0 R 3 0 R]")
            for ((done, file) in everythingDoneWith(source)) PdfDocument(PdfReader(file.path)).use { pdf ->
                val drawn = (0 until pdf.numberOfPages).map { colors(file, it) }
                if (drawn.any { BLUE_COLOR !in it || (RED_COLOR in it) != isShown }) wrong += "$way, shown: $isShown, $done: ${drawn.map { RED_COLOR in it }}"
                if ((if (isShown) "Visible" else "Hidden") !in layersIn(pdf)) wrong += "$way, shown: $isShown, $done: only ${layersIn(pdf)}"
            }
        }
        assertEquals("${wrong.size} wrong", emptyList<String>(), wrong)
    }

    private fun everythingDoneWith(source: File): Map<String, File> {
        val done = LinkedHashMap<String, File>()
        fun keep(what: String, file: File) = file.copyTo(File(temp.root, "$what.pdf"), overwrite = true).also { done[what] = it }

        var parts = parts(source)
        keep("imported", parts.file(0))
        parts = parts.write(SourcePartPlan(listOf(SourcePartPlan.Part.Write(0, listOf(SourcePartPlan.Piece.Pages(1, 2), SourcePartPlan.Piece.Pages(0, 0))))), 1, NoProgress)
        keep("rearranged", parts.file(0))
        for (round in 1..2) {
            parts = parts.write(SourcePartPlan.rewritePages(parts.layout, setOf(1)), 1, NoProgress, onCopied = { _, _, _ -> })
            keep("edited $round", parts.file(0))
        }
        val sheets = File(temp.root, "sheets.pdf")
        val config = NupConfig(rows = 1, cols = 1, marginMm = 0, isLandscape = false, drawFrame = false, scaleIndividually = true, fitIndividually = false)
        PdfNupBuilder.build(parts, sheets, config, IntArray(3), IntArray(3) { 5 }, emptyMap(), { NoProgress })
        keep("laid out", sheets)
        PdfPageExtract.write(sheets, 2, File(temp.root, "single.pdf"))
        keep("taken out for signing", File(temp.root, "single.pdf"))
        val saved = File(temp.root, "packed.pdf")
        PdfObjectSource.open(sheets).use { sheet ->
            PdfDocumentWriter(saved, packed = true).use { target ->
                val copier = PdfPageCopier(sheet, target, sharing = null)
                sheet.pages.indices.forEach(copier::copyPage)
                target.finish()
            }
        }
        keep("imported again", parts(keep("saved", saved)).file(0))
        for (what in done.keys - setOf("edited 1", "edited 2", "taken out for signing")) RawPdf.assertStrict(done.getValue(what))
        return done
    }

    @Test
    fun everyLayerBecomesOneOfTwoOfOurs() {
        val layers = mapOf(
            "6 0 R" to false, "5 0 R" to true, "<</Type/OCG/Name(In place)/Usage<</Print<</PrintState/OFF>>>>>>" to false, "<</Name(No type)/Usage<</Print<</PrintState/OFF>>>>>>" to false, "<</Type/OCG/Intent/Design>>" to false,
            "<</Type/OCMD/OCGs 5 0 R>>" to true, "<</Type/OCMD/OCGs[5 0 R]>>" to true, "<</Type/OCMD/OCGs 5 0 R/P/AllOff>>" to false, "<</Type/OCMD/OCGs[5 0 R 6 0 R]>>" to false, "<</Type/OCMD/OCGs[6 0 R]/P/AllOff>>" to true, "<</Type/OCMD/OCGs[5 0 R]/P/AllOff>>" to false,
            "<</Type/OCMD/VE[/Not 6 0 R]>>" to true, "<</Type/OCMD/VE[/Not 5 0 R]>>" to false, "<</Type/OCMD/VE[/And[/Not[/Or 5 0 R]]]>>" to false, "<</Type/OCMD/VE 8 0 R>>" to false, "<</Type/OCMD/P/AllOff>>" to false, "<</Type/OCMD/OCGs[]/P/AllOff>>" to false,
            "<</OCGs 5 0 R/P/AllOn>>" to false, "<</Name(Off, no type)>>" to false, "12 0 R" to true, "13 0 R" to false, "15 0 R" to true, "16 0 R" to false, "<</Name(No type)/Usage 14 0 R>>" to false, "<</Type 9 0 R/OCGs 5 0 R>>" to true, "<</Type 9 0 R/OCGs 5 0 R/P/AllOff>>" to false, "10 0 R" to false, "11 0 R" to false
        ) + listOf("View", "Export", "Zoom", "Language", "User", "CreatorInfo", "PageElement").associate { "<</Name(No type)/Usage<</$it<<>>>>>>" to false }
        val others = arrayOf("[/Or 5 0 R 6 0 R]", "/OCMD", "<</Type/OCMD/OCGs[5 0 R 6 0 R]/P/AnyOff>>", "<</Type/OCG/Usage<</View<</ViewState/OFF>>>>/Intent[/View]>>", "<</Name(Off, no type)>>", "<</Off/NoLayer>>", "<</Print<</PrintState/OFF>>>>", RawPdf.stream("", "/Type/OCG/Name(Off)"), "<</Usage<</Print<</PrintState/OFF>>>>>>")
        val noLayers = setOf("13 0 R", "<</Name(Off, no type)>>")
        for ((layer, isHidden) in layers) {
            val places = mapOf(
                "on the page" to listOf("/Properties<</P $layer>>", "/OC /P BDC $RED EMC", "null"), "between two others" to listOf("/Properties<</A $layer/P $layer/Z $layer>>", "/OC /P BDC $RED EMC", "null"), "in a list of its own" to listOf("/Properties 7 0 R", "/OC /P BDC $RED EMC", "<</P $layer>>"),
                "in a form" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream("/OC /P BDC $RED EMC", "$FORM/Resources<</Properties<</P $layer>>>>")), "of a form" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(RED, "$FORM/OC $layer")),
                "in a pattern" to listOf("/Pattern<</M 7 0 R>>", "/Pattern cs /M scn $AREA f", RawPdf.stream("/OC /P BDC $RED EMC", "$PATTERN/Resources<</Properties<</P $layer>>>>"))
            )
            for ((place, written) in places) for (properties in listOf(UNTYPED_PROPERTIES, "")) {
                val file = imported(sample(written[0], written[1], written[2], *others, properties = properties))
                val colors = if (isHidden && properties.isNotEmpty()) setOf(WHITE, BLUE_COLOR) else setOf(WHITE, BLUE_COLOR, RED_COLOR)
                assertEquals("$layer $place $properties", colors, drawn(file, 0).toSet())
                assertEquals("$layer $place $properties", "", leftoversIn(file))
                val isListed = properties.isNotEmpty()
                val ours = if (layer in noLayers || layer == "12 0 R" && !isListed) emptySet() else setOf(if (isHidden && isListed) "Hidden" else "Visible")
                if (layer != "<</OCGs 5 0 R/P/AllOn>>") assertEquals("$layer $place $properties", ours, PdfDocument(PdfReader(file.path)).use(::layersIn))
            }
        }
    }

    @Test
    fun aLayerMayBeginInOneStreamOfThePageAndEndInAnother() {
        val (begin, end) = listOf("$BLUE /OC /P BDC", "$RED EMC").map(RawPdf::stream)
        for (contents in listOf("[4 0 R 7 0 R]", "8 0 R", "[4 0 R 99 0 R 9 0 R]")) {
            val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents $contents/Resources<<$NAMED>>>>"
            val source = RawPdf.write(File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", page, begin, *LAYERS, end, "[4 0 R 7 0 R]", "7 0 R")
            assertEquals(contents, setOf(WHITE, BLUE_COLOR), drawn(imported(source), 0).toSet())
        }
    }

    @Test
    fun whatAPageShowsIsAStreamWhateverItCallsItself() {
        for (content in listOf("", RED)) {
            val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources<<$NAMED>>>>"
            val file = imported(RawPdf.write(File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", page, RawPdf.stream(content, "/Type/OCG/Name(Off)"), *LAYERS))
            PdfDocument(PdfReader(file.path)).use { pdf -> assertEquals(content, checkNotNull(pdf.getPage(1).pdfObject.getAsStream(PdfName.Contents)).bytes.decodeToString().trim()) }
        }
    }

    @Test
    fun aPictureOrAFormKeepsItsDataWhereOnlyItsEntriesChange() {
        val layers = listOf("6 0 R", "<</Type/OCMD/OCGs 6 0 R>>", "<</Type/OCMD/OCGs[6 0 R]>>", "<</Type/OCG/Usage<</Print<</PrintState/OFF>>>>>>")
        val filters = mapOf(
            "" to "/FlateDecode", "/Filter/DCTDecode" to "/DCTDecode", "/Filter[/ASCIIHexDecode/DCTDecode]" to "[/ASCIIHexDecode /DCTDecode ]", "/Filter/JPXDecode" to "/JPXDecode", "/Filter[/Crypt/DCTDecode]" to "[/DCTDecode ]",
            "/Filter 9 0 R/DecodeParms<</K 1>>" to "/DCTDecode", "/Filter 5/DecodeParms<</L 1>>" to "/FlateDecode"
        )
        for (kind in listOf("/Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceRGB/BitsPerComponent 8", FORM)) for (layer in layers) for ((filter, kept) in filters) for (size in listOf(9, 100_000)) {
            val data = "1 2 3 4 m".repeat(size / 9)
            val file = imported(sample("/XObject<</X 7 0 R>>", "", RawPdf.stream(data, "$kind/OC $layer$filter"), "null", "/DCTDecode"))
            PdfDocument(PdfReader(file.path)).use { pdf ->
                val part = pdf.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject).getAsStream(PdfName("X"))
                assertEquals("$layer $filter", kept, "${part.get(PdfName.Filter)}")
                assertEquals("$layer $filter", data, String(part.getBytes(kept == "/FlateDecode"), Charsets.ISO_8859_1))
                assertEquals("$layer $filter", "/K 1" in filter, part.containsKey(PdfName.DecodeParms))
            }
            assertEquals("$layer $filter", "", leftoversIn(file))
        }
    }

    private class Place(val lists: Map<String, String>, val content: String, val holder: String = "null", val again: String = "", val isHiding: Boolean = false, val part: (layer: String) -> String)

    private fun listsOf(lists: Map<String, String>, entry: (String) -> String) = entry(lists.entries.joinToString("", "<<", ">>") { (category, entries) -> "/$category${entry("<<$entries>>")}" })

    @Test
    fun aLayerCountsOnlyWhereAPartIsDrawnByItsName() {
        val picture = "/Type/XObject/Subtype/Image/Height 1"
        val red = RawPdf.stream("\u00FF\u0000\u0000", "$picture/Width 1/ColorSpace/DeviceRGB/BitsPerComponent 8%s")
        val drawnPicture = "q 40 0 0 40 40 40 cm /Part Do Q"
        fun mask(kind: String) = Place(mapOf("ExtGState" to "/Part<</SMask<</S/$kind/G 7 0 R>>>>"), "q /Part gs $RED Q", again = "q 1 0 0 1 -45 -45 cm /Again Do Q") {
            RawPdf.stream("1 g 50 50 20 20 re f", "$FORM/Group<</S/Transparency/CS/DeviceGray>>$it")
        }
        val places = mapOf(
            "a form" to Place(mapOf("XObject" to "/Part 7 0 R"), "/Part Do", again = "q 1 0 0 1 -35 10 cm /Again Do Q", isHiding = true) { RawPdf.stream(RED, FORM + it) },
            "a picture" to Place(mapOf("XObject" to "/Part 7 0 R"), drawnPicture, again = "q 9 0 0 9 5 5 cm /Again Do Q", isHiding = true) { red.replace("%s", it) },
            "a mask" to mask("Luminosity"), "a mask of opacity" to mask("Alpha"),
            "the mask of a picture" to Place(mapOf("XObject" to "/Part 8 0 R"), drawnPicture, red.replace("%s", "/SMask 7 0 R"), "q 9 0 0 9 5 5 cm /Again Do Q") { RawPdf.stream("\u00FF\u0000", "$picture/Width 2/ColorSpace/DeviceGray/BitsPerComponent 8$it") },
            "the stencil of a picture" to Place(mapOf("XObject" to "/Part 8 0 R"), drawnPicture, red.replace("%s", "/Mask 7 0 R"), "q 0 1 0 rg 9 0 0 9 5 5 cm /Again Do Q") { RawPdf.stream("@", "$picture/Width 2/ImageMask true/BitsPerComponent 1$it") },
            "a letter" to Place(mapOf("Font" to "/Part 8 0 R"), "BT 1 0 0 rg /Part 40 Tf 40 40 Td (a) Tj ET", font("/Resources<<>>", glyph = 7)) { RawPdf.stream("1 0 0 0 1 1 d1 0 0 1 1 re f", it) },
            "a pattern" to Place(mapOf("Pattern" to "/Part 7 0 R"), "q /Pattern cs /Part scn $AREA f Q") { RawPdf.stream(RED, "$PATTERN/Resources<<>>$it") }
        )
        val holders = mapOf(
            "the page" to Triple("", "", ""), "a form" to Triple("XObject", "/Holder Do", FORM), "a form without lists" to Triple("XObject", "/Holder Do", FORM), "a pattern" to Triple("Pattern", "q /Pattern cs /Holder scn 0 0 100 100 re f Q", PATTERN),
            "a letter of its own" to Triple("Font", "BT /Holder 1 Tf (a) Tj ET", "")
        )
        val wrong = ArrayList<String>()
        for ((name, place) in places) for ((holder, drawing) in holders) for (way in 0..3) for (layer in listOf("", "/OC 5 0 R", "/OC 6 0 R", "/OC<</Type/OCMD/OCGs[5 0 R]>>")) for (isMixed in listOf(false, true)) {
            val isAgain = isMixed && place.again.isNotEmpty()
            val others = ArrayList<String>()
            fun entry(value: String): String {
                if (way == 0) return value
                others += if (way == 3) RawPdf.stream("", value.removeSurrounding("<<", ">>")) else value
                if (way == 2) others += "${10 + others.size} 0 R"
                return " ${10 + others.size} 0 R"
            }
            val content = listOfNotNull(place.content, place.again.takeIf { isAgain }, "/OC /P BDC 0 1 1 rg 70 5 9 9 re f EMC".takeIf { isMixed }).joinToString(" ")
            val lists = place.lists + (if (isAgain) mapOf("XObject" to place.lists["XObject"].orEmpty() + "/Again 7 0 R") else emptyMap()) + (if (isMixed) mapOf("Properties" to "/P 5 0 R") else emptyMap())
            val own = if (holder == "the page") "" else "/$holder"
            val isBare = holder == "a form without lists"
            val (category, call, entries) = drawing
            val named = mapOf(category to "/Holder 9 0 R")
            val page = when {
                own.isEmpty() -> lists
                isBare -> lists + ("XObject" to lists["XObject"].orEmpty() + "/Holder 9 0 R")
                else -> named
            }
            val resources = if (isBare || own.isEmpty()) "" else "/Resources${listsOf(lists, ::entry)}"
            val (held, letter) = if (category == "Font") font(resources, glyph = 10) to RawPdf.stream("0 0 d0 $content") else (if (own.isEmpty()) "null" else RawPdf.stream(content, entries + resources)) to "null"
            val source = RawPdf.write(
                File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources${listsOf(page, ::entry)}>>",
                RawPdf.stream("$BLUE ${if (own.isEmpty()) content else call}"), *LAYERS, place.part(layer), place.holder, held, letter, *others.toTypedArray()
            )
            val drawn = drawn(source, 0)
            val isHidden = place.isHiding && "5 0 R" in layer
            assertEquals("the sample: $name in $holder, way $way $layer", !isHidden, RED_COLOR in drawn)
            val result = runCatching { imported(source).let { file -> (if (!drawn.contentEquals(drawn(file, 0))) "drawn otherwise " else "") + leftoversIn(file) } }.getOrElse { "$it" }
            if (result.isNotEmpty()) wrong += "$name in $holder, way $way $layer${if (isMixed) ", mixed" else ""}: $result"
        }
        assertEquals("${wrong.size} wrong", emptyList<String>(), wrong)
    }

    @Test
    fun aPartMayHaveAnyName() {
        val names = listOf(
            "Type", "Subtype", "Usage", "Intent", "OCGs", "VE", "P", "Encoding", "ToUnicode", "DescendantFonts", "CharProcs", "PatternType", "Resources", "XObject", "Font", "SMask", "G", "Group", "OC", "Kids", "Parent"
        )
        val shading = "<</ShadingType 1/ColorSpace/DeviceRGB/Domain[0 100 0 100]/Function"
        val function = "/FunctionType 4/Domain[0 100 0 100]/Range[0 1 0 1 0 1]"
        val inside = "/OC /P BDC $RED EMC $GREEN"
        val beside = "1 1 0 rg 70 5 9 9 re f"
        val group = "/Group<</S/Transparency/CS/DeviceGray>>"
        class Kind(val category: String, val call: String, val part: (lists: String) -> String, val other: String, val streams: List<String> = emptyList(), val entries: String = "")
        val kinds = listOf(
            Kind("XObject", "/%s Do", { RawPdf.stream(inside, FORM + it) }, RawPdf.stream(beside, FORM)), Kind("Pattern", "q /Pattern cs /%s scn 0 0 100 100 re f Q", { RawPdf.stream(inside, PATTERN + it) }, RawPdf.stream(beside, "$PATTERN/Resources<<>>")),
            Kind("ExtGState", "q /%s gs 1 0 1 rg 0 0 100 100 re f Q", { "<</SMask<</S/Luminosity/G 9 0 R>>>>" }, "<</SMask<</S/Luminosity/G 10 0 R>>>>", listOf("/OC /P BDC 1 g $AREA f EMC 1 g 40 5 20 20 re f", "1 g 70 5 9 9 re f"), FORM + group),
            Kind("Font", "BT /%s 1 Tf (a) Tj ET", { font(it, glyph = 9) }, font("/Resources<<>>", glyph = 10), listOf("0 0 d0 $inside", "0 0 d0 $beside")),
            Kind("ColorSpace", "q /%s cs 0 1 0 scn 40 5 20 20 re f Q", { "/DeviceRGB" }, "/DeviceRGB"), Kind("Shading", "q 40 5 20 20 re W n /%s sh Q", { "$shading 9 0 R>>" }, "$shading 10 0 R>>", listOf("{pop pop 0 1 0}", "{pop pop 1 1 0}"), function),
            Kind("Properties", "/OC /%s BDC $GREEN EMC", { "<</Type/OCG/Name(Third)>>" }, "6 0 R")
        )
        val wrong = ArrayList<String>()
        for (kind in kinds) for (name in names) for (way in 0..3) {
            val lists = if (way % 2 == 0) "/Resources<<$NAMED>>" else ""
            val others = kind.streams.mapIndexedTo(ArrayList()) { index, content -> RawPdf.stream(content, kind.entries + lists.takeIf { index == 0 && kind.category == "ExtGState" }.orEmpty()) }
            fun entry(value: String): String {
                if (way == 0) return value
                others += if (way == 3) RawPdf.stream("", value.removeSurrounding("<<", ">>")) else value
                if (way == 2) others += "${8 + others.size} 0 R"
                return " ${8 + others.size} 0 R"
            }
            val named = (listOf(name to 7) + listOf("P", "Intent", "Plain").filter { it != name }.map { it to 8 })
            val content = named.joinToString(" ") { (called) -> kind.call.replace("%s", called) }
            val categories = mapOf(kind.category to named.joinToString("") { (called, number) -> "/$called $number 0 R" }) + if (kind.category == "Properties") emptyMap() else mapOf("Properties" to "/P 5 0 R")
            val source = RawPdf.write(
                File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources${listsOf(categories, ::entry)}>>",
                RawPdf.stream("$BLUE $content"), *LAYERS, kind.part(lists), kind.other, *others.toTypedArray()
            )
            val drawn = drawn(source, 0)
            val result = runCatching { imported(source).let { file -> (if (!drawn.contentEquals(drawn(file, 0))) "drawn otherwise " else "") + leftoversIn(file) } }.getOrElse { "$it" }
            if (result.isNotEmpty()) wrong += "${kind.category} /$name, way $way: $result"
        }
        assertEquals("${wrong.size} wrong", emptyList<String>(), wrong)
    }

    private fun font(resources: String, glyph: Int = 8) =
        "<</Type/Font/Subtype/Type3/FontBBox[0 0 100 100]/FontMatrix[1 0 0 1 0 0]/FirstChar 97/LastChar 97/Widths[1]/Encoding<</Differences[97/a]>>/CharProcs<</a $glyph 0 R>>$resources>>"

    private fun sample(resources: String, content: String, vararg others: String, properties: String = PROPERTIES, kids: String = "[3 0 R]"): File = RawPdf.write(
        File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$properties>>", "<</Type/Pages/Kids$kids/Count ${kids.count { it == 'R' }}>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources<<$resources>>>>",
        RawPdf.stream("$BLUE $content"), *LAYERS, *others
    )

    private fun layersIn(pdf: PdfDocument): Set<String> {
        val properties = pdf.catalog.pdfObject.getAsDictionary(PdfName.OCProperties) ?: return emptySet()
        val off = properties.getAsDictionary(PdfName.D).getAsArray(PdfName.OFF)?.map { (it as PdfDictionary).getAsString(PdfName.Name).toUnicodeString() }.orEmpty()
        val listed = properties.getAsArray(PdfName.OCGs).map { (it as PdfDictionary).getAsString(PdfName.Name).toUnicodeString() }
        assertEquals("only the hidden one is off", listed.filter { it == "Hidden" }, off)
        return listed.toSet().also { assertEquals("each of them once", it.size, listed.size) }
    }

    private fun leftoversIn(file: File): String = PdfDocument(PdfReader(file.path)).use { pdf ->
        val dictionaries = (1 until pdf.numberOfPdfObjects).flatMap { dictionariesIn(pdf.getPdfObject(it)) }
        val layers = dictionaries.filter { it.getAsName(PdfName.Type) in setOf(PdfName.OCG, PdfName.OCMD) || (it.get(PdfName.Usage) as? PdfDictionary)?.keySet().orEmpty().any(USES::contains) }
        val others = layers.map { it.getAsString(PdfName.Name)?.toUnicodeString() to (it.keySet() - setOf(PdfName.Type, PdfName.Name)) }.filter { (name, conditions) -> name !in layersIn(pdf) || conditions.isNotEmpty() }
        listOf("unused" to TestPdfs.unusedIn(pdf), "missing" to TestPdfs.missingIn(pdf), "other layers" to others).filter { it.second.isNotEmpty() }.joinToString()
    }

    private fun dictionariesIn(value: PdfObject?): List<PdfDictionary> = when (value) {
        is PdfDictionary -> value.keySet().flatMap { dictionariesIn(value.get(it, false)) } + value
        is PdfArray -> (0 until value.size()).flatMap { dictionariesIn(value.get(it, false)) }
        else -> emptyList()
    }

    private fun drawn(file: File, page: Int): IntArray {
        val document = MuPdfStart.document(file.path)
        val loaded = document.loadPage(page)
        val picture = loaded.toPixmap(Matrix(1f), ColorSpace.DeviceRGB, false)
        val samples = picture.samples
        return IntArray(samples.size / 3) { at -> (0..2).fold(0) { color, index -> color shl 8 or (samples[at * 3 + index].toInt() and 255) } }.also {
            picture.destroy()
            loaded.destroy()
            document.destroy()
        }
    }

    private fun colors(file: File, page: Int): Set<Int> = drawn(file, page).toSet()

    private fun parts(source: File): PdfSourceParts {
        val into = PdfSourceParts.empty(temp.newFolder())
        return PdfImportSource.open(source, null, "no pages").use { incoming ->
            into.add(SourcePartPlan.append(into.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, incoming.pages - 1))), incoming, NoProgress)
        }
    }

    private fun imported(source: File): File = parts(source).file(0).also(RawPdf::assertStrict)

    private object NoProgress : PdfProgress {
        override fun advance(units: Int) = Unit
        override fun idle() = Unit
    }

    private companion object {
        const val PROPERTIES = "/OCProperties<</OCGs[5 0 R 6 0 R]/D<</OFF[5 0 R]>>>>"
        const val UNTYPED_PROPERTIES = "/OCProperties<</OCGs[5 0 R 6 0 R 12 0 R 13 0 R 15 0 R]/D<</OFF[5 0 R 12 0 R 13 0 R 15 0 R]>>>>"
        const val NAMED = "/Properties<</P 5 0 R>>"
        const val FORM = "/Type/XObject/Subtype/Form/BBox[0 0 100 100]"
        const val PATTERN = "/Type/Pattern/PatternType 1/PaintType 1/TilingType 1/BBox[0 0 100 100]/XStep 100/YStep 100"
        const val AREA = "40 40 40 40 re"
        const val RED = "1 0 0 rg $AREA f"
        const val BLUE = "0 0 1 rg 5 5 20 20 re f"
        const val GREEN = "0 1 0 rg 40 5 20 20 re f"
        const val WHITE = 0xFFFFFF
        const val RED_COLOR = 0xFF0000
        const val BLUE_COLOR = 0x0000FF
        val LAYERS = arrayOf("<</Type/OCG/Name(Off)>>", "<</Type/OCG/Name(On)>>")
        val USES = listOf("View", "Print", "Export", "Zoom", "Language", "User", "CreatorInfo", "PageElement").map(::PdfName)
    }
}
