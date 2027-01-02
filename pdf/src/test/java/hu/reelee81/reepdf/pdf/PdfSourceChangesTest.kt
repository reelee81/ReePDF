package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Matrix
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfSourceChangesTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun whatIsHiddenStaysHiddenInEveryPartWhoeverDrawsIt() {
        val first = (System.getProperty("firstSeed") ?: "0").toInt()
        val seeds = (System.getProperty("seeds") ?: "400").toInt()
        val wrong = (first until first + seeds).asSequence().filter { seed ->
            val made = HiddenParts(seed)
            val source = made.write(File(temp.root, "made.pdf"))
            val file = imported(source)
            assertEquals("seed $seed", "", leftoversIn(file))
            (0..1).any { page ->
                val drawn = drawn(file, page)
                differs(made.expected(page), drawn) && differs(drawn(source, page), drawn)
            }
        }
        assertEquals("seeds drawn otherwise", emptyList<Int>(), wrong.take(3).toList())
    }

    @Test
    fun everyPartIsDrawnAsOftenAsInTheSourceHoweverTheyCallEachOther() {
        val first = (System.getProperty("firstSeed") ?: "0").toInt()
        val seeds = (System.getProperty("circles") ?: "100").toInt()
        val form = CircularParts.Kind.FORM
        val others = listOf(CircularParts.Kind.PATTERN, CircularParts.Kind.MASK, CircularParts.Kind.BARE_FONT, CircularParts.Kind.FONT)
        for ((kinds, most) in listOf(listOf(form) to 2, listOf(form) to 4) + others.map { listOf(form, it) to 4 } + listOf((others + form) to 5, CircularParts.Kind.entries.toList() to 6)) {
            val wrong = (first until first + seeds).filter { seed ->
                val made = CircularParts(seed, kinds, most)
                val source = made.write(File(temp.root, "made.pdf"))
                val expected = (0..1).map { page -> paints { made.expected(page) } }
                assertEquals("the sample $seed of $kinds", expected, paintsIn(source, expected))
                paintsIn(imported(source), expected) != expected
            }
            assertEquals("seeds of $kinds drawn otherwise", emptyList<Int>(), wrong.take(3))
        }
    }

    private fun paintsIn(file: File, expected: List<List<Int>?>): List<List<Int>?> =
        PdfDocument(PdfReader(file.path)).use { pdf -> expected.mapIndexed { page, known -> known?.let { paints { CircularParts.Reader(pdf).paintsOf(page) } } } }

    private fun paints(read: () -> List<Int>): List<Int>? = try {
        read()
    } catch (_: CircularParts.Endless) {
        null
    }

    @Test
    fun whatAHiddenLayerDrawsIsMissingWhereverItIsDrawn() {
        val resources = "/Resources<</Properties<</P 5 0 R/Q<</Type/OCMD/OCGs[5 0 R 6 0 R]/P/AnyOff>>>>>>"
        val hidden = "/OC /P BDC $RED EMC"
        val ways = mapOf(
            "in a form" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(hidden, "$FORM$resources")), "in a form without lists" to listOf("/XObject<</X 7 0 R>>$NAMED", "/X Do", RawPdf.stream(hidden, FORM)),
            "in a form whose lists do not know the name" to listOf("/XObject<</X 7 0 R>>$NAMED", "/X Do", RawPdf.stream(hidden, "$FORM/Resources<</Font<<>>/Properties<</R 6 0 R>>>>")),
            "in a pattern" to listOf("/Pattern<</M 7 0 R>>", "/Pattern cs /M scn $AREA f", RawPdf.stream(hidden, "$PATTERN$resources")), "in a pattern without lists" to listOf("/Pattern<</M 7 0 R>>$NAMED", "/Pattern cs /M scn $AREA f", RawPdf.stream(hidden, PATTERN)),
            "in a mask" to listOf("/ExtGState<</G<</SMask<</S/Luminosity/G 7 0 R>>>>>>", "/G gs $RED", RawPdf.stream("/OC /P BDC 1 g 0 0 100 100 re f EMC", "$FORM/Group<</S/Transparency/CS/DeviceGray>>$resources")),
            "as a letter" to listOf("/Font<</F 7 0 R>>$NAMED", "/OC /P BDC BT 1 0 0 rg /F 40 Tf 40 40 Td (a) Tj ET EMC", font("/Resources<<>>"), RawPdf.stream("1 0 0 0 1 1 d1 0 0 1 1 re f")),
            "in a letter" to listOf("/Font<</F 7 0 R>>", "BT /F 1 Tf (a) Tj ET", font(resources), RawPdf.stream("0 0 d0 $hidden")), "in a letter of a font written in place" to listOf("/Font<</F${font(resources)}>>", "BT /F 1 Tf (a) Tj ET", "null", RawPdf.stream("0 0 d0 $hidden")),
            "in a letter of a font in a list of its own" to listOf("/Font 7 0 R", "BT /F 1 Tf (a) Tj ET", "<</F${font(resources)}>>", RawPdf.stream("0 0 d0 $hidden")), "in a letter without lists" to listOf("/Font<</F 7 0 R>>$NAMED", "BT /F 1 Tf (a) Tj ET", font(""), RawPdf.stream("0 0 d0 $hidden")),
            "as a form" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(RED, "$FORM/OC 5 0 R")), "as a form of a membership" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(RED, "$FORM/OC<</Type/OCMD/OCGs[5 0 R]>>")),
            "as a picture" to listOf("/XObject<</X 7 0 R>>", "q 40 0 0 40 40 40 cm /X Do Q", RawPdf.stream("\u00FF\u0000\u0000", "/Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceRGB/BitsPerComponent 8/OC 5 0 R"))
        )
        for ((way, written) in ways) for (isShown in listOf(false, true)) for (isPacked in listOf(false, true)) {
            val others = if (isPacked) written.drop(2).map(::packed) else written.drop(2)
            val file = imported(sample(written[0], written[1], *others.toTypedArray(), properties = if (isShown) "/OCProperties<</OCGs[5 0 R 6 0 R]>>" else PROPERTIES))
            assertEquals("$way, shown: $isShown", if (isShown) setOf(WHITE, BLUE_COLOR, RED_COLOR) else setOf(WHITE, BLUE_COLOR), drawn(file, 0).toSet())
            assertEquals("$way, shown: $isShown", "", leftoversIn(file))
            assertEquals("$way, shown: $isShown", setOf("/ASCIIHexDecode").takeIf { isPacked && (isShown || way == "as a letter") }.orEmpty(), filtersWithParameters(file))
            assertEquals("$way, shown: $isShown", isShown && way == "as a picture", "/Image" in file.readText(Charsets.ISO_8859_1))
        }
    }

    @Test
    fun nothingThatIsKeptAsksForALayerAgain() {
        val layers = mapOf(
            "6 0 R" to false, "5 0 R" to true, "<</Type/OCG/Name(In place)/Usage<</Print<</PrintState/OFF>>>>>>" to false, "<</Name(No type)/Usage<</Print<</PrintState/OFF>>>>>>" to false, "<</Type/OCG/Intent/Design>>" to false,
            "<</Type/OCMD/OCGs 5 0 R>>" to true, "<</Type/OCMD/OCGs[5 0 R]>>" to true, "<</Type/OCMD/OCGs 5 0 R/P/AllOff>>" to false, "<</Type/OCMD/OCGs[5 0 R 6 0 R]>>" to false, "<</Type/OCMD/OCGs[6 0 R]/P/AllOff>>" to true, "<</Type/OCMD/OCGs[5 0 R]/P/AllOff>>" to false,
            "<</Type/OCMD/VE[/Not 6 0 R]>>" to true, "<</Type/OCMD/VE[/Not 5 0 R]>>" to false, "<</Type/OCMD/VE[/And[/Not[/Or 5 0 R]]]>>" to false, "<</Type/OCMD/VE 8 0 R>>" to false, "<</Type/OCMD/P/AllOff>>" to false, "<</Type/OCMD/OCGs[]/P/AllOff>>" to false,
            "<</OCGs 5 0 R/P/AllOn>>" to false, "<</Type 9 0 R/OCGs 5 0 R>>" to true, "<</Type 9 0 R/OCGs 5 0 R/P/AllOff>>" to false, "10 0 R" to false, "11 0 R" to false
        ) + listOf("View", "Export", "Zoom", "Language", "User", "CreatorInfo", "PageElement").associate { "<</Name(No type)/Usage<</$it<<>>>>>>" to false }
        val others = arrayOf("[/Or 5 0 R 6 0 R]", "/OCMD", "<</Type/OCMD/OCGs[5 0 R 6 0 R]/P/AnyOff>>", "<</Type/OCG/Usage<</View<</ViewState/OFF>>>>/Intent[/View]>>")
        for ((layer, isHidden) in layers) {
            val places = mapOf(
                "on the page" to listOf("/Properties<</P $layer>>", "/OC /P BDC $RED EMC", "null"), "in a list of its own" to listOf("/Properties 7 0 R", "/OC /P BDC $RED EMC", "<</P $layer>>"),
                "in a form" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream("/OC /P BDC $RED EMC", "$FORM/Resources<</Properties<</P $layer>>>>")), "of a form" to listOf("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(RED, "$FORM/OC $layer")),
                "in a pattern" to listOf("/Pattern<</M 7 0 R>>", "/Pattern cs /M scn $AREA f", RawPdf.stream("/OC /P BDC $RED EMC", "$PATTERN/Resources<</Properties<</P $layer>>>>"))
            )
            for ((place, written) in places) for (properties in listOf(PROPERTIES, "")) {
                val file = imported(sample(written[0], written[1], written[2], *others, properties = properties))
                val colors = if (isHidden && properties.isNotEmpty()) setOf(WHITE, BLUE_COLOR) else setOf(WHITE, BLUE_COLOR, RED_COLOR)
                assertEquals("$layer $place $properties", colors, drawn(file, 0).toSet())
                assertEquals("$layer $place $properties", "", leftoversIn(file))
            }
        }
    }

    @Test
    fun whatHidesNothingIsNotEvenUnpacked() {
        fun hex(content: String, entries: String = ""): String = packed(RawPdf.stream(content, entries))
        val form = "$FORM/Resources<</Properties<</P 6 0 R>>>>"
        val samples = mapOf(
            "a shown layer" to listOf("/Properties<</P 6 0 R>>", hex("/OC /P BDC $RED EMC"), "null", "null"), "a form on a shown layer" to listOf("/XObject<</X 8 0 R>>", hex("/X Do"), hex(RED, "$FORM/OC 6 0 R"), "null"),
            "a form without lists" to listOf("/XObject<</X 8 0 R>>/Properties<</P 6 0 R>>", hex("/X Do"), hex("/OC /P BDC $RED EMC", FORM), "null"), "a form that needs another one" to listOf("/XObject<</X 8 0 R/Y 9 0 R>>", hex("/X Do"), hex("/Y Do", FORM), hex(RED, form)),
            "a form in a circle" to listOf("/XObject<</X 8 0 R>>", hex("/X Do"), hex("$RED /Y Do", "$FORM/Resources<</XObject<</Y 9 0 R>>>>"), hex("/X Do", "$FORM/Resources<</XObject<</X 8 0 R>>>>")),
            "a hidden one beside it" to listOf("/XObject<</X 8 0 R/Y 9 0 R>>", hex("/X Do"), hex(RED, form), hex("/OC /P BDC $RED EMC", "$FORM/Resources<</Properties<</P 5 0 R>>>>")),
            "a hidden name that nobody uses" to listOf("/XObject<</X 8 0 R>>/Properties<</P 5 0 R>>", hex("/X Do"), hex(RED, "$FORM/Resources<</Properties<</P 5 0 R/Q 6 0 R>>>>"), "null"),
            "a hidden name that is its own" to listOf("/XObject<</X 8 0 R/Y 9 0 R>>/Font<</F 10 0 R>>/Properties<</P 5 0 R>>", hex("/X Do"), hex("$RED /Y Do", "$FORM/Resources<</XObject<</Y 9 0 R>>>>"), hex("BT /F 9 Tf ET", FORM), "<</Type/Font/Subtype/Type1/BaseFont/Courier>>")
        )
        for ((what, written) in samples) {
            val source = RawPdf.write(
                File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 7 0 R/Resources<<${written[0]}>>>>",
                "null", *LAYERS, *written.drop(1).toTypedArray()
            )
            val file = imported(source)
            PdfDocument(PdfReader(file.path)).use { pdf ->
                val streams = (1 until pdf.numberOfPdfObjects).mapNotNull { pdf.getPdfObject(it) as? PdfStream }.filter { it.getAsName(PdfName.Type) != PdfName.XRef }
                assertEquals(what, written.count { "stream" in it }, streams.size)
                assertEquals(what, if (what == "a hidden one beside it") 1 else 0, streams.count { it.getAsName(PdfName.Filter) != PdfName.ASCIIHexDecode })
            }
            assertEquals(what, setOf(WHITE, RED_COLOR), drawn(file, 0).toSet())
        }
    }

    @Test
    fun whatIsNotAskedTakesNoRoom() {
        val (long, large) = listOf(deflated("$RED\n" + "0 g ".repeat(2_000_000)), deflated("x".repeat(8_000_000), "/Type/XObject/Subtype/Image/Width 1000/Height 8000/ColorSpace/DeviceGray/BitsPerComponent 8"))
        val samples = mapOf(
            "a long page" to listOf("/Properties<</P 6 0 R>>", long, "null"),
            "a long page beside a part that hides something of its own" to listOf("/XObject<</X 8 0 R>>", long, RawPdf.stream("/OC /P BDC $RED EMC", "$FORM/Resources<</Properties<</P 5 0 R>>>>")),
            "a long page beside parts that hide nothing" to listOf("/XObject<</A 8 0 R/B 9 0 R>>/Font<</F 10 0 R>>", long, RawPdf.stream("BT /F 9 Tf ET", FORM), RawPdf.stream("/Y Do BT /F 9 Tf ET", "$FORM/Resources<</XObject<</Y 8 0 R>>>>"), "<</Type/Font/Subtype/Type1/BaseFont/Courier>>"),
            "a long form" to listOf("/XObject<</X 8 0 R>>/Properties<</P 6 0 R>>", RawPdf.stream("/X Do"), deflated("$RED\n" + "0 g ".repeat(2_000_000), FORM)),
            "a long form with lists of its own" to listOf("/XObject<</X 8 0 R>>", RawPdf.stream("/X Do"), deflated("$RED\n" + "0 g ".repeat(2_000_000), "$FORM/Resources<</Properties<</P 6 0 R>>>>")),
            "a large picture on a page that hides something" to listOf("/XObject<</X 8 0 R>>/Properties<</P 5 0 R>>", RawPdf.stream("/OC /P BDC $RED EMC /X Do"), large)
        )
        for ((what, written) in samples) {
            val source = RawPdf.write(
                File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 7 0 R/Resources<<${written[0]}>>>>",
                "null", *LAYERS, *written.drop(1).toTypedArray()
            )
            imported(source)
            val taken = TestMemory.allocatedBy { imported(source, isChecked = false) }
            assertTrue("$what takes $taken", taken < 5_000_000)
        }
    }

    @Test
    fun aNameMeansWhatTheNearestListSays() {
        val red = RawPdf.stream("/OC /P BDC $RED EMC", FORM)
        val own = "/Resources<</Properties<</P 5 0 R>>>>"
        val many = (0..10_000).joinToString(" ") { "/A /N$it DP" }
        val mask = "/Group<</S/Transparency/CS/DeviceGray>>"
        val ways = mapOf(
            "the caller's part, hidden by the part between" to listOf("/XObject<</X 7 0 R/Y 8 0 R>>", "/X Do", RawPdf.stream("/Y Do", "$FORM$own"), red),
            "the caller's part, hidden by the pattern between" to listOf("/Pattern<</M 7 0 R>>/XObject<</Y 8 0 R>>", "/Pattern cs /M scn 0 0 100 100 re f", RawPdf.stream("/Y Do", "$PATTERN$own"), red),
            "the caller's part, hidden by the mask between" to listOf("/ExtGState<</G<</SMask<</S/Luminosity/G 7 0 R>>>>>>/XObject<</Y 8 0 R>>", "/G gs $RED", RawPdf.stream("/Y Do", "$FORM$own$mask"), RawPdf.stream("/OC /P BDC 1 g 0 0 100 100 re f EMC", FORM)),
            "the caller's part, hidden by the mask of a separate state" to listOf("/ExtGState<</G 9 0 R>>/XObject<</Y 8 0 R>>", "/G gs $RED", RawPdf.stream("/Y Do", "$FORM$own$mask"), RawPdf.stream("/OC /P BDC 1 g 0 0 100 100 re f EMC", FORM), "<</SMask<</S/Luminosity/G 7 0 R>>>>"),
            "the page's part, hidden by a part farther in" to listOf("/XObject<</X 7 0 R/Z 9 0 R>>", "/X Do", RawPdf.stream("/Y Do", "$FORM/Resources<</XObject<</Y 8 0 R>>>>"), RawPdf.stream("/Z Do", "$FORM$own"), red),
            "its own part, not the caller's" to listOf("/XObject<</X 7 0 R/Y 9 0 R>>$NAMED", "/X Do", RawPdf.stream("/Y Do", "$FORM/Resources<</XObject<</Y 8 0 R>>>>"), red, RawPdf.stream(RED, FORM)),
            "more names than are counted" to listOf("/XObject<</X 7 0 R/Y 8 0 R>>$NAMED", "/X Do", RawPdf.stream("$many /Y Do", "$FORM/Resources<</Font<<>>>>"), red), "more names than are counted on the page" to listOf("/XObject<</Y 8 0 R>>$NAMED", "$many /Y Do", "null", red)
        )
        for ((way, written) in ways) {
            val file = imported(sample(written[0], written[1], *written.drop(2).toTypedArray(), kids = "[3 0 R 3 0 R]"))
            assertEquals("$way, on both pages", List(2) { setOf(WHITE, BLUE_COLOR) }, (0..1).map { drawn(file, it).toSet() })
            assertEquals(way, "", leftoversIn(file))
        }
    }

    @Test
    fun aPartIsChangedForEachOfItsCallers() {
        val parts = arrayOf(RawPdf.stream("/OC /P BDC $RED EMC /OC /Q BDC $GREEN EMC /Y Do", FORM), RawPdf.stream("/OC /R BDC 0 1 1 rg 70 5 9 9 re f EMC", FORM), RawPdf.stream("/OC /R BDC $RED EMC 1 1 0 rg 70 5 9 9 re f", FORM))
        fun page(first: String, second: String, part: String) =
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources<</XObject<</X 7 0 R/Y $part>>/Properties<</P $first/Q $second/R 5 0 R>>>>>>"
        val pages = listOf(page("5 0 R", "6 0 R", "8 0 R"), page("6 0 R", "5 0 R", "8 0 R"), page("5 0 R", "6 0 R", "9 0 R"))
        val expected = listOf(setOf(GREEN_COLOR), setOf(RED_COLOR), setOf(GREEN_COLOR, 0xFFFF00)).map { it + setOf(WHITE, BLUE_COLOR) }
        for (order in listOf(listOf(0, 1, 2), listOf(2, 1, 0), listOf(1, 0, 2))) {
            val source = RawPdf.write(
                File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R 10 0 R 11 0 R]>>", pages[order[0]], RawPdf.stream("$BLUE /X Do"), *LAYERS, *parts, pages[order[1]], pages[order[2]]
            )
            val file = imported(source)
            assertEquals("$order", order.map(expected::get), (0..2).map { drawn(file, it).toSet() })
            assertEquals("$order", "", leftoversIn(file))
        }
    }

    @Test
    fun whatAPartShowsIsNotLostWithWhatItsCallerHides() {
        val (shared, shows) = listOf(RawPdf.stream("/OC /P BDC $RED EMC", FORM), RawPdf.stream("q 1 0 0 1 -35 10 cm /N Do Q", "$FORM/Resources<</Properties<</P 6 0 R>>>>"))
        for (content in listOf("/N Do /X Do", "/X Do /N Do", "/X Do")) {
            val source = sample("/XObject<</N 7 0 R/X 8 0 R/Other 7 0 R>>$NAMED", content, shared, shows)
            val file = imported(source)
            assertEquals(content, false, differs(drawn(source, 0), drawn(file, 0)))
            assertEquals(content, setOf(WHITE, BLUE_COLOR, RED_COLOR), drawn(file, 0).toSet())
        }
    }

    @Test
    fun aPartWithoutListsGetsOnlyTheNamesItUses() {
        for ((spaces, kept) in listOf("" to emptySet(), "/ColorSpace<</DefaultRGB[/ICCBased 10 0 R]/DefaultGray/DeviceGray/DefaultCMYK/DeviceCMYK/S/DeviceGray/Unused/DeviceGray>>" to setOf("DefaultRGB", "DefaultGray", "DefaultCMYK", "S"))) {
            val profile = RawPdf.stream("", "/N 3/Alternate/DeviceRGB")
            val courier = "<</Type/Font/Subtype/Type1/BaseFont/Courier>>"
            val file = imported(sample("/XObject<</X 7 0 R/Y 8 0 R/Z 8 0 R>>/Font<</F 9 0 R>>$spaces$NAMED", "/X Do", RawPdf.stream("/S cs /Y Do", FORM), RawPdf.stream("/OC /P BDC $RED EMC", FORM), courier, profile))
            PdfDocument(PdfReader(file.path)).use { pdf ->
                val lists = pdf.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject).getAsStream(PdfName("X")).getAsDictionary(PdfName.Resources)
                val names = lists.keySet().associate { it.value to lists.getAsDictionary(it).keySet().map(PdfName::getValue).toSet() }
                assertEquals(mapOf("XObject" to setOf("Y")) + (if (kept.isEmpty()) emptyMap() else mapOf("ColorSpace" to kept)), names)
            }
        }
    }

    @Test
    fun whatAPartAsksForThroughAnotherOneCountsToo() {
        val parts = arrayOf(RawPdf.stream("/Y Do", "$FORM/Resources<</XObject<</N 9 0 R>>>>"), RawPdf.stream("/N Do", FORM), RawPdf.stream("/OC /K BDC $RED EMC", FORM))
        val pages = listOf("5 0 R", "6 0 R").map { layer -> "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources<</XObject<</X 7 0 R/Y 8 0 R>>/Properties<</K $layer/P 5 0 R>>>>>>" }
        for (order in listOf(listOf(0, 1), listOf(1, 0))) {
            val source = RawPdf.write(
                File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R 10 0 R]/Count 2>>", pages[order[0]], RawPdf.stream("$BLUE /X Do"), *LAYERS, *parts, pages[order[1]]
            )
            val file = imported(source)
            assertEquals("$order", order.map { if (it == 0) setOf(WHITE, BLUE_COLOR) else setOf(WHITE, BLUE_COLOR, RED_COLOR) }, (0..1).map { drawn(file, it).toSet() })
        }
    }

    @Test(timeout = 60_000)
    fun partsInsideOneAnotherEndHoweverManyTheyAre() {
        fun chain(levels: Int, last: String, inside: (next: Int) -> String) = Array(levels) { if (it == levels - 1) RawPdf.stream(last, FORM) else inside(it + 8) }
        fun named(levels: Int) = (0 until levels).joinToString("", "/XObject<<", ">>$NAMED") { "/X${it + 7} ${it + 7} 0 R" }
        val hidden = "/OC /P BDC $RED EMC $GREEN"
        for (levels in listOf(2, 30, 127, 128, 129, 130, 3_000)) {
            val colors = if (levels <= 30) setOf(WHITE, BLUE_COLOR, GREEN_COLOR) else setOf(WHITE, BLUE_COLOR)
            val samples = mapOf(
                "without lists" to { sample(named(levels), "/X7 Do", *chain(levels, hidden) { RawPdf.stream("/X$it Do", FORM) }) },
                "with lists" to { sample("/XObject<</X 7 0 R>>$NAMED", "/X Do", *chain(levels, hidden) { RawPdf.stream("/X Do", "$FORM/Resources<</XObject<</X $it 0 R>>>>") }) }
            )
            for ((shape, make) in samples) assertEquals("$levels levels $shape", colors, drawn(make().let { onASmallStack { imported(it) } }, 0).toSet())
        }
        val twice = imported(sample(named(40), "/X7 Do", *chain(40, hidden) { RawPdf.stream("/X$it Do /X$it Do", FORM) }))
        assertEquals("twice as many ways at every level", "", leftoversIn(twice))
        val patterns = (0 until 200).joinToString("", "/Pattern<<", ">>$NAMED") { "/X${it + 7} ${it + 7} 0 R" }
        val deep = imported(sample(patterns, "/Pattern cs /X7 scn $AREA f", *Array(200) { RawPdf.stream(if (it == 199) hidden else "/Pattern cs /X${it + 8} scn $AREA f", PATTERN) }))
        assertEquals("patterns", "", leftoversIn(deep))
        assertEquals("patterns", 0, paintsIn(deep, RED))
    }

    private fun onASmallStack(run: () -> File): File {
        var result: Result<File>? = null
        Thread(null, { result = runCatching(run) }, "small", 1L shl 20).apply { start() }.join()
        return checkNotNull(result).getOrThrow()
    }

    @Test
    fun aPageOfSeveralStreamsIsReadAsOne() {
        val (begin, end) = listOf("$BLUE /OC /P BDC", "$RED EMC").map(RawPdf::stream)
        for (contents in listOf("[4 0 R 7 0 R]", "8 0 R", "[4 0 R 99 0 R 9 0 R]")) {
            val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents $contents/Resources<<$NAMED>>>>"
            val source = RawPdf.write(File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", page, begin, *LAYERS, end, "[4 0 R 7 0 R]", "7 0 R")
            assertEquals(contents, setOf(WHITE, BLUE_COLOR), drawn(imported(source), 0).toSet())
        }
    }

    @Test
    fun aPageLooksAsItsSourceWhereverItsContentIsCut() {
        val text = "BT /F 20 Tf 9 Tw 0 1 0 rg 5 60 Td (A B\\) C) Tj [(D E) -300 <46 20 47>] TJ ET % 90 60 9 9 re f\n"
        val content = "$BLUE /OC /P BDC $RED EMC ${text}q 30 0 0 30 60 10 cm BI /W 4 /H 2 /BPC 8 /CS /G ID @P`p@P`p EI Q"
        val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents[4 0 R 7 0 R]/Resources<</Font<</F 8 0 R>>$NAMED>>>>"
        for (place in content.indices) {
            val (first, second) = listOf(content.take(place), content.drop(place)).map(RawPdf::stream)
            val source = RawPdf.write(File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", page, first, *LAYERS, second, "<</Type/Font/Subtype/Type1/BaseFont/Courier>>")
            assertEquals("cut behind ${content.take(place).takeLast(9)}", false, differs(drawn(source, 0), drawn(imported(source), 0)))
        }
    }

    @Test
    fun whatIsChangedForItsCallerIsWrittenOnceUnlessItCanStillBeEdited() {
        for ((info, copies) in listOf("" to 1, "/PieceInfo<</Other<</Private 1>>>>" to 1, "/PieceInfo<</hureelee81reepdf<</Private<</Layer true>>>>>>" to 2)) {
            val part = RawPdf.stream("/OC /P BDC $RED EMC", "$FORM$info")
            val file = imported(sample("/XObject<</X 7 0 R/Y 8 0 R>>$NAMED", "/X Do /Y Do /X Do", part, part))
            PdfDocument(PdfReader(file.path)).use { pdf -> assertEquals(info, copies, (1 until pdf.numberOfPdfObjects).count { (pdf.getPdfObject(it) as? PdfStream)?.getAsName(PdfName.Subtype) == PdfName.Form }) }
            assertEquals(info, "", leftoversIn(file))
        }
    }

    @Test
    fun aPatternHasNoLayerOfItsOwn() {
        val file = imported(sample("/Pattern<</M 7 0 R>>", "/Pattern cs /M scn $AREA f", RawPdf.stream(RED, "$PATTERN/OC 5 0 R/Resources<<>>")))
        assertEquals(setOf(WHITE, BLUE_COLOR, RED_COLOR), drawn(file, 0).toSet())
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

    @Test
    fun theSamePartIsHiddenOnlyForTheCallerWhoseListSaysSo() {
        val layered = RawPdf.stream("/OC /P BDC 0 1 1 rg 5 50 9 9 re f EMC $GREEN", FORM)
        fun caller(layer: Int, place: Int) = RawPdf.stream("q 1 0 0 1 $place $place cm /Between Do Q", "$FORM/Resources<</Properties<</P $layer 0 R>>>>")
        for ((first, second) in listOf(5 to 6, 6 to 5)) {
            val both = RawPdf.stream("/First Do /Second Do", "$FORM/Resources<</XObject<</First 9 0 R/Second 10 0 R>>>>")
            val source = sample("/XObject<</Layered 7 0 R/Between 8 0 R/Both 11 0 R>>/Properties<</P 6 0 R>>", "/Both Do", layered, RawPdf.stream("/Layered Do", FORM), caller(first, 0), caller(second, 30), both)
            val file = imported(source)
            assertEquals("$first", false, differs(drawn(source, 0), drawn(file, 0)))
            assertEquals("$first", "", leftoversIn(file))
        }
    }

    @Test
    fun theSamePartIsHiddenOnlyForThePageWhoseListSaysSo() {
        val part = RawPdf.stream("/OC /P BDC $RED EMC", FORM)
        val pages = listOf("6 0 R", "5 0 R").map { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources<</XObject<</X 8 0 R>>/Properties<</P $it>>>>>>" }
        val source = RawPdf.write(
            File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[3 0 R 7 0 R]/Count 2>>", pages[0], RawPdf.stream("$BLUE /X Do"), *LAYERS, pages[1], part
        )
        val file = imported(source)
        assertEquals(listOf(setOf(WHITE, BLUE_COLOR, RED_COLOR), setOf(WHITE, BLUE_COLOR)), (0..1).map { drawn(file, it).toSet() })
        assertEquals("", leftoversIn(file))
    }

    @Test
    fun whatIsLeftOfAHiddenFormStillGroupsThePage() {
        for (group in listOf("", "/Group<</S/Transparency/I true/CS/DeviceRGB>>")) {
            val file = imported(sample("/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream(RED, "$FORM/OC 5 0 R/Matrix[1 0 0 1 9 9]$group")))
            PdfDocument(PdfReader(file.path)).use { pdf ->
                val form = pdf.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject).getAsStream(PdfName("X"))
                assertEquals("", String(form.bytes))
                assertEquals(setOf("Type", "Subtype", "BBox", "Filter", "Length") + (if (group.isEmpty()) emptySet() else setOf("Group")), form.keySet().mapTo(HashSet()) { it.value })
                if (group.isNotEmpty()) assertEquals(PdfName.DeviceRGB, form.getAsDictionary(PdfName.Group).get(PdfName.CS))
            }
        }
    }

    @Test
    fun aPartThatLeadsBackToItselfIsDrawnOnce() {
        val around = "/Resources<</XObject<</X 7 0 R>>/Pattern<</M 8 0 R>>/ExtGState<</G<</SMask<</S/Luminosity/G 8 0 R>>>>>>/Font<</T ${font("/Resources<</XObject<</X 7 0 R>>/Properties<</P 5 0 R>>>>")}>>/Properties<</P 5 0 R>>>>"
        val inside = mapOf(
            "a form" to listOf("/X Do", "null"), "a pattern" to listOf("q /Pattern cs /M scn 0 0 30 100 re f Q", RawPdf.stream("0 1 0 rg 0 0 5 5 re f /X Do /OC /P BDC $RED EMC", "$PATTERN$around")),
            "a pattern without lists" to listOf("q /Pattern cs /M scn 0 0 30 100 re f Q", RawPdf.stream("0 1 0 rg 0 0 5 5 re f /X Do /OC /P BDC $RED EMC", PATTERN)),
            "a mask of a state written in place" to listOf("q /G gs 0 1 0 rg 60 60 9 9 re f Q", RawPdf.stream("1 g 0 0 100 100 re f /X Do", "$FORM/Group<</S/Transparency/CS/DeviceGray>>$around")),
            "a letter" to listOf("BT /T 1 Tf (a) Tj ET", RawPdf.stream("0 0 d0 0 1 0 rg 60 5 9 9 re f /X Do $RED")), "a letter that hides" to listOf("BT /T 1 Tf (a) Tj ET", RawPdf.stream("0 0 d0 0 1 0 rg 60 5 9 9 re f /X Do /OC /P BDC $RED EMC"))
        )
        for ((way, written) in inside) for (lists in listOf(around, "")) {
            val source = sample(around.removePrefix("/Resources<<").removeSuffix(">>"), "/X Do", RawPdf.stream("q 1 0 0 1 2 2 cm 0 1 1 rg 30 30 5 5 re f ${written[0]} Q /OC /P BDC $RED EMC", "$FORM$lists"), written[1])
            val file = imported(source)
            assertEquals("$way $lists", false, differs(drawn(source, 0), drawn(file, 0)))
            assertEquals("$way $lists", "", leftoversIn(file, wrongInTheSource = "M"))
        }
        val own = "/Properties<</P 5 0 R>>"
        val all = "/XObject<</X 7 0 R/Y 9 0 R/Z 10 0 R>>/Font<</T 8 0 R>>$own"
        val twin = RawPdf.stream("q 1 0 0 1 3 3 cm 0 1 1 rg 30 30 5 5 re f BT /T 1 Tf (a) Tj ET Q /Y Do", FORM)
        fun colored(color: String, place: Int, vararg calls: String) = calls.joinToString(" ", "$color rg $place $place 5 5 re f ") { "q 1 0 0 1 3 30 cm $it Q" }
        fun shifted(vararg names: String) = names.withIndex().joinToString(" ") { (index, name) -> "q 1 0 0 1 ${2 + 23 * index} 11 cm /$name Do Q" }
        val circles = mapOf(
            "a part without lists and a whole one, each drawn first once" to listOf(
                "/XObject<</A 7 0 R/B 8 0 R>>$own", "/B Do q 1 0 0 1 40 0 cm /A Do Q", RawPdf.stream(colored("0 1 0", 30, "/B Do"), "$FORM/Resources<</XObject<</A 7 0 R/B 8 0 R>>$own>>"),
                RawPdf.stream("/OC /P BDC $RED EMC " + colored("0 1 1", 40, "/A Do"), FORM)
            ),
            "parts that hide nothing on a page that does" to listOf(
                "/XObject<</A 7 0 R/B 8 0 R>>$own", "/A Do /OC /P BDC $RED /A Do EMC", RawPdf.stream(colored("0 1 1", 30, "/B Do", "/A Do"), "$FORM/Resources<<>>"),
                RawPdf.stream(colored("1 1 0", 40, "/A Do"), "$FORM/Resources<</XObject<</A 7 0 R/B 8 0 R>>>>")
            ),
            "a part that asks for a name inside a whole one" to listOf(
                "/XObject<</A 7 0 R/B 7 0 R>>", "/A Do q 1 0 0 1 30 0 cm /B Do Q", RawPdf.stream(colored("0 1 0", 30, "/A Do", "/B Do"), "$FORM/Resources<</XObject<</A 8 0 R/B 7 0 R>>>>"),
                RawPdf.stream(colored("0 1 1", 40, "/B Do", "/A Do"), "$FORM/Resources<</XObject<</A 7 0 R>>$own>>")
            ),
            "a part that hides only behind a whole one that leads back" to listOf(
                "/XObject<</A 7 0 R/B 8 0 R>>/Properties<</P 6 0 R>>", "/B Do q 1 0 0 1 30 0 cm /A Do Q", RawPdf.stream(colored("0 1 1", 30, "/A Do", "/B Do"), "$FORM/Resources<</XObject<</A 8 0 R/B 7 0 R>>$own>>"),
                RawPdf.stream(colored("1 1 0", 40) + "/OC /P BDC /A Do $RED EMC", FORM)
            ),
            "the caller of such a part" to listOf(
                "/XObject<</A 9 0 R/B 8 0 R>>/Properties<</P 6 0 R>>", "/B Do", RawPdf.stream("0 1 0 rg 5 50 5 5 re f /OC /P BDC $RED EMC /B Do", "$FORM/Resources<</XObject<</A 7 0 R/B 9 0 R>>$own>>"),
                RawPdf.stream(colored("0 1 1", 30, "/A Do"), "$FORM/Resources<</XObject<</B 10 0 R>>>>"), RawPdf.stream(colored("1 1 0", 40, "/B Do", "/B Do") + " /OC /P BDC /A Do EMC", FORM),
                RawPdf.stream(colored("0 0 0", 20, "/A Do", "/A Do"), "$FORM/Resources<</XObject<</A 7 0 R/B 10 0 R>>>>")
            ),
            "the second part hides, the third one leads back" to listOf(
                "/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream("q 1 0 0 1 3 3 cm 0 1 1 rg 30 30 5 5 re f /Y Do Q", "$FORM/Resources<</XObject<</Y 8 0 R>>>>"),
                RawPdf.stream("/OC /P BDC $RED EMC /Z Do", "$FORM/Resources<</XObject<</X 7 0 R/Z 9 0 R>>$own>>"), RawPdf.stream("/X Do", FORM)
            ),
            "the third part hides, the fourth one leads back" to listOf(
                "/XObject<</X 7 0 R>>", "/X Do", RawPdf.stream("q 1 0 0 1 3 3 cm 0 1 1 rg 30 30 5 5 re f /M Do Q", "$FORM/Resources<</XObject<</M 8 0 R>>>>"), RawPdf.stream("/Y Do", "$FORM/Resources<</XObject<</Y 9 0 R>>>>"),
                RawPdf.stream("/OC /P BDC $RED EMC /Z Do", "$FORM/Resources<</XObject<</X 7 0 R/Z 10 0 R>>$own>>"), RawPdf.stream("/X Do", FORM)
            ),
            "a part without lists, closed by the page's list" to listOf(
                "/XObject<</X 7 0 R/Y 8 0 R>>", "/X Do", RawPdf.stream("q 1 0 0 1 3 3 cm 0 1 1 rg 30 30 5 5 re f /Y Do Q", FORM),
                RawPdf.stream("/Y Do /OC /P BDC $RED EMC", "$FORM/Resources<</XObject<</Y 7 0 R>>$own>>")
            ),
            "three parts, all drawn by the page" to listOf(
                "/XObject<</A 7 0 R/B 8 0 R/C 9 0 R>>", "/A Do q 1 0 0 1 10 0 cm /B Do Q q 1 0 0 1 20 0 cm /C Do Q", *listOf("0 1 1" to "B 8", "0 1 0" to "C 9", "1 1 0" to "A 7").mapIndexed { index, (color, next) ->
                    RawPdf.stream("$color rg 30 ${30 + index * 10} 5 5 re f /${next.first()} Do /OC /P BDC $RED EMC", "$FORM/Resources<</XObject<</$next 0 R>>$own>>")
                }.toTypedArray()
            ),
            "a font written in place on the page and inside a circle" to listOf(
                "/XObject<</X 7 0 R>>/Font<</F ${font("/Resources<</XObject<</X 7 0 R>>>>", glyph = 9)}>>", "BT /F 1 Tf (a) Tj ET", RawPdf.stream("0 1 1 rg 30 30 5 5 re f /Y Do /OC /P BDC $RED EMC", "$FORM/Resources<</XObject<</Y 8 0 R>>$own>>"),
                RawPdf.stream("/X Do", "$FORM/Resources<</XObject<</X 7 0 R>>/Font<</F ${font("/Resources<</XObject<</X 7 0 R>>>>", glyph = 9)}>>>>"), RawPdf.stream("0 0 d0 0 1 0 rg 60 5 4 4 re f /X Do")
            ),
            "a letter that writes itself" to listOf("/Font<</F 7 0 R>>$own", "BT /F 1 Tf (a) Tj ET", font(""), RawPdf.stream("0 0 d0 0 1 0 rg 60 5 4 4 re f /OC /P BDC $RED EMC BT /F 1 Tf 8 9 Td (a) Tj ET")),
            "two letters that write each other" to listOf(
                "/Font<</F 7 0 R/G 9 0 R>>$own", "BT /F 1 Tf (a) Tj ET", font(""), RawPdf.stream("0 0 d0 0 1 0 rg 60 5 4 4 re f /OC /P BDC $RED EMC BT /G 1 Tf 8 9 Td (a) Tj ET"),
                font("", glyph = 10), RawPdf.stream("0 0 d0 0 1 1 rg 60 5 4 4 re f /OC /P BDC $RED EMC BT /F 1 Tf 8 9 Td (a) Tj ET")
            ),
            "two equal parts behind a letter that draws both" to listOf(
                all, "/X Do /Z Do", twin, font("/Resources<<$all>>", glyph = 11), RawPdf.stream("/OC /P BDC $RED EMC", FORM), twin, RawPdf.stream("0 0 d0 0 1 0 rg 60 5 9 9 re f /X Do /Z Do /X Do")
            ),
            "a whole part that draws itself, beside the circle" to listOf(
                "/XObject<</A 7 0 R/B 8 0 R/W 9 0 R>>", "/A Do", RawPdf.stream(colored("0 1 1", 30, "/B Do"), FORM), RawPdf.stream(colored("0 1 0", 20, "/A Do", "/W Do"), "$FORM/Resources<</XObject<</A 7 0 R/B 10 0 R/W 9 0 R>>>>"),
                RawPdf.stream(colored("1 1 0", 10, "/W Do") + " /OC /P BDC $RED EMC", "$FORM/Resources<</XObject<</W 9 0 R>>$own>>"), RawPdf.stream(colored("0 0 0", 50), FORM)
            ),
            "a circle that changes only for a part which the page names but does not draw" to listOf(
                "/XObject<</First 8 0 R/Second 7 0 R>>", shifted("First"), RawPdf.stream("0 1 1 rg 0 0 4 4 re f ${shifted("Second", "First")}", "$FORM/Resources<</XObject<</First 8 0 R>>$own>>"),
                RawPdf.stream("1 1 0 rg 5 0 4 4 re f ${shifted("First", "First")}", "$FORM/Resources<</XObject<</First 7 0 R/Second 9 0 R>>>>"), RawPdf.stream("1 0 1 rg 10 0 4 4 re f ${shifted("First", "First")}", FORM)
            ),
            "a pattern that a form in its circle fills again" to listOf(
                "/Pattern<</M 7 0 R>>", "/Pattern cs /M scn 0 0 100 100 re f",
                RawPdf.stream("0 1 0 rg 5 50 5 5 re f q 1 0 0 1 40 0 cm /X Do Q /OC /P BDC $RED EMC", "$PATTERN/Resources<</Pattern<</M 7 0 R>>/XObject<</X 8 0 R/Y 10 0 R/Z 9 0 R>>$own>>"),
                RawPdf.stream("0 1 1 rg 5 60 5 5 re f q /Pattern cs /M scn 0 0 100 100 re f Q /Z Do /Y Do", FORM), RawPdf.stream(colored("1 1 0", 10, "/X Do"), "$FORM/Resources<</Pattern<</M 7 0 R>>/XObject<</X 8 0 R/Y 11 0 R/Z 9 0 R>>>>"),
                RawPdf.stream(colored("0 0 0", 20), FORM), RawPdf.stream(colored("1 0 1", 20), FORM)
            ),
            "a pattern that fills itself" to listOf(
                "/Pattern<</M 7 0 R>>", "/Pattern cs /M scn 0 0 90 90 re f", RawPdf.stream("0 1 0 rg 30 30 5 5 re f /OC /P BDC $RED EMC /X Do", "$PATTERN/Resources<</Pattern<</M 7 0 R>>/XObject<</X 8 0 R>>$own>>"),
                RawPdf.stream("0 1 1 rg /Pattern cs /M scn 50 50 9 9 re f", FORM)
            )
        )
        for ((way, written) in circles) {
            val source = sample(written[0], written[1], *written.drop(2).toTypedArray())
            val file = imported(source)
            assertEquals(way, false, differs(drawn(source, 0), drawn(file, 0)))
            assertEquals(way, "", leftoversIn(file))
        }
    }

    @Test
    fun aNameStaysWhatItIsForThosePartsThatOnlyAskForIt() {
        val (hiding, shown) = listOf(NAMED, "/Properties<</P 6 0 R>>")
        val inside = "/OC /P BDC $RED EMC $GREEN"
        val ways = mapOf(
            "a form" to listOf("/XObject<</N 7 0 R/Other 8 0 R>>", "/N Do", RawPdf.stream(inside, FORM)), "a pattern" to listOf("/Pattern<</N 7 0 R>>/XObject<</Other 8 0 R>>", "q /Pattern cs /N  scn 0 0 100 100 re f Q", RawPdf.stream(inside, PATTERN)),
            "a mask" to listOf("/ExtGState<</N<</SMask<</S/Luminosity/G 7 0 R>>>>>>/XObject<</Other 8 0 R>>", "q /N gs 1 0 0 rg 0 0 100 100 re f Q", RawPdf.stream("/OC /P BDC 1 g $AREA f EMC 1 g 40 5 20 20 re f", "$FORM/Group<</S/Transparency/CS/DeviceGray>>")),
            "a letter" to listOf("/Font<</N 7 0 R>>/XObject<</Other 8 0 R>>", "BT (/N 1 Tf) pop /N 1 Tf (a) Tj ET", font("", glyph = 9), "null", RawPdf.stream("0 0 d0 $inside"))
        )
        for ((way, written) in ways) for (isFirst in listOf(true, false)) {
            val asking = RawPdf.stream(written[1], "$FORM/Resources<<$shown>>")
            val others = listOf(written[2], asking) + written.drop(4)
            val calls = listOf(written[1], "q 1 0 0 1 30 30 cm /Other Do Q").let { if (isFirst) it else it.reversed() }
            val source = sample("${written[0]}$hiding", calls.joinToString(" "), *others.toTypedArray())
            val file = imported(source)
            val drawn = drawn(file, 0)
            assertEquals(way, setOf(WHITE, BLUE_COLOR, RED_COLOR) + (if (way == "a mask") emptySet() else setOf(GREEN_COLOR)), drawn.toSet())
            assertEquals("$way, hidden for the page", WHITE, drawn[45 * HiddenParts.SIZE + 45])
            assertEquals("$way, shown for the other part", RED_COLOR, drawn[85 * HiddenParts.SIZE + 85])
            assertEquals(way, "", leftoversIn(file))
        }
    }

    @Test
    fun aNewNameIsNeverOneThatIsTaken() {
        val parts = "/N 7 0 R/Other 8 0 R/N_1 9 0 R/N_2 10 0 R"
        val lists = "/XObject<<$parts>>$NAMED"
        for (content in listOf("/N Do q 1 0 0 1 0 30 cm /Other Do Q /N_1 Do", "/N_1 Do q 1 0 0 1 0 30 cm /Other Do Q /N Do")) {
            val places = mapOf(
                "on the page" to listOf(lists, content), "in a form" to listOf("/XObject<</W 11 0 R>>", "/W Do", RawPdf.stream(content, "$FORM/Resources<<$lists>>")),
                "in a form without lists" to listOf("/XObject<<$parts/W 11 0 R>>$NAMED", "/W Do", RawPdf.stream(content, FORM)),
                "in a pattern" to listOf("/Pattern<</M 11 0 R>>", "/Pattern cs /M scn 0 0 100 100 re f", RawPdf.stream(content, "$PATTERN/Resources<<$lists>>")),
                "in a letter" to listOf("/Font<</F 11 0 R>>", "BT /F 1 Tf (a) Tj ET", font("/Resources<<$lists>>", glyph = 12), RawPdf.stream("0 0 d0 $content"))
            )
            for ((place, written) in places) {
                val source = sample(
                    written[0], written[1], RawPdf.stream("/OC /P BDC $RED EMC $GREEN", FORM), RawPdf.stream("/N Do /N_2 Do", "$FORM/Resources<</Properties<</P 6 0 R>>>>"),
                    RawPdf.stream("1 1 0 rg 70 5 9 9 re f", FORM), RawPdf.stream("0 1 1 rg 85 5 9 9 re f", FORM), *written.drop(2).toTypedArray()
                )
                val file = imported(source)
                assertEquals("$content $place", false, differs(drawn(source, 0), drawn(file, 0)))
                assertEquals("$content $place", setOf(WHITE, BLUE_COLOR, RED_COLOR, GREEN_COLOR, 0xFFFF00, 0x00FFFF), drawn(file, 0).toSet())
                assertEquals("$content $place", "", leftoversIn(file))
            }
        }
    }

    @Test
    fun aFontInPlaceIsWholeHoweverDeepItIsMetFirst() {
        for (levels in listOf(1, 126, 127, 128)) {
            val named = (0 until levels).joinToString("") { "/X$it ${10 + it} 0 R" }
            val drawn = font("/Resources<</XObject<</Y 9 0 R>>$NAMED>>")
            val chain = Array(levels) { RawPdf.stream("/OC /P BDC $RED EMC " + if (it == levels - 1) "BT /F 1 Tf (a) Tj ET" else "/X${it + 1} Do", FORM) }
            val file = imported(sample("/Font<</F $drawn>>/XObject<<$named>>$NAMED", "BT /F 1 Tf (a) Tj ET /X0 Do", "null", RawPdf.stream("0 0 d0 /Y Do"), RawPdf.stream("/OC /P BDC $RED EMC $GREEN", FORM), *chain))
            assertEquals("$levels levels", setOf(WHITE, BLUE_COLOR, GREEN_COLOR), drawn(file, 0).toSet())
            assertEquals("$levels levels", "", leftoversIn(file))
        }
    }

    @Test
    fun everyLetterOfAFontKeepsItsNames() {
        val letters = "/CharProcs<</a 8 0 R/b 9 0 R>>"
        val source = sample(
            "/Font<</F 7 0 R>>/XObject<</Y 10 0 R>>$NAMED", "BT /F 1 Tf (ab) Tj ET", font("").replace("/LastChar 97/Widths[1]", "/LastChar 98/Widths[0 0]").replace("[97/a]", "[97/a/b]").replace("/CharProcs<</a 8 0 R>>", letters),
            RawPdf.stream("0 0 d0 /OC /P BDC $RED EMC $GREEN"), RawPdf.stream("0 0 d0 /Y Do"), RawPdf.stream("0 1 1 rg 70 5 9 9 re f", FORM)
        )
        val file = imported(source)
        assertEquals(setOf(WHITE, BLUE_COLOR, GREEN_COLOR, 0x00FFFF), drawn(file, 0).toSet())
        assertEquals("", leftoversIn(file))
    }

    @Test
    fun aHiddenTextCutsWhatFollowsOnlyWithWrittenLetters() {
        for ((font, isDrawn) in listOf(font("/Resources<<>>") to true, "<</Type/Font/Subtype/Type1/BaseFont/Courier>>" to false)) for (mode in listOf(4, 7)) {
            val file = imported(sample("/Font<</F 7 0 R>>$NAMED", "/OC /P BDC BT $mode Tr /F 40 Tf 40 40 Td (a) Tj ET EMC $GREEN", font, RawPdf.stream("1 0 0 0 1 1 d1 0 0 1 1 re f")))
            assertEquals("$font $mode", setOf(WHITE, BLUE_COLOR) + (if (isDrawn) setOf(GREEN_COLOR) else emptySet()), drawn(file, 0).toSet())
            assertEquals("$font $mode", if (isDrawn) 0 else 1, paintsIn(file, "(a) Tj"))
        }
    }

    @Test
    fun everyPartOfAPageIsThereHoweverManyItDraws() {
        val count = 10_500
        val named = (0 until count).joinToString("", "/XObject<<", ">>$NAMED") { "/X$it ${7 + it} 0 R" }
        val file = imported(sample(named, (0 until count).joinToString(" ") { "/X$it Do" }, *Array(count) { RawPdf.stream("/OC /P BDC $RED EMC $it 1 0 rg $AREA f", FORM) }))
        assertEquals(listOf(count, 0), listOf(" 1 0 rg", RED).map { paintsIn(file, it) })
    }

    @Test
    fun twoFontsInOneListAreNotTheSame() {
        val hidden = "/OC /P BDC $RED EMC"
        val fonts = "/Font<</F ${font("")}/G ${font("", glyph = 9)}>>"
        val source = sample("$fonts$NAMED", "BT /F 1 Tf (a) Tj /G 1 Tf (a) Tj ET", "null", RawPdf.stream("0 0 d0 $hidden $GREEN"), RawPdf.stream("0 0 d0 $hidden 1 1 0 rg 70 5 9 9 re f"))
        val file = imported(source)
        assertEquals(false, differs(drawn(source, 0), drawn(file, 0)))
        assertEquals(setOf(WHITE, BLUE_COLOR, GREEN_COLOR, 0xFFFF00), drawn(file, 0).toSet())
        assertEquals("", leftoversIn(file))
    }

    @Test
    fun whatThePartsOfACircleShareIsChangedOnce() {
        val shared = RawPdf.stream("/OC /P BDC $RED EMC $GREEN", "$FORM/PieceInfo<</hureelee81reepdf<</Private<</Layer true>>>>>>")
        val source = sample(
            "/XObject<</A 7 0 R/B 8 0 R/Shared 9 0 R>>$NAMED", "/A Do", RawPdf.stream("/B Do /Shared Do", FORM), RawPdf.stream("/A Do /Shared Do", "$FORM/Resources<</XObject<</A 7 0 R/B 10 0 R>>>>"), shared,
            RawPdf.stream("0 1 1 rg 70 5 9 9 re f", FORM)
        )
        val file = imported(source)
        assertEquals(false, differs(drawn(source, 0), drawn(file, 0)))
        assertEquals("", leftoversIn(file))
        PdfDocument(PdfReader(file.path)).use { pdf -> assertEquals(1, (1 until pdf.numberOfPdfObjects).count { (pdf.getPdfObject(it) as? PdfStream)?.containsKey(PdfName.PieceInfo) == true }) }
    }

    @Test
    fun aDrawnFontWithListsOfItsOwnIsWrittenOnceWhateverFormIsBegunAroundIt() {
        fun lists(named: Int) = "/XObject<</A 7 0 R/Named $named 0 R>>/Font<</F 8 0 R>>$NAMED"
        val source = sample(
            lists(named = 10), "BT /F 1 Tf (a) Tj ET /A Do", RawPdf.stream("/OC /P BDC $RED EMC /Named Do BT /F 1 Tf (a) Tj ET", FORM), font("/Resources<<${lists(named = 11)}>>/PieceInfo<</Other<</Private 1>>>>", glyph = 9),
            RawPdf.stream("0 0 d0 $GREEN /A Do"), RawPdf.stream("1 1 0 rg 70 5 9 9 re f", FORM), RawPdf.stream("0 1 1 rg 85 5 9 9 re f", FORM)
        )
        val file = imported(source)
        assertEquals(false, differs(drawn(source, 0), drawn(file, 0)))
        assertEquals("", leftoversIn(file))
        PdfDocument(PdfReader(file.path)).use { pdf -> assertEquals(1, (1 until pdf.numberOfPdfObjects).count { (pdf.getPdfObject(it) as? PdfDictionary)?.containsKey(PdfName.PieceInfo) == true }) }
    }

    @Test
    fun aPartCopiedByItselfIsEmptyWhereItsPartsAreTooManyToFollow() {
        val parts = 30
        fun assertAlone(source: File, copied: List<Int>) {
            for ((most, isDrawn) in listOf(parts - 5 to false, 2 * parts to true)) {
                val content = copiedAlone(source, copied, most)
                assertEquals("the last of $copied, at most $most", listOf(false, isDrawn), listOf(RED, GREEN).map { it in content })
            }
        }

        val inside = List(parts) { RawPdf.stream(if (it == parts - 1) BLUE else "/X${it + 9} Do", FORM) }
        val chained = sample("", "", RawPdf.stream("/OC /P BDC $RED EMC $GREEN /X8 Do", "$FORM/Resources<</XObject<<${(8 until 8 + parts).joinToString("") { "/X$it $it 0 R" }}>>$NAMED>>"), *inside.toTypedArray())
        assertAlone(chained, listOf(7))

        val (asking, leadingBack) = listOf(8 + parts, 10 + parts)
        val whole = List(parts) {
            if (it == parts - 1) RawPdf.stream("/OC /P BDC $RED EMC /Asking Do", "$FORM/Resources<</XObject<</Asking $asking 0 R/Named ${asking + 1} 0 R>>$NAMED>>") else RawPdf.stream("/Next Do", "$FORM/Resources<</XObject<</Next ${it + 9} 0 R>>>>")
        }
        val circling = sample(
            "", "", RawPdf.stream("/OC /P BDC $RED EMC $GREEN /Next Do", "$FORM/Resources<</XObject<</Next 8 0 R/Back $leadingBack 0 R>>$NAMED>>"), *whole.toTypedArray(),
            RawPdf.stream("/Named Do", FORM), RawPdf.stream(BLUE, FORM), RawPdf.stream("", "$FORM/Resources<</XObject<</First 7 0 R>>>>")
        )
        assertAlone(circling, (7 + parts downTo 7).toList())
    }

    private fun copiedAlone(source: File, parts: List<Int>, most: Int): String {
        val file = File(temp.root, "alone.pdf")
        val copied = PdfObjectSource.open(source).use { opened ->
            PdfDocumentWriter(file).use { target ->
                val copier = PdfPageCopier(opened, target, sharing = null, changes = PdfSourceChanges(PdfSourceObjects(opened), most))
                parts.map(copier::copyObject).last().also {
                    target.writePage(PdfByteText().apply { add("<</Type/Page/MediaBox[0 0 100 100]/Resources<</XObject<</X $it 0 R>>>>") })
                    target.finish()
                }
            }
        }
        RawPdf.assertStrict(file)
        return PdfDocument(PdfReader(file.path)).use { pdf -> String((pdf.getPdfObject(copied) as PdfStream).bytes, Charsets.ISO_8859_1) }
    }

    @Test
    fun aRewrittenListHoldsEveryNameThatIsStillAskedForAndNoOther() {
        val page = "/XObject<</A 7 0 R/B 8 0 R/C 9 0 R/D 13 0 R/Z 10 0 R/Unused 10 0 R>>/Font<</A 11 0 R/F 11 0 R/G 11 0 R>>/ColorSpace<</DefaultRGB/DeviceRGB/S/DeviceGray/T/DeviceGray>>/Shading 12 0 R$NAMED"
        val source = sample(
            page, "/A Do /D Do", RawPdf.stream("/B Do", "$FORM/Resources<</XObject<</C 9 0 R>>>>"), RawPdf.stream("/C Do /F 9 Tf /S cs", FORM), RawPdf.stream("/Z Do", FORM), RawPdf.stream(GREEN, FORM),
            "<</Type/Font/Subtype/Type1/BaseFont/Courier>>", "<</H<</ShadingType 2>>>>", RawPdf.stream("/OC /P BDC $RED EMC", FORM)
        )
        val file = imported(source)
        assertEquals(setOf(WHITE, BLUE_COLOR, GREEN_COLOR), drawn(file, 0).toSet())
        PdfDocument(PdfReader(file.path)).use { pdf ->
            val lists = pdf.getPage(1).resources.pdfObject
            val names = lists.keySet().associate { key -> key.value to lists.getAsDictionary(key).keySet().map(PdfName::getValue).toSet() }
            assertEquals(mapOf("XObject" to setOf("A", "B", "D", "Z"), "Font" to setOf("F"), "ColorSpace" to setOf("DefaultRGB", "S"), "Shading" to setOf("H"), "Properties" to emptySet()), names)
        }
    }

    @Test(timeout = 30_000)
    fun partsThatCallEachOtherInEveryWayComeInAtOnce() {
        val parts = 16
        val named = (0 until parts).joinToString("", "/XObject<<", ">>") { "/X$it ${7 + it} 0 R" }
        fun calls(but: Int) = (0 until parts).filter { it != but }.joinToString(" ") { "/X$it Do" }
        val hidden = "/OC /P BDC $RED EMC"
        val shapes = mapOf(
            "every part has whole lists" to { sample(named, "/X0 Do", *Array(parts) { RawPdf.stream("$hidden ${calls(it)}", "$FORM/Resources<<$named$NAMED>>") }) },
            "no part has any" to { sample("$named$NAMED", "/X0 Do", *Array(parts) { RawPdf.stream("$hidden ${calls(it)}", FORM) }) },
            "one of them hides" to { sample(named, "/X0 Do", *Array(parts) { RawPdf.stream(if (it == 0) "$hidden ${calls(it)}" else calls(it), "$FORM/Resources<<$named$NAMED>>") }) },
            "they call each other on the hidden layer" to { sample("$named$NAMED", "/X0 Do", *Array(parts) { RawPdf.stream("$GREEN /OC /P BDC ${calls(it)} EMC", FORM) }) },
            "two names lead to the next one" to {
                sample("/XObject<</X 7 0 R>>$NAMED", "/X Do", *Array(200) { if (it == 199) RawPdf.stream(hidden, FORM) else RawPdf.stream("/A Do /B Do", "$FORM/Resources<</XObject<</A ${it + 8} 0 R/B ${it + 8} 0 R>>>>") })
            }
        )
        for ((shape, make) in shapes) {
            val before = make().length()
            val file = imported(File(temp.root, "sample.pdf"))
            assertEquals(shape, "", leftoversIn(file))
            assertTrue("$shape grows from $before to ${file.length()}", file.length() < 2 * before)
            assertEquals(shape, 0, paintsIn(file, RED))
        }
    }

    @Test(timeout = 30_000)
    fun whatHasMoreMeaningsThanCanBeDrawnEndsToo() {
        val levels = 40
        val last = 7 + 2 * levels
        val named = (0 until levels).joinToString("", "/XObject<<", "/V $last 0 R>>$NAMED") { "/A$it ${7 + 2 * it} 0 R/B$it ${8 + 2 * it} 0 R" }
        val branches = List(2 * levels) { RawPdf.stream(if (it / 2 == levels - 1) "/V Do" else "/A${it / 2 + 1} Do /B${it / 2 + 1} Do", "$FORM/Resources<</XObject<</N${it / 2} ${last + 1 + it % 2} 0 R>>>>") }
        val branching = branches + RawPdf.stream((0 until levels).joinToString(" ") { "/N$it Do" }, FORM) + RawPdf.stream("/OC /P BDC $RED EMC", FORM) + RawPdf.stream(GREEN, FORM)
        val parts = 20
        val circling = List(parts) { part ->
            val own = if (part % 2 == 1) "" else (0 until parts).joinToString("", "/Resources<</XObject<<", ">>$NAMED>>") { "/X$it ${7 + (part + it * (1 + part / 2 % 3) + 1) % parts} 0 R" }
            RawPdf.stream("/OC /P BDC $RED EMC " + (0 until parts).joinToString(" ") { "/X$it Do" }, "$FORM$own")
        }
        val shapes = mapOf(
            "a meaning for every way through the levels" to { sample(named, "/A0 Do /B0 Do", *branching.toTypedArray()) },
            "a whole part above them" to { sample("/XObject<</W ${last + 3} 0 R>>", "/W Do", *branching.toTypedArray(), RawPdf.stream("/A0 Do /B0 Do", "$FORM/Resources<<$named>>")) },
            "a whole pattern above them" to { sample("/Pattern<</W ${last + 3} 0 R>>", "/Pattern cs /W scn $AREA f", *branching.toTypedArray(), RawPdf.stream("/A0 Do /B0 Do", "$PATTERN/Resources<<$named>>")) },
            "a meaning for every order in a circle" to { sample("/XObject<</X0 7 0 R>>", "/X0 Do", *circling.toTypedArray()) }
        )
        for ((shape, make) in shapes) {
            val file = imported(make())
            assertEquals(shape, "", leftoversIn(file))
            assertEquals(shape, 0, paintsIn(file, RED))
            assertTrue("$shape takes ${file.length()}", file.length() < 5_000_000)
        }
    }

    @Test(timeout = 60_000)
    fun partsThatStandAboveOneAnotherAreJudgedOnce() {
        val whole = RawPdf.stream("/OC /P BDC $RED EMC", "$FORM/Resources<<$NAMED>>")
        val bare = RawPdf.stream("/OC /P BDC $RED EMC", FORM)
        class Shape(val name: String, val megabytes: Int, val parts: List<String>, val shown: Int = parts.size, val called: Iterable<Int> = listOf(0), val hiding: String = whole)
        fun calls(numbers: Iterable<Int>) = numbers.joinToString(" ") { "/X${1_000 + it} Do" }
        fun parts(count: Int, next: (Int) -> Iterable<Int>) = List(count) { part -> RawPdf.stream("$part 1 1 rg /Hiding Do ${calls(next(part))}", FORM) }
        fun levels(count: Int, size: Int) = parts(count * size) { part -> if (part < (count - 1) * size) List(size) { (part / size + 1) * size + it } else emptyList() }
        val callers = List(500) { RawPdf.stream("$it 1 1 rg ${calls(listOf(0))}", "$FORM/Resources<</XObject<</Own 7 0 R>>>>") }
        val turning = parts(1_000) { if (it < 999) listOf(it + 1, 1_001) else listOf(1_000) } + RawPdf.stream("1000 1 1 rg ${calls(listOf(0))}", "$FORM/Resources<</XObject<</X2001 7 0 R>>>>") + RawPdf.stream("1001 1 1 rg", FORM)
        val shapes = listOf(
            Shape("a chain", 180, parts(2_000) { if (it < 1_999) listOf(it + 1) else emptyList() }), Shape("a chain listed from its end", 450, parts(2_000) { if (it > 0) listOf(it - 1) else emptyList() }, called = listOf(1_999)),
            Shape("a ring", 110, parts(1_000) { listOf((it + 1) % 1_000) }), Shape("levels that draw all of the next one", 75, levels(20, 30)), Shape("levels that hide something", 150, levels(20, 30), shown = 571, hiding = bare),
            Shape("parts that all draw each other", 60, parts(120) { 0 until 120 }), Shape("many callers of the same levels", 200, levels(20, 30) + callers, called = 600 until 1_100), Shape("a circle that turns", 250, turning, shown = 129)
        )
        val taken = shapes.map { shape ->
            val named = shape.parts.indices.joinToString("", "/XObject<</Hiding 7 0 R", ">>${if (shape.hiding == bare) NAMED else ""}") { "/X${1_000 + it} ${8 + it} 0 R" }
            val source = sample(named, calls(shape.called), shape.hiding, *shape.parts.toTypedArray())
            val file = imported(source)
            assertEquals(shape.name, listOf(shape.shown, 0), listOf(" 1 1 rg", RED).map { paintsIn(file, it) })
            (TestMemory.allocatedBy { imported(source, isChecked = false) } / 1_000_000).toInt()
        }
        assertTrue(shapes.zip(taken) { shape, megabytes -> "${shape.name}: $megabytes MB of ${shape.megabytes}" }.joinToString(), shapes.zip(taken).all { (shape, megabytes) -> megabytes < shape.megabytes })
    }

    @Test(timeout = 30_000)
    fun whatTakesTooMuchWorkIsLeftEmpty() {
        val count = 400
        val named = (0 until count).joinToString("", "/XObject<<", ">>$NAMED") { "/X$it ${7 + it} 0 R" }
        val calls = (0 until count).joinToString(" ") { "/X$it Do" }
        val file = imported(sample(named, calls, *Array(count) { RawPdf.stream("$it 0 0 rg /OC /P BDC $RED EMC $calls", FORM) }))
        assertEquals("", leftoversIn(file))
        assertEquals(listOf(0, 0), listOf(" 0 0 rg", RED).map { paintsIn(file, it) })
    }

    @Test
    fun aPartInACircleIsTheSameOnEveryPage() {
        fun calls(vararg names: String) = names.withIndex().joinToString(" ") { (index, name) -> "q 1 0 0 1 ${3 + 9 * index} 30 cm /$name Do Q" }
        val parts = arrayOf(
            RawPdf.stream("0 1 1 rg 30 20 5 5 re f ${calls("Next", "Own")}", "$FORM/Resources<</XObject<</Next 8 0 R>>$NAMED>>"), RawPdf.stream("1 1 0 rg 40 10 5 5 re f ${calls("Next", "Next")}", "$FORM/Resources<</XObject<</Next 7 0 R/Own 7 0 R>>>>")
        )
        for (own in listOf(listOf(8, 7), listOf(7, 8))) {
            val source = pages(2, calls("Own", "Next", "Own"), *parts) { page -> "<</XObject<</Own ${own[page]} 0 R/Next ${own[1 - page]} 0 R>>>>" }
            val file = imported(source)
            for (page in 0..1) assertEquals("$own, page $page", false, differs(drawn(source, page), drawn(file, page)))
            assertEquals("$own", "", leftoversIn(file))
        }
    }

    @Test
    fun whatManyPartsOrPagesShareIsJudgedOnce() {
        fun parts(count: Int): File {
            val named = (0 until count).joinToString("", "/XObject<<", ">>") { "/X$it ${7 + it} 0 R" }
            return sample("/XObject<</X 7 0 R>>", "/X Do", *Array(count) { RawPdf.stream(if (it == 0) "/OC /P BDC $RED EMC" else "$GREEN /X${(it + 1) % count} Do", "$FORM/Resources<<$named${if (it == 0) NAMED else ""}>>") })
        }

        fun pages(count: Int): File {
            val named = (0 until count).joinToString("", "<</XObject<<", ">>$NAMED>>") { "/X$it ${8 + it} 0 R" }
            return pages(count, "$BLUE /X1 Do", named, *Array(count) { RawPdf.stream("/OC /P BDC $RED EMC $it 0 0 rg 0 0 1 1 re f", FORM) }) { "7 0 R" }
        }

        fun layersInPlace(count: Int): File = sample((0 until count).joinToString("", "/Properties<<", ">>") { "/P$it<</Type/OCMD/OCGs 6 0 R>>" }, "/OC /P1 BDC $GREEN EMC")

        fun hidingLetters(count: Int): File {
            val letters = (0 until count).joinToString("") { "/Letter_$it ${8 + it} 0 R" }
            return sample("/Font<</F 7 0 R>>", "BT /F 1 Tf (a) Tj ET", "<</Type/Font/Subtype/Type3/CharProcs<<$letters>>/Resources<<$NAMED>>>>", *Array(count) { RawPdf.stream("0 0 d0 $it 0 0 rg /OC /P BDC $AREA f EMC") })
        }

        class Shape(val name: String, val count: Int, val most: Int, val make: (Int) -> File)
        for (shape in listOf(Shape("parts with a list in place", 200, 6, ::parts), Shape("pages with one list", 200, 3, ::pages), Shape("layers in place", 1_000, 3, ::layersInPlace), Shape("letters", 1_000, 3, ::hidingLetters))) {
            val (few, many) = listOf(shape.count, 2 * shape.count).map { allocatedFor(shape.make(it)) }
            assertTrue("${shape.name} take $few, then $many", many < shape.most * few)
        }
    }

    @Test
    fun aPageTakesNoMoreForWhatIsKnownAlready() {
        val green = RawPdf.stream(GREEN, FORM)
        val hiding = RawPdf.stream("/OC /P BDC $RED EMC", "$FORM/Resources<<$NAMED>>")
        fun names(count: Int, mark: String, number: (Int) -> Int) = (0 until count).joinToString("") { "/$mark$it ${number(it)} 0 R" }
        fun calls(count: Int) = (0 until count).joinToString(" ") { "/X$it Do" }
        val letters = (0 until 22_000).map { "/${"Letter".repeat(16)}_$it" }

        fun withLongLists(count: Int): File {
            val long = "/Resources<</XObject<<${names(1_000, "Long_") { 7 }}>>>>"
            val named = "<</XObject<<${names(30, "X") { 8 + it }}>>$NAMED>>"
            return pages(count, calls(30), green, *Array(30) { RawPdf.stream("/OC /P BDC $RED EMC /Long_$it Do", "$FORM$long") }) { named }
        }

        fun withALargeFont(count: Int, font: String): File {
            val own = Array(count * 24) { RawPdf.stream("$it 0 0 rg /Long_0 Do", "$FORM/Resources<</XObject<<${names(50, "Long_") { 9 }}>>>>") }
            return pages(count, "BT /F 1 Tf (a) Tj ET ${calls(24)}", font, RawPdf.stream("0 0 d0 /Green Do"), green, *own) { page -> "<</Font<</F 7 0 R>>/XObject<</Green 9 0 R${names(24, "X") { 10 + page * 24 + it }}>>$NAMED>>" }
        }

        fun withOneLongList(count: Int): File =
            pages(count, "/X1 Do", hiding, RawPdf.stream("/OC /Q BDC $GREEN EMC", FORM), "<</XObject<</Hiding 7 0 R${names(5_000, "X") { 8 }}>>/Properties<</Q 6 0 R>>>>") { "9 0 R" }

        fun withManyParts(count: Int): File = pages(count, calls(500), *Array(500) { RawPdf.stream("$it 0 0 rg", "$FORM/Resources<<>>") }) { "<</XObject<<${names(500, "X") { 7 + it }}>>$NAMED>>" }

        fun withPartsThatNameThemselves(count: Int): File = sample(
            "/XObject<<${names(count, "X") { 8 + it }}>>", calls(count), hiding, *Array(count) { deflated("$it 0 0 rg\n" + "0 g ".repeat(25_000), "$FORM/Resources<</XObject<</Itself ${8 + it} 0 R/Hiding 7 0 R>>>>") }
        )

        class Shape(val name: String, val count: Int, val most: Int, val make: (Int) -> File)
        val shapes = listOf(
            Shape("parts with long lists", 100, 250_000, ::withLongLists), Shape("one long list", 100, 40_000, ::withOneLongList), Shape("many whole parts", 100, 430_000, ::withManyParts), Shape("parts that name themselves", 100, 200_000, ::withPartsThatNameThemselves),
            Shape("a large drawn font", 20, 3_000_000) { withALargeFont(it, "<</Type/Font/Subtype/Type3/CharProcs<<${letters.joinToString("") { name -> "$name 8 0 R" }}>>>>") },
            Shape("a large font", 20, 3_000_000) { withALargeFont(it, "<</Type/Font/Subtype/Type1/BaseFont/Courier/Encoding<</Differences[0${letters.joinToString("")}]>>>>") }
        )
        val taken = shapes.map { shape -> listOf(2 * shape.count, shape.count).map { allocatedFor(shape.make(it)) }.let { (many, few) -> (many - few) / shape.count } }
        assertTrue(shapes.zip(taken) { shape, bytes -> "${shape.name}: $bytes of ${shape.most}" }.joinToString(), shapes.zip(taken).all { (shape, bytes) -> bytes < shape.most })
    }

    private fun pages(count: Int, content: String, vararg others: String, resources: (page: Int) -> String): File = RawPdf.write(
        File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[${(0 until count).joinToString(" ") { "${7 + others.size + it} 0 R" }}]/Count $count>>", "null", RawPdf.stream(content), *LAYERS, *others,
        *Array(count) { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources ${resources(it)}>>" }
    )

    private fun allocatedFor(source: File): Long {
        imported(source)
        return TestMemory.allocatedBy { imported(source, isChecked = false) }
    }

    @Test
    fun aVersionInACircleKeepsTheNamesOfItsShownLayers() {
        val named = "/XObject<</A 7 0 R/B 8 0 R/C 9 0 R>>"
        val shown = "/Properties<</P 6 0 R>>"
        val parts = listOf("/C Do" to named, "/OC /P BDC $GREEN EMC /C Do" to "/XObject<</C 9 0 R>>", "/OC /P BDC $RED EMC /A Do /B Do" to "/XObject<</A 10 0 R/B 8 0 R>>$shown", "/C Do /B Do" to "$named$NAMED")
        val source = sample("$named$NAMED", "/A Do", *parts.map { (content, lists) -> RawPdf.stream(content, "$FORM/Resources<<$lists>>") }.toTypedArray())
        val file = imported(source)
        assertEquals(false, differs(drawn(source, 0), drawn(file, 0)))
        PdfDocument(PdfReader(file.path)).use { pdf ->
            val marked = (1 until pdf.numberOfPdfObjects).mapNotNull { pdf.getPdfObject(it) as? PdfStream }.filter { it.getAsName(PdfName.Type) != PdfName.XRef && "/OC /P BDC $GREEN" in String(it.bytes) }
            val layers = marked.map { it.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.Properties)?.getAsDictionary(PdfName("P"))?.getAsString(PdfName.Name)?.toString() }
            assertEquals("the part itself asks its caller, its version has the layer", setOf(null, "On"), layers.toSet())
        }
    }

    @Test
    fun aLetterThatWritesItselfThroughAFormIsDrawnAsInTheSource() {
        val named = "/Font<</F 7 0 R>>/XObject<</X 9 0 R>>/Properties<</P 5 0 R>>"
        for (lists in listOf("", "/Resources<<$named>>")) for (hidden in listOf("", "/OC /P BDC $RED EMC")) {
            val source = sample(named, "BT /F 1 Tf (a) Tj ET", font(""), RawPdf.stream("0 0 d0 $GREEN $hidden q 1 0 0 1 8 9 cm /X Do Q"), RawPdf.stream("0 1 1 rg 70 5 9 9 re f BT /F 1 Tf (a) Tj ET", "$FORM$lists"))
            val file = imported(source)
            assertEquals("$lists $hidden", false, differs(drawn(source, 0), drawn(file, 0)))
            assertEquals("$lists $hidden", "", leftoversIn(file))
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
            val result = runCatching { imported(source).let { file -> (if (differs(drawn, drawn(file, 0))) "drawn otherwise " else "") + leftoversIn(file) } }.getOrElse { "$it" }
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
        for (kind in kinds) for (name in names) for (isWhole in listOf(false, true)) for (way in 0..3) {
            val lists = if (isWhole) "/Resources<<$NAMED>>" else ""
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
            val result = runCatching { imported(source).let { file -> (if (differs(drawn, drawn(file, 0))) "drawn otherwise " else "") + leftoversIn(file, isPlaceChecked = name != "XObject" && name != "Font") } }.getOrElse { "$it" }
            if (result.isNotEmpty()) wrong += "${kind.category} /$name, whole: $isWhole, way $way: $result"
        }
        assertEquals("${wrong.size} wrong", emptyList<String>(), wrong)
    }

    @Test
    fun theLimitHoldsForAPageHoweverManyPagesTheFileHas() {
        val parts = 5
        fun named(numbers: IntRange) = numbers.joinToString("") { "/A$it ${7 + it} 0 R" }
        val shared = Array(parts) { RawPdf.stream("/OC /P BDC $RED EMC 0 1 0 rg ${it * 20} 50 9 9 re f /Own Do", FORM) }
        val own = Array(4) { RawPdf.stream("0 1 1 rg ${it * 20} 80 9 9 re f", FORM) }
        val source = pages(4, (0 until parts).joinToString(" ") { "/A$it Do" }, *shared, *own) { page -> "<</XObject<<${named(0 until parts)}/Own ${7 + parts + page} 0 R>>$NAMED>>" }
        for (most in parts - 1..parts + 1) {
            val file = importedWithin(most, source)
            val isWhole = (0..3).map { page -> !differs(drawn(source, page), drawn(file, page)) }
            assertEquals("at most $most for $parts", List(4) { most >= parts }, isWhole)
            assertEquals("at most $most", "", leftoversIn(file))
            assertEquals("at most $most", 0, paintsIn(file, RED))
        }
    }

    @Test
    fun theWorkOfAPageDoesNotCountForTheNextOne() {
        val count = 6
        val named = (0 until count).joinToString("") { "/A$it ${8 + 2 * it} 0 R/B$it ${9 + 2 * it} 0 R" }
        val parts = (0 until count).flatMap { listOf(RawPdf.stream("/B$it Do 0 1 1 rg 70 5 9 9 re f", FORM), RawPdf.stream("/OC /P BDC $RED EMC $GREEN " + (0..19).joinToString(" ") { name -> "/N$name gs" }, FORM)) }
        val first = 8 + 2 * count
        val contents = Array(count) { RawPdf.stream("$BLUE /A$it Do") }
        val source = RawPdf.write(
            File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$PROPERTIES>>", "<</Type/Pages/Kids[${(0 until count).joinToString(" ") { "${first + count + it} 0 R" }}]/Count $count>>", "null", "null", *LAYERS, "<</XObject<<$named>>$NAMED>>", *parts.toTypedArray(), *contents,
            *Array(count) { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents ${first + it} 0 R/Resources 7 0 R>>" }
        )
        for ((mostSteps, isWhole) in listOf(10 to false, 60 to true)) {
            val file = importedWithin(1_000, source, mostSteps)
            assertEquals("at most $mostSteps", List(count) { isWhole }, (0 until count).map { page -> !differs(drawn(source, page), drawn(file, page)) })
        }
    }

    @Test
    fun aFileWithoutLayersIsNotSearchedForHiddenParts() {
        val names = (0 until 20_000).joinToString("", "<<", ">>") { "/Name_$it 8 0 R" }
        for (layers in listOf("", PROPERTIES)) {
            val source = sample("/Font<</F ${font("/Resources<<>>", glyph = 9)}>>/XObject 7 0 R", "/Name_1 Do", names, RawPdf.stream(GREEN, FORM), RawPdf.stream("0 0 d0"), properties = layers)
            imported(source)
            val taken = TestMemory.allocatedBy { imported(source, isChecked = false) }
            assertEquals("$layers takes $taken", layers.isEmpty(), taken < 4_000_000)
        }
    }

    private fun importedWithin(most: Int, source: File, mostSteps: Int = 1_000_000): File = File(temp.root, "within.pdf").also { file ->
        PdfObjectSource.open(source).use { opened ->
            val objects = PdfSourceObjects(opened)
            val changes = PdfSourceChanges(objects, most, mostSteps)
            PdfDocumentWriter(file).use { target ->
                val copier = PdfPageCopier(opened, target, PdfContentTable(), changes = changes)
                for (index in opened.pages.indices) {
                    val taken = checkNotNull(copier.takePage(index))
                    val page = PdfImportedPage(taken, objects)
                    val change = changes.ofPage(taken[PdfFormKeys.RESOURCES], { objects.streams(page.contents) }, copier)
                    val contents = change.content?.let { listOf(copier.writeStream(PdfByteText().apply { add("<<") }, it)) } ?: objects.streams(page.contents).map(copier::copyStream)
                    copier.writeTakenPage(page.entries { PdfTexts.now() }.apply { change.resources?.let { put(PdfFormKeys.RESOURCES, it) } }, contents)
                }
                target.finish()
            }
        }
        RawPdf.assertStrict(file)
    }

    @Test
    fun aSheetOfManyLabelsIsWholeWhereTheirPartsMeanSomethingElseInEach() {
        val labels = 250
        val parts = 60
        val shared = Array(parts) { RawPdf.stream("/OC /P BDC $RED EMC 0 1 0 rg ${it % 10 * .5} ${it / 10 * .5} .4 .4 re f /Own Do", FORM) }
        val named = (0 until parts).joinToString("") { "/A$it ${7 + it} 0 R" }
        val own = Array(labels) { RawPdf.stream("0 1 1 rg 5 ${it % 5} .9 .9 re f", FORM) }
        val wrappers = Array(labels) { RawPdf.stream((0 until parts).joinToString(" ") { part -> "/A$part Do" }, "$FORM/Resources<</XObject<<$named/Own ${7 + parts + it} 0 R>>$NAMED>>") }
        val first = 7 + parts + labels
        val lists = (0 until labels).joinToString("", "/XObject<<", ">>") { "/L$it ${first + it} 0 R" }
        val content = (0 until labels).joinToString(" ") { "q 1 0 0 1 ${it % 16 * 6} ${it / 16 * 6} cm /L$it Do Q" }
        val sheets = mapOf("on the page" to listOf(lists, content), "in a form" to listOf("/XObject<</Sheet ${first + labels} 0 R>>", "/Sheet Do", RawPdf.stream(content, "$FORM/Resources<<$lists>>")))
        for ((place, written) in sheets) {
            val source = sample(written[0], written[1], *shared, *own, *wrappers, *written.drop(2).toTypedArray())
            val file = imported(source)
            assertEquals(place, false, differs(drawn(source, 0), drawn(file, 0)))
            assertEquals(place, "", leftoversIn(file))
        }
    }

    private fun packed(written: String): String {
        val entries = written.substringBefore("/Length ").removePrefix("<<")
        val content = written.substringAfter("\nstream\n", "").removeSuffix("\nendstream")
        return if (content.isEmpty()) written else RawPdf.stream(content.toByteArray(Charsets.ISO_8859_1).joinToString("", postfix = ">") { "%02X".format(it) }, "$entries/Filter/ASCIIHexDecode/DecodeParms<</L 1>>")
    }

    private fun deflated(content: String, entries: String = ""): String {
        val bytes = ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(content.toByteArray()) } }.toByteArray()
        return RawPdf.stream(String(bytes, Charsets.ISO_8859_1), "$entries/Filter/FlateDecode")
    }

    private fun filtersWithParameters(file: File): Set<String> = PdfDocument(PdfReader(file.path)).use { pdf ->
        (1 until pdf.numberOfPdfObjects).mapNotNull { pdf.getPdfObject(it) as? PdfStream }.filter { it.containsKey(PdfName.DecodeParms) }.mapTo(HashSet()) { "${it.get(PdfName.Filter)}" }
    }

    private fun font(resources: String, glyph: Int = 8) =
        "<</Type/Font/Subtype/Type3/FontBBox[0 0 100 100]/FontMatrix[1 0 0 1 0 0]/FirstChar 97/LastChar 97/Widths[1]/Encoding<</Differences[97/a]>>/CharProcs<</a $glyph 0 R>>$resources>>"

    private fun sample(resources: String, content: String, vararg others: String, properties: String = PROPERTIES, kids: String = "[3 0 R]"): File = RawPdf.write(
        File(temp.root, "sample.pdf"), "<</Type/Catalog/Pages 2 0 R$properties>>", "<</Type/Pages/Kids$kids/Count ${kids.count { it == 'R' }}>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 4 0 R/Resources<<$resources>>>>",
        RawPdf.stream("$BLUE $content"), *LAYERS, *others
    )

    private fun leftoversIn(file: File, wrongInTheSource: String? = null, isPlaceChecked: Boolean = true): String = PdfDocument(PdfReader(file.path)).use { pdf ->
        val dictionaries = (1 until pdf.numberOfPdfObjects).flatMap { dictionariesIn(pdf.getPdfObject(it)) }
        val layers = dictionaries.filter { it.getAsName(PdfName.Type) in setOf(PdfName.OCG, PdfName.OCMD) || (it.get(PdfName.Usage) as? PdfDictionary)?.keySet().orEmpty().any(USES::contains) }
        val conditions = layers.flatMapTo(HashSet()) { it.keySet() - setOf(PdfName.Type, PdfName.Name) }
        val misplaced = dictionaries.flatMap { lists -> HOLDING.flatMap { category -> (lists.get(category) as? PdfDictionary)?.let { list -> list.keySet().filter { it.value != wrongInTheSource && isMisplaced(category, list.get(it)) } }.orEmpty() } }
        listOf("unused" to TestPdfs.unusedIn(pdf), "missing" to TestPdfs.missingIn(pdf), "conditions" to conditions, "misplaced" to misplaced.filter { isPlaceChecked }).filter { it.second.isNotEmpty() }.joinToString()
    }

    private fun isMisplaced(category: PdfName, part: PdfObject?): Boolean = when (category) {
        PdfName.XObject -> (part as? PdfDictionary)?.containsKey(PdfName.Subtype) == false
        PdfName.Pattern -> (part as? PdfDictionary)?.containsKey(PdfName.PatternType) == false
        else -> part is PdfStream
    }

    private fun paintsIn(file: File, paint: String): Int = PdfDocument(PdfReader(file.path)).use { pdf ->
        (1 until pdf.numberOfPdfObjects).count { number -> (pdf.getPdfObject(number) as? PdfStream)?.takeIf { it.getAsName(PdfName.Type) != PdfName.XRef }?.let { paint in String(it.bytes, Charsets.ISO_8859_1) } == true }
    }

    private fun dictionariesIn(value: PdfObject?): List<PdfDictionary> = when (value) {
        is PdfDictionary -> value.keySet().flatMap { dictionariesIn(value.get(it, false)) } + value
        is PdfArray -> (0 until value.size()).flatMap { dictionariesIn(value.get(it, false)) }
        else -> emptyList()
    }

    private fun differs(expected: IntArray, drawn: IntArray): Boolean = expected.indices.any { at ->
        (0..16 step 8).any { abs((expected[at] shr it and 255) - (drawn[at] shr it and 255)) > 2 }
    }

    private fun drawn(file: File, page: Int): IntArray {
        val document = MuPdfStart.document(file.path)
        val loaded = document.loadPage(page)
        val picture = loaded.toPixmap(Matrix(1f), ColorSpace.DeviceRGB, false)
        val samples = picture.samples
        val size = HiddenParts.SIZE
        return IntArray(size * size) { at ->
            val from = ((size - 1 - at / size) * size + at % size) * 3
            (0..2).fold(0) { color, index -> color shl 8 or (samples[from + index].toInt() and 255) }
        }.also {
            picture.destroy()
            loaded.destroy()
            document.destroy()
        }
    }

    private fun imported(source: File, isChecked: Boolean = true): File {
        val into = PdfSourceParts.empty(File(temp.root, "parts"))
        return PdfImportSource.open(source, null, "no pages").use { incoming ->
            val plan = SourcePartPlan.append(into.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, incoming.pages - 1)))
            into.add(plan, incoming, NoProgress).file(0).also { if (isChecked) RawPdf.assertStrict(it) }
        }
    }

    private object NoProgress : PdfProgress {
        override fun advance(units: Int) = Unit
        override fun idle() = Unit
    }

    private companion object {
        const val PROPERTIES = "/OCProperties<</OCGs[5 0 R 6 0 R]/D<</OFF[5 0 R]>>>>"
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
        const val GREEN_COLOR = 0x00FF00
        val LAYERS = arrayOf("<</Type/OCG/Name(Off)>>", "<</Type/OCG/Name(On)>>")
        val HOLDING = listOf(PdfName.XObject, PdfName.Pattern, PdfName.Font, PdfName.ExtGState)
        val USES = listOf("View", "Print", "Export", "Zoom", "Language", "User", "CreatorInfo", "PageElement").map(::PdfName)
    }
}
