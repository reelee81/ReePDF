package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfIndirectReference
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import hu.reelee81.reepdf.core.NupBox
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun onlyAPageThatPlacesFormsWithPlainOperatorsIsLaidFlat() {
        val flat = listOf(
            "/X0 Do", "q 2 0 0 2 10 20 cm /X0 Do Q", "q 10 10 50 50 re W n /X0 Do Q", "1 0 0 rg 0 0 10 10 re f /X0 Do",
            "[3 2] 0 d 2 w 1 J 1 j 4 M 1 i 0 0 m 9 9 l S /X0 Do", "q q /X0 Do Q", "/X0 Do /X0 Do", "0 0 m 1 1 2 2 3 3 c 4 4 5 5 v 6 6 7 7 y h B* /X0 Do"
        )
        val whole = listOf(
            "", "1 0 0 rg 0 0 10 10 re f", "/Im0 Do", "/X0 Do BT 0 Tc ET", "/G0 gs /X0 Do", "/DeviceRGB cs /X0 Do", "0 0 10 10 re /X0 Do f",
            "/X0 Do 5", "/Nothing Do", "/X0 Do BI /W 1 /H 1 /BPC 8 /CS /G ID x EI", "(a) g /X0 Do", "[(a)] 0 d /X0 Do"
        )
        val collapsed = listOf(
            "/X0 Do Q", "0 0 10 10 re W q n /X0 Do Q", "W n /X0 Do", "1 0 0 1 0 cm /X0 Do", "/X0 Do 0 0 5 5 re", "q 0 0 5 5 re Q f /X0 Do",
            "0 0 5 5 re 2 0 0 2 0 0 cm f /X0 Do", "0 0 5 5 re 1 0 0 rg f /X0 Do", "0 0 9 9 re W 1 1 5 5 re n /X0 Do", "0 0 9 9 re W W* n /X0 Do"
        )

        for (content in flat) assertTrue("flat: $content", sheetOf(page(), stream(content)).forms.all { it.content == "0 g" })
        for (content in whole) assertEquals("whole: $content", listOf(content), sheetOf(page(), stream(content)).forms.map { it.content })
        for (content in collapsed) {
            val (before, after) = content.split(Regex(" ?/X0 Do"))
            assertEquals("$before\nq\n0 0 200 200 re W n\n0 g\nQ\n$after", tidy(sheetOf(page(), stream(content)).forms.single().content))
        }
    }

    @Test
    fun theNumbersOfThePageAreKeptAsTheyAreWritten() {
        val sheet = sheetOf(page(), stream("q 0.80000 0 0 .8 +30 40.10 cm 1.0 .5 0 rg 10.50 10 m 20 20.00 l S /X0 Do Q"))

        for (kept in listOf("0.80000 0 0 .8 +30 40.10 cm", "1.0 .5 0 rg", "10.50 10 m", "20 20.00 l")) assertTrue(kept, kept in sheet.content)
    }

    @Test
    fun whatChangesNothingIsLeftOutAndEveryPageStaysInItsBox() {
        val sheet = sheetOf(page("/CropBox[10 20 110 150]"), stream("q 1 0 0 1 0 0 cm 0 0 595 842 re W n q 5 5 50 50 re W n /X0 Do Q Q"), matrix = doubleArrayOf(0.5, 0.0, 0.0, 0.5, 7.0, 8.0))

        assertEquals("q\n0.5 0 0 0.5 7 8 cm\n10 20 100 130 re W n\nq\n 5 5 50 50 re\nW n\n/Fm1 Do\nQ\n0 0 m\nn\nBT\nET\nQ\n", tidy(sheet.content))
    }

    @Test
    fun onlyAClipThatCutsNothingIsLeftOut() {
        val cutting = listOf(
            "50 -5 300 300 re W n", "-5 50 300 300 re W n", "-5 -5 200 300 re W n", "-5 -5 300 200 re W n", "-50 -50 240 240 re W n", "-9 -9 900 900 v W n",
            "-5 -5 900 900 re 10 10 5 5 re W* n", ".7 .7 -.7 .7 0 0 cm 0 0 300 5 re W n", ".5 0 0 .5 0 0 cm 0 0 250 250 re W n"
        )
        val idle = listOf("-5 -5 300 300 re W n", "2 0 0 2 0 0 cm 0 0 150 150 re W n", "0 1 -1 0 200 0 cm 2 0 0 2 0 0 cm 0 0 150 150 re W n", "0 0 200 200 re W* n")
        fun clips(content: String) = Regex("W\\*? n").findAll(sheetOf(page(), stream("$content /X0 Do")).content.replace("W\n", "W ").replace("W*\n", "W* ")).count() - 1

        for (content in cutting) assertEquals(content, 1, clips(content))
        for (content in idle) assertEquals(content, 0, clips(content))
        assertEquals(1, clips("50 50 20 20 re W n 40 40 100 100 re W n"))
        for (matrix in listOf("1.001 0 0 1 0 0 cm", "1 0 0 1 0.005 0 cm")) assertTrue(matrix, matrix in sheetOf(page(), stream("$matrix /X0 Do")).content)
        assertEquals("0 0 50 50 re f\nq\n0 0 50 50 re\nW n\n/Fm1 Do\nQ", inBox(sheetOf(page(), stream("0 0 50 50 re W f /X0 Do"))))
    }

    @Test
    fun whatSeveralFormsShareIsWrittenOnceAndAColorStaysWithItsForm() {
        val shared = sheetOf(page(), stream("q 2 0 0 2 0 0 cm /X0 Do 0 0 50 50 re W n /X0 Do /X0 Do Q /X0 Do"))
        val colored = sheetOf(page(), stream("q 1 0 0 rg 0 1 0 RG 3 w /X0 Do Q /X0 Do 2 w /X0 Do"))

        val ended = "q\n/Fm1 Do\nBT\nET\nQ"
        assertEquals("q\n 2 0 0 2 0 0 cm\n$ended\nq\n 0 0 50 50 re\nW n\n$ended\n$ended\nQ\nQ\n/Fm1 Do", inBox(shared))
        assertEquals("q\n 1 0 0 rg\n 0 1 0 RG\n 3 w\n/Fm1 Do\nBT\nET\nQ\n$ended\nq\n 2 w\n/Fm1 Do\nQ", inBox(colored))
    }

    @Test(timeout = 10_000)
    fun resourcesBehindReferencesAreFoundAndACircleEnds() {
        val forms = "<</XObject<</X0 6 0 R>>>>"
        fun placed(vararg behind: String) = sheetOf("<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources 7 0 R/Contents 4 0 R>>", stream("/X0 Do"), *behind).forms.map { it.content }

        assertEquals(listOf("0 g"), placed("8 0 R", "9 0 R", forms))
        assertEquals(listOf("/X0 Do"), placed("8 0 R", "7 0 R"))
        assertEquals(listOf("/X0 Do"), placed(stream("", "/XObject<</X0 6 0 R>>")))
    }

    @Test
    fun aTurnedPageStaysWholeAndAUserUnitDoesNotMatter() {
        for (last in listOf("", "/Tabs/S")) assertEquals(2, depthOf(sheetOf(page("/Rotate 45$last"), stream("/X0 Do")).page))
        assertEquals(1, depthOf(sheetOf(page("/UserUnit 2"), stream("/X0 Do")).page))
        assertEquals(1, depthOf(sheetOf(page("/Rotate 360"), stream("/X0 Do")).page))
    }

    @Test
    fun theGroupOfAPageGoesToASheetOfItsOwnOnly() {
        val group = "/Group<</S/Transparency/CS/DeviceRGB/I true>>"
        val alone = sheetOf(page(group), stream("/X0 Do"))
        val beside = sheetOf(page(group), stream("/X0 Do"), isWholeSheet = false)

        assertEquals(PdfName.DeviceRGB, alone.page.getAsDictionary(PdfName.Group).getAsName(PdfName.CS))
        assertEquals(listOf("0 g"), alone.forms.map { it.content })
        assertNull(beside.page.get(PdfName.Group))
        assertEquals(PdfName.DeviceRGB, beside.forms.single().dictionary.getAsDictionary(PdfName.Group).getAsName(PdfName.CS))
        assertNull(sheetOf(page("/Group null"), stream("/X0 Do")).page.get(PdfName.Group))
        val next = sheets("[3 0 R 7 0 R]", page(group), stream("/X0 Do"), page()).map { it.page.get(PdfName.Group) != null }
        assertEquals(listOf(true, false), next)
    }

    @Test
    fun tooMuchWorkForOnePageLeavesItWhole() {
        val lines = "0 0 m 1 1 l S\n"

        assertEquals(1, sheetOf(page(), stream(lines.repeat(511) + "/X0 Do")).forms.size)
        assertEquals("0 g", sheetOf(page(), stream(lines.repeat(511) + "/X0 Do")).forms.single().content)
        assertTrue(sheetOf(page(), stream(lines.repeat(512) + "/X0 Do")).forms.single().content.startsWith(lines.repeat(512).trimEnd()))
        assertEquals("/X0 Do\n$lines/X0 Do\n".repeat(300).trimEnd(), sheetOf(page(), stream("/X0 Do\n$lines/X0 Do\n".repeat(300).trimEnd())).forms.single().content)
        assertEquals("0 g", sheetOf(page(), stream("/X0 Do" + " ".repeat(250_000))).forms.single().content)
        assertTrue(sheetOf(page(), stream("/X0 Do" + " ".repeat(270_000))).forms.single().content.length > 270_000)
    }

    @Test
    fun aWrapperThatDoesNotFitStaysAsItIsOnAFlatPage() {
        val line = "0 0 m 1 1 l S\n"
        val end = "/X0 Do"
        fun placed(content: String, vararg wrappers: String) = sheetOf(page(resources = "/XObject<</W 7 0 R/V 8 0 R>>"), stream(content), *wrappers.map { wrapper(it) }.toTypedArray()).forms.map { it.content }

        assertEquals("as many parts as there may be", listOf("0 g"), placed("/W Do", line.repeat(511) + end))
        assertEquals("one more", listOf(line.repeat(512) + end), placed("/W Do", line.repeat(512) + end))
        assertEquals("the parts of the page count too", listOf("0 g"), placed("/W Do\n" + line.repeat(500), line.repeat(11) + end))
        assertEquals(listOf(line.repeat(12) + end), placed("/W Do\n" + line.repeat(500), line.repeat(12) + end))
        assertEquals("a small one after a large one", listOf(line.repeat(512) + end, "0 g"), placed("/W Do /V Do", line.repeat(512) + end, line + end))
        assertEquals("two that fit only alone", listOf("0 g", line.repeat(300) + end), placed("/W Do /V Do", line.repeat(300) + end, line.repeat(300) + end))
    }

    @Test
    fun whatIsKnownOfAWrapperHoldsOnEveryPage() {
        val line = "0 0 m 1 1 l S\n"
        fun placed(contents: List<String>, vararg forms: String): List<List<String>> {
            val first = 5 + 2 * contents.size
            val resources = "/Font<</F0<<>>>>" + forms.indices.joinToString("", "/XObject<<", ">>") { "/W$it ${first + it} 0 R" }
            fun pages(index: Int) = listOf(page(resources = resources, contents = "${if (index == 0) 4 else 6 + 2 * index} 0 R"), stream(contents[index]))
            val kids = contents.indices.joinToString(" ", "[", "]") { "${if (it == 0) 3 else 5 + 2 * it} 0 R" }
            return sheets(kids, *contents.indices.flatMap(::pages).toTypedArray(), *forms).map { sheet -> sheet.forms.map { it.content.trimEnd() } }
        }

        val (full, free) = line.repeat(500) + "/W0 Do" to "/W0 Do"
        val twentyOne = line.repeat(20) + "/X0 Do"
        assertEquals("it stays only where there is no room for it", listOf(twentyOne, "0 g", twentyOne, "0 g").map(::listOf), placed(listOf(full, free, full, free), wrapper(twentyOne)))
        assertEquals(listOf("0 g", twentyOne).map(::listOf), placed(listOf(free, full), wrapper(twentyOne)))
        val exact = line.repeat(491) + "/W0 Do"
        assertEquals("room for exactly all of it", listOf(listOf("0 g"), listOf("0 g")), placed(listOf(exact, exact), wrapper(twentyOne)))

        val drawings = Array(20) { wrapper((line + it).padEnd(15_000)) }
        val all = (0..20).joinToString(" ") { "/W$it Do" }
        val sheets = placed(listOf(all, all, all), *drawings, wrapper("/X0 Do".padEnd(15_000)))
        assertEquals("what stays whole takes no work from the next page", listOf(listOf("/X0 Do"), listOf("0 g"), listOf("0 g")), sheets.map { forms -> forms.filterNot { it.startsWith(line) } })
        assertEquals(listOf(21, 21, 21), sheets.map { it.size })

        val noise = "%" + String(CharArray(60_000) { '0' + Random(it).nextInt(10) }) + "\nBT /F1 9 Tf ET"
        fun packed(content: String) = binary("/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<</Font<<>>>>/Filter/FlateDecode", deflated(content))
        val borrowing = wrapper("/N Do", resources = "/Font<</F1<<>>>>/XObject<</N 14 0 R>>")
        val faulty = placed(listOf("/W0 Do /W1 Do", "/W2 Do", "/W1 Do"), packed("0 g ".repeat(1_100_000)), borrowing, packed("BT /F0 9 Tf ET"), packed(noise))
        assertEquals("a wrapper that lends a name stays, however late the name comes", listOf("/N Do", "/W2 Do", "/N Do"), faulty.map { it.last() })
    }

    @Test
    fun aPartFoundOnlyByARepairIsLaidFlatToo() {
        val circle = "5 5 9 9 re f /X0 Do"
        for ((found, expected) in listOf(wrapper("1 w /X0 Do") to "0 g", wrapper(circle, resources = "/XObject<</X0 10 0 R>>") to circle)) assertEquals(listOf(listOf("0 g"), listOf(expected)), sheetsAfterARepair(found))
    }

    @Test
    fun theWorkForThePartsOfAPageEndsFromTheOutsideIn() {
        fun long(content: String) = content.padEnd(15_000)
        fun calling(first: Int, count: Int) = wrapper(long((0 until count).joinToString(" ") { "/N$it Do" }), resources = (0 until count).joinToString("", "/XObject<<", ">>") { "/N$it ${first + it} 0 R" })
        fun named(names: Int, vararg forms: String) = sheetOf(page(resources = (0 until names).joinToString("", "/XObject<<", ">>") { "/N$it ${7 + it} 0 R" }), stream((0 until names).joinToString(" ") { "/N$it Do" }), *forms)
        val last = Array(20) { wrapper(long("/X0 Do % $it")) }
        val alone = named(20, *last).forms.map { it.content.trimEnd() }
        val nested = named(2, calling(9, 17), calling(9, 17), *last.copyOf(17).requireNoNulls())

        assertEquals("the work ends with the eighteenth", listOf("0 g", "/X0 Do % 18", "/X0 Do % 19"), alone)
        assertEquals("both outer ones are taken apart before the inner ones", 0, nested.forms.count { "/N0 Do" in it.content })
        assertEquals(2, depthOf(nested.page))
    }

    @Test
    fun aSheetOfOurOwnIsLaidFlatHoweverManyPagesItHolds() {
        val lines = "0 0 m 1 1 l S\n".repeat(600)
        val wide = " ".repeat(270_000)
        fun placed(content: String, length: Int = content.length) = sheetOf(
            page("/PieceInfo ${piece("/Base<</Streams 1/Length $length>>")}", "/XObject<</X0 6 0 R/W 7 0 R>>"), stream(content), wrapper("1 w /X0 Do")
        ).forms.map { it.content }

        for (content in listOf("$lines/X0 Do /X0 Do", "/X0 Do /X0 Do$wide")) {
            assertEquals(listOf("0 g"), placed(content))
            assertEquals("another program has changed it", content.trimEnd(), placed(content, content.length + 1).single().trimEnd())
        }
        for (content in listOf("$lines/W Do", "/W Do$wide")) assertEquals("nothing is taken apart on a full one", listOf("1 w /X0 Do"), placed(content))
    }

    @Test
    fun onlyASmallPlainWrapperIsDissolved() {
        val dissolved = listOf("", "/Matrix[2 0 0 2 0 0]", "/Matrix[1 0 0 1 5 5]/PieceInfo<</Other<</Private 1>>>>")
        val kept = listOf(
            "/OC 7 0 R", "/Ref<<>>", "/Group<</S/Transparency>>", "/Matrix[1 0 0]", "/Matrix[1 0 0 1 (a) 0]", layer()
        )
        fun forms(entries: String, content: String = "q /X0 Do Q") =
            sheetOf(page(resources = "/XObject<</W 8 0 R>>"), stream("/W Do"), "<</Type/OCG/Name(a)>>", wrapper(content, entries)).forms.map { it.content }

        for (entries in dissolved) assertEquals(entries, listOf("0 g"), forms(entries))
        for (entries in kept) assertEquals(entries, listOf("q /X0 Do Q"), forms(entries))
        for (box in listOf("[0 0 200]", "[0 0 (a) 200]", " null")) {
            assertEquals(box, listOf("q /X0 Do Q"), sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper("q /X0 Do Q", box = box)).forms.map { it.content })
        }
        assertEquals(listOf("q /X0 Do Q"), forms("/Resources null"))
        assertEquals(listOf("0 g"), forms("", "/X0 Do".padEnd(16_000)))
        assertEquals(1, forms("", "/X0 Do".padEnd(17_000)).single().split("/X0 Do").size - 1)
        assertEquals(listOf("0 0 5 5 re f"), forms("", "0 0 5 5 re f"))
        fun stored(bytes: Int) = binary("/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<</XObject<</X0 6 0 R>>>>/Filter/ASCIIHexDecode", hex("/X0 Do".padEnd(bytes / 2).toByteArray()))
        for ((bytes, content) in mapOf(16_000 to "0 g", 17_000 to "/X0 Do")) {
            assertEquals("$bytes", listOf(content), sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), stored(bytes)).forms.map { it.content.trim() })
        }
    }

    @Test
    fun aDissolvedWrapperKeepsItsMatrixAndItsBox() {
        val sheet = sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper("q /X0 Do Q", "/Matrix[0.50 0 0 0.5 3 4]", "[1 2 30 40]"))

        assertTrue(sheet.content, ".5 0 0 .5 3 4 cm\n1 2 m\n30 2 l\n30 40 l\n1 40 l\nh\nW n" in sheet.content)
        assertEquals(listOf("0 g"), sheet.forms.map { it.content })
    }

    @Test
    fun wrappersInACircleOrVeryDeepAreNotFollowedForever() {
        val circle = sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper("/W Do", resources = "/XObject<</W 7 0 R>>"))
        val drawing = sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper("5 5 9 9 re f /W Do", resources = "/XObject<</W 7 0 R>>"))
        val chain = (7..90).map { wrapper("/W Do", resources = "/XObject<</W ${if (it == 90) 6 else it + 1} 0 R>>") }.toTypedArray()
        val deep = sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), *chain)

        assertEquals(listOf("/W Do"), circle.forms.map { it.content })
        assertEquals("a circle is not taken apart", listOf(false, true), listOf(drawing.content, drawing.forms.single().content).map { "5 5 9 9 re f" in it })
        assertEquals(21, depthOf(deep.page))
    }

    @Test
    fun aWrapperThatLeadsBackToItselfStaysAsItIs() {
        val wrapper = "5 5 9 9 re f /N Do"
        fun placed(inner: String, vararg more: String) =
            sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper(wrapper, resources = "/XObject<</N 8 0 R/Self 7 0 R>>"), inner, *more).forms.single().content
        fun text(resources: String) = wrapper("0 Tc /B Do", resources = resources)

        assertEquals("its own list does not matter", "0 Tc /B Do", placed(text("/XObject<</B 6 0 R>>")))
        for ((way, objects) in mapOf(
            "through a form" to listOf(text("/XObject<</B 7 0 R>>")),
            "through two" to listOf(text("/XObject<</B 9 0 R>>"), text("/XObject<</B 7 0 R>>")),
            "through a wrapper" to listOf(wrapper("/B Do", resources = "/XObject<</B 9 0 R>>"), text("/XObject<</B 7 0 R>>")),
            "through a pattern" to listOf(text("/Pattern<</B 9 0 R>>"), stream("/W Do", "/PatternType 1/PaintType 1/TilingType 1/BBox[0 0 9 9]/XStep 9/YStep 9/Resources<</XObject<</W 7 0 R>>>>"))
        )) assertEquals(way, wrapper, placed(objects.first(), *objects.drop(1).toTypedArray()))
        val second = wrapper("/X0 Do /N Do", resources = "/XObject<</X0 6 0 R/N 8 0 R>>")
        assertEquals("through the second form it draws", listOf("/X0 Do /N Do"), sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), second, text("/XObject<</B 7 0 R>>")).forms.map { it.content })
        val outer = sheetOf(
            page(resources = "/XObject<</V 9 0 R>>"), stream("/V Do"), wrapper(wrapper, resources = "/XObject<</N 8 0 R>>"), text("/XObject<</B 7 0 R>>"), wrapper("3 w /W Do", resources = "/XObject<</W 7 0 R>>")
        )
        assertEquals("only the one in the circle", listOf(wrapper), outer.forms.map { it.content })
    }

    @Test
    fun aWrapperThatCameAlongWithAnotherPageIsStillTakenApart() {
        val lists = mapOf("a plain one" to "/X0 6 0 R", "one that only lists itself" to "/X0 6 0 R/Self 7 0 R", "one whose part has a circle of its own" to "/X0 10 0 R")
        for ((way, list) in lists) for (content in listOf("/W Do", "/W Do Q")) {
            fun placed(first: String, resources: String) = sheets(
                "[3 0 R 8 0 R]", page(resources = resources), stream(first), wrapper("3 w /X0 Do", resources = "/XObject<<$list>>"),
                page(resources = "/XObject<</W 7 0 R>>", contents = "9 0 R"), stream(content), wrapper("BT 0 Tc ET", resources = "/XObject<</Own 10 0 R>>")
            ).last().forms.map { it.content }

            val after = placed("BT 0 Tc ET /W Do", "/XObject<</W 7 0 R>>")
            assertEquals("$way: $content", placed("0 g", "/ProcSet[/PDF]"), after)
            assertFalse("$way: $content", "3 w /X0 Do" in after)
        }
    }

    @Test
    fun aCircleIsFoundHoweverFarAwayItCloses() {
        val drawn = "5 5 9 9 re f /N Do"
        for ((content, own) in listOf("/W Do" to drawn, "/W Do Q" to "BT 0 Tc ET $drawn", "/W Do" to "BT 0 Tc ET $drawn")) for (length in 97..102) {
            val chain = Array(length) { wrapper("BT 0 Tc ET /N Do", resources = "/XObject<</N ${9 + it} 0 R>>") }
            val sheet = sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream(content), wrapper(own, "/Marker 1", resources = "/XObject<</N 8 0 R>>"), *chain, "7 0 R")
            assertEquals("$content, $own, $length", listOf(if (content == "/W Do") own else content), sheet.forms.map { it.content })
            assertEquals("written once: $content, $own, $length", 2, sheet.text.split("/Marker").size)
        }
    }

    @Test
    fun aCircleThroughLayersThatBecomeOneIsFoundToo() {
        fun placed(first: String) = sheetOf(
            page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper("5 5 9 9 re f /A Do /B Do", resources = "/XObject<</A 8 0 R/B 9 0 R>>"),
            wrapper("/N Do", layer(), resources = "/XObject<</N $first 0 R>>"), wrapper("2 w", layer(), resources = "/Font<<>>")
        ).forms.map { it.content }

        assertEquals("one of them draws the wrapper", listOf("5 5 9 9 re f /A Do /B Do"), placed("7"))
        assertEquals("none of them does", listOf(true), placed("6").map { "/NUE1" in it })
    }

    @Test
    fun aLayerThatLeadsBackToItselfIsNotMadeOneWithTheNext() {
        fun placed(own: String, inner: String, vararg pages: String) = sheets(
            "[3 0 R 7 0 R]", page(resources = "/XObject<</A 8 0 R/B 9 0 R>>"), stream(pages.first()), page(resources = "/XObject<</A 8 0 R/B 9 0 R>>", contents = "11 0 R"),
            wrapper("5 5 9 9 re f /N Do", layer(), resources = "/XObject<</N 10 0 R$own>>"), wrapper("2 w", layer(), resources = "/Font<<>>"), wrapper("0 Tc /B Do", resources = "/XObject<</B $inner 0 R>>"), stream(pages.last())
        ).map { it.forms.size }

        assertEquals("drawn by its own part", listOf(2, 2), placed("", "8", "/A Do /B Do", "/B Do /A Do"))
        assertEquals("only in its list", listOf(1, 1), placed("/Unused 8 0 R", "6", "/A Do /B Do", "/B Do /A Do"))
        assertEquals("one came along with another page", listOf(1, 1), placed("", "6", "/A Do", "/A Do /B Do"))
    }

    @Test
    fun aCircleTakesTheRoomOfTheOthersOnlyOnItsFirstPage() {
        val steps = 20
        val last = "1 w /N Do 0 0 m 1 1 l S"
        fun placed(first: String, second: String): List<List<String>> {
            val both = page(resources = "/XObject<</W 7 0 R/N 10 0 R>>")
            return sheets(
                "[3 0 R 9 0 R]", both, stream("/W Do /N Do"), wrapper(first, resources = "/XObject<</V 8 0 R>>"), wrapper(second, resources = "/XObject<</W 7 0 R>>"), both,
                *Array(steps) { wrapper(if (it == steps - 1) last else "/N Do", resources = "/XObject<</N ${if (it == steps - 1) 6 else 11 + it} 0 R>>") }
            ).map { sheet -> sheet.forms.map { it.content.trimEnd() } }
        }

        assertEquals("the parts", listOf(listOf("/V Do /V Do", last), listOf("/V Do /V Do", "0 g")), placed("/V Do /V Do", "/W Do /W Do"))
        assertEquals("the bytes", listOf(listOf("/V Do", "/N Do"), listOf("/V Do", "0 g")), placed("/V Do".padEnd(15_000), "/W Do".padEnd(15_000)))
    }

    @Test
    fun whatAWrapperTakesAlongIsNotOpenedForIt() {
        val fonts = 60
        val widths = "500 ".repeat(2_000)
        for (content in listOf("/W Do", "/W Do Q")) {
            val file = source(
                page(resources = "/XObject<</W 7 0 R>>"), stream(content), wrapper("/N Do", resources = "/XObject<</N 8 0 R>>"),
                wrapper("0 Tc", resources = (0 until fonts).joinToString("", "/Font<<", ">>") { "/F$it ${9 + it} 0 R" }), *Array(fonts) { "<</Type/Font/Subtype/Type1/BaseFont/F$it/Widths[$widths]>>" }
            )
            val taken = TestMemory.allocatedBy { TestSheets.flat(file, temp.newFile(), IDENTITY) }
            assertTrue("$content: $taken", taken < 2_000_000)
        }
    }

    @Test(timeout = 20_000)
    fun twoLargeWrappersThatPlaceEachOtherAreReadOnceOnAPage() {
        fun wrapper(next: Int) = stream("${"0 0 m 1 1 l S\n".repeat(20_000)}/W$next Do", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<</XObject<</W4 4 0 R/W5 5 0 R>>>>")

        assertEquals(listOf("q /W4 Do Q Q"), lastSheet(60, { "/Resources<</XObject<</W4 4 0 R>>>>/Contents 3 0 R" }, stream("q /W4 Do Q Q"), wrapper(5), wrapper(4)))
    }

    @Test
    fun whatAFormLeavesOpenEndsBeforeTheNextOne() {
        fun placed(content: String) = inBox(sheetOf(page(), stream(content)))

        assertEquals("the page ends it after the last one", "/Fm1 Do", placed("/X0 Do"))
        assertEquals("q\n/Fm1 Do\nBT\nET\nQ\n/Fm1 Do", placed("/X0 Do /X0 Do"))
        assertEquals("before a line too, but not after it", "q\n/Fm1 Do\nBT\nET\nQ\n5 5 m 9 9 l S", placed("/X0 Do 5 5 m 9 9 l S").replace("\n 5", "\n5").replace("m\n ", "m ").replace("l\n ", "l "))
        assertEquals("q\n3 w\n/Fm1 Do\nBT\nET\nQ\nq\n3 w\n/Fm1 Do\nQ", placed("3 w /X0 Do /X0 Do").replace("\n ", "\n"))
    }

    @Test
    fun anEmptyTextIsLeftOutAndDoesNotGrow() {
        val expected = sheetOf(page(), stream("/X0 Do /X0 Do")).content
        for (content in listOf("q /X0 Do BT ET Q /X0 Do", "BT ET /X0 Do BT ET BT ET /X0 Do 0 0 m n BT ET", "BT /X0 Do ET ET /X0 Do BT")) {
            assertEquals(content, expected, sheetOf(page(), stream(content)).content)
        }
        for (text in listOf("BT 0 Tc ET", "BT /F0 9 Tf ET", "BT 5 5 Td ET", "BT () Tj ET")) {
            assertEquals(text, listOf("/X0 Do $text"), sheetOf(page(), stream("/X0 Do $text")).forms.map { it.content })
        }
        val lines = "0 0 m 1 1 l S\n".repeat(600)
        val wrapped = sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("$lines/W Do BT ET"), wrapper("q 2 w /X0 Do BT ET Q", resources = "/XObject<</X0 6 0 R>>"))
        assertTrue("wrappers with it become one form", "0 g" in wrapped.forms.single().content)
    }

    @Test
    fun aFormStaysWhereItBorrowsAName() {
        val offered = listOf("Font" to "F0", "ExtGState" to "G0", "ColorSpace" to "C0", "Pattern" to "P0", "Shading" to "S0", "Properties" to "M0")
            .joinToString("") { (category, name) -> "/$category<</$name<</Kept true>>>>" }
        val other = "/Font<</F1<<>>>>/ExtGState<</G1<<>>>>/ColorSpace<</C1<<>>>>/Pattern<</P1<<>>>>/Shading<</S1<<>>>>/Properties<</M1<<>>>>/XObject<</X2 6 0 R>>"
        val borrowing = listOf(
            "BT /F0 9 Tf (a) Tj ET", "/G0 gs", "/C0 cs 1 sc", "/C0 CS 1 SC", "/P0 scn", "1 /P0 SCN", "/S0 sh", "/OC /M0 BDC EMC", "/Mark /M0 DP", "/X1 Do BT 0 Tc ET",
            "BI /W 1 /H 1 /BPC 8 /CS /C0 ID x EI", "BT ] /F0 9 Tf ET", "BT 1 2 /F0 9 Tf ET", ">> /OC /M0 BDC EMC"
        )
        val free = listOf(
            "0 g", "/DeviceRGB cs 1 0 0 sc", "1 0 0 scn", "/Span <</A 1>> BDC EMC", "/Mark BMC EMC", "q 5 5 m 9 9 l S Q", "/G9 gs", "/X9 Do BT 0 Tc ET", "BI /W 1 /H 1 /BPC 8 /CS /G ID x EI"
        )
        fun onPage(vararg forms: String) = sheetOf(page(resources = "$offered/XObject<</N 7 0 R/X1 6 0 R>>"), stream("/N Do"), *forms).forms.single()
        fun inWrapper(form: String) =
            sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper("/N Do", resources = "$offered/XObject<</N 8 0 R/X1 6 0 R>>"), form).forms.single()
        fun behindWrapper(form: String) =
            sheetOf(page(resources = "$offered/XObject<</W 7 0 R/X1 6 0 R>>"), stream("/W Do"), wrapper("/N Do", resources = "/XObject<</N 8 0 R>>"), form).forms.single()
        fun between(resources: String) = wrapper("BT 0 Tc ET /D Do", resources = resources)

        for (content in borrowing) {
            for (form in listOf(bareForm(content), wrapper(content, resources = "/ProcSet[/PDF]"), wrapper(content, resources = other))) {
                for ((kept, expected) in listOf(onPage(form) to "/N Do", inWrapper(form) to "/N Do", behindWrapper(form) to "/W Do", onPage(between("/XObject<</D 8 0 R>>"), form) to "/N Do")) {
                    assertEquals(content, expected, kept.content)
                    assertNotNull(content, kept.dictionary.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.Font))
                }
            }
            val knowing = wrapper(content, resources = "$offered/XObject<</X1 6 0 R>>")
            for (form in listOf(onPage(knowing), inWrapper(knowing), behindWrapper(knowing))) assertEquals(content, form.content)
            assertEquals("BT 0 Tc ET /D Do", onPage(between("$offered/XObject<</D 8 0 R/X1 6 0 R>>"), bareForm(content)).content)
        }
        for (content in free) {
            for (form in listOf(bareForm(content), wrapper(content, resources = "/ProcSet[/PDF]"))) {
                for (taken in listOf(onPage(form), inWrapper(form), behindWrapper(form))) assertEquals(content, taken.content)
            }
        }
    }

    @Test(timeout = 20_000)
    fun theSearchForBorrowedNamesEnds() {
        fun placed(vararg forms: String) = sheetOf(page(resources = "/Font<</F0<<>>>>/XObject<</N 7 0 R>>"), stream("/N Do"), *forms).forms.single().content
        fun calling(vararg next: Int) =
            wrapper(next.indices.joinToString("", "BT 0 Tc ET") { " /D$it Do" }, resources = next.withIndex().joinToString("", "/XObject<<", ">>") { (index, number) -> "/D$index $number 0 R" })
        val last = wrapper("BT 0 Tc ET", resources = "/Font<<>>")
        fun chain(length: Int) = placed(*Array(length - 1) { calling(it + 8) }, last)
        fun many(count: Int) = placed(calling(*IntArray(count) { it + 8 }), *Array(count) { last })

        assertEquals("BT 0 Tc ET /D0 Do", placed(calling(8), calling(7)))
        assertEquals("BT 0 Tc ET /D0 Do", chain(128))
        assertEquals("/N Do", chain(129))
        assertEquals("/N Do", chain(3_000))
        assertTrue("every part is judged once, however many there are", many(3_000).startsWith("BT 0 Tc ET /D0 Do /D1 Do"))
        assertEquals("BT 0 Tc ET /D0 Do /D1 Do", placed(*Array(60) { calling(it + 8, it + 8) }, last))
        val circle = sheetOf(
            page(resources = "/Font<</F0<<>>>>/XObject<</N 7 0 R/P 9 0 R>>"), stream("/N Do /P Do"), wrapper("BT 0 Tc ET /A Do /C Do", resources = "/XObject<</A 8 0 R/C 9 0 R>>"),
            wrapper("BT 0 Tc ET /B Do", resources = "/XObject<</B 7 0 R>>"), *Array(20) { calling(it + 10) }, last
        )
        assertEquals("a part met in a circle is judged by itself", listOf("BT 0 Tc ET /A Do /C Do", "BT 0 Tc ET /D0 Do"), circle.forms.map { it.content })
        assertEquals("BT 0 Tc ET /D0 Do /D1 Do", placed(calling(8, 9), calling(9), last))
        fun named(count: Int, resources: String = "/Font<<>>") = wrapper((1..count).joinToString(" ") { "/G$it gs" }, resources = resources)
        assertTrue(placed(named(10_000)).startsWith("/G1 gs /G2 gs"))
        assertEquals("/N Do", placed(named(10_001)))
        assertTrue("the page offers nothing but the form", sheetOf(page(resources = "/XObject<</N 7 0 R>>"), stream("/N Do"), named(10_001)).forms.single().content.startsWith("/G1 gs /G2 gs"))
        assertTrue("the form knows all of it", placed(named(10_001, "/Font<</F0<<>>>>")).startsWith("/G1 gs /G2 gs"))
        assertEquals(1_000_000, placed(wrapper("0 g ".repeat(250_000), resources = "/Font<<>>")).length)
        assertEquals(4_400_000, placed(wrapper("0 g ".repeat(1_100_000), resources = "/Font<<>>")).length)
        assertEquals(4_400_000, placed(bareForm("0 g ".repeat(1_100_000))).length)
        assertEquals("/N Do", placed(bareForm("0 g ".repeat(4_200_000))))
        assertEquals(4_400_000, placed(wrapper("0 g ".repeat(1_100_000), resources = "/Font<</F0<<>>>>")).length)
    }

    @Test
    fun aBorrowedNameIsFoundOnEveryWay() {
        val font = "/Font<</F0<<>>>>"
        val borrower = bareForm("BT /F0 9 Tf ET")
        val harmless = wrapper("BT 0 Tc ET", resources = "/Font<<>>")
        fun placed(content: String, forms: String, vararg inner: String) =
            sheetOf(page(resources = "/Font<</F0<<>>/F9<<>>>>/XObject<</N 7 0 R>>"), stream("/N Do"), wrapper(content, resources = "/XObject<<$forms>>"), *inner).forms.single().content
        fun calling(resources: String) = wrapper("BT 0 Tc ET /D Do", resources = "/XObject<</D 10 0 R>>$resources")
        fun twoWays(first: String, second: String) = placed("BT 0 Tc ET /A Do /B Do", "/A 8 0 R/B 9 0 R", first, second, borrower)

        assertEquals("BT 0 Tc ET /A Do /B Do", twoWays(calling(font), calling(font)))
        assertEquals("/N Do", twoWays(calling(font), calling("")))
        assertEquals("/N Do", twoWays(calling(""), calling(font)))
        assertEquals("the nearest one borrows", "/N Do", placed("BT 0 Tc ET /A Do", "/A 8 0 R/D 9 0 R", calling(""), harmless, borrower))
        assertEquals("only the farther one borrows", "BT 0 Tc ET /A Do", placed("BT 0 Tc ET /A Do", "/A 8 0 R/D 9 0 R", calling(""), borrower, harmless))
        assertEquals(4_400_000, sheetOf(page(resources = "/XObject<</N 7 0 R>>"), stream("/N Do"), wrapper("0 g ".repeat(1_100_000), resources = "/Font<<>>")).forms.single().content.length)
    }

    @Test
    fun aNameIsBorrowedThroughAPatternAMaskOrAGlyphToo() {
        val ways = mapOf(
            "/P1 scn" to "/Pattern<</P1 8 0 R>>", "/G1 gs" to "/ExtGState<</G1<</SMask<</S/Luminosity/G 9 0 R>>>>>>", "BT /T1 9 Tf ET" to "/Font<</T1<</CharProcs<</a 8 0 R>>>>>>"
        )
        fun placed(way: String, resources: String, drawing: String, own: String = "") = sheetOf(
            page(resources = "/Font<</F0<<>>>>/XObject<</N 7 0 R>>"), stream("/N Do"), wrapper(way, resources = resources),
            stream(drawing, "/PatternType 1$own"), stream(drawing, "/Type/XObject/Subtype/Form/BBox[0 0 200 200]$own")
        ).forms.single().content

        for ((way, resources) in ways) {
            assertEquals("/N Do", placed(way, resources, "BT /F0 9 Tf ET"))
            assertEquals("/N Do", placed(way, resources, "BT /F0 9 Tf ET", "/Resources<</ProcSet[/PDF]>>"))
            assertEquals(way, placed(way, resources, "BT /F9 9 Tf ET"))
            assertEquals(way, placed(way, resources, "BT /F0 9 Tf ET", "/Resources<</Font<</F0<<>>>>>>"))
        }
        assertEquals("BT /T1 9 Tf ET", placed("BT /T1 9 Tf ET", "/Font<</T1<</CharProcs<</a 8 0 R>>/Resources<<>>>>>>", "BT /F0 9 Tf ET"))
    }

    @Test
    fun aNameIsFoundWhereverItStandsInAPart() {
        fun placed(form: String) = sheetOf(page(resources = "/Font<</F0<<>>>>/XObject<</N 7 0 R>>"), stream("/N Do"), form).forms.single().content.take(5)
        val late = " ".repeat(200_000)

        assertEquals("/N Do", placed(wrapper("${late}BT /F0 9 Tf ET", resources = "/Font<<>>")))
        assertEquals("/N Do", placed(bareForm("${late}BT /F0 9 Tf ET")))
        assertEquals("     ", placed(bareForm("${late}BT /F9 9 Tf ET")))
        assertEquals("/N Do", placed(wrapper("BT /F#30 9 Tf ET", resources = "/Font<<>>")))
        assertEquals("one name in two roles", "/N Do", placed(wrapper("BT /F0 9 Tf ET /F0 gs", resources = "/Font<<>>")))
        assertEquals("only the name of a tag", "/F0 B", placed(wrapper("/F0 BMC EMC", resources = "/Font<<>>")))
        assertEquals("only the text of a string", "BT (/", placed(wrapper("BT (/F0 ) Tj ET", resources = "/Font<<>>")))
    }

    @Test
    fun everyPartIsSearchedWhereverItStands() {
        val text = "BT /F0 9 Tf ET"
        val noise = "%" + String(CharArray(60_000) { '0' + Random(it).nextInt(10) }) + "\n"
        fun form(content: String, resources: String = "/Resources<</Font<<>>>>") = binary("/Type/XObject/Subtype/Form/BBox[0 0 200 200]$resources/Filter/FlateDecode", deflated(content))
        fun isFoundInTheLast(vararg forms: String, order: List<Int> = forms.indices.toList()): Boolean {
            val pages = order.map { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources<</Font<</F0<<>>>>/XObject<</N ${4 + it} 0 R>>>>/Contents 3 0 R>>" }
            val first = 4 + forms.size
            val file = RawPdf.write(
                temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[${pages.indices.joinToString(" ") { "${first + it} 0 R" }}]/Count ${pages.size}>>", stream("/N Do"), *forms, *pages.toTypedArray()
            )
            return PdfDocument(PdfReader(TestSheets.flat(file, temp.newFile(), IDENTITY))).use { pdf ->
                val placed = pdf.getPage(pages.size).resources.pdfObject.getAsDictionary(PdfName.XObject)
                String(placed.getAsStream(placed.keySet().single()).bytes, Charsets.ISO_8859_1).trim() == "/N Do"
            }
        }
        val half = form("0 g ".repeat(300_000))
        val long = form("0 g ".repeat(1_100_000))
        val large = form(noise + text)

        assertTrue("16 KB is not enough for it", deflated(noise).size > 16 * 1024)
        assertTrue(isFoundInTheLast(large))
        assertTrue("behind many others", isFoundInTheLast(long, half, half, long, large))
        assertFalse("where the parts are whole", isFoundInTheLast(long, half, form(noise + text, "/Resources<</Font<</F0<<>>>>>>")))
        assertTrue("one without resources", isFoundInTheLast(long, form(noise + text, "")))
        assertTrue("at the end of a long one", isFoundInTheLast(form("0 g ".repeat(1_100_000) + text)))
        assertTrue("the same part on several pages", isFoundInTheLast(long, large, form("0 g"), order = listOf(0, 1, 2, 1)))
        assertFalse(isFoundInTheLast(long, large, form("0 g"), order = listOf(0, 1, 1, 2)))
        val limit = 16 * 1024 * 1024
        assertEquals("a part of more than 16 MB stays with its page", listOf(false, true), listOf(limit - 1, limit).map { isFoundInTheLast(form("0 g".padEnd(it))) })
    }

    @Test
    fun partsWithoutAListOfTheirOwnAreJudgedWhereTheyAreUsed() {
        fun placed(resources: String, vararg forms: String, content: String = "BT 0 Tc ET /A0 Do") =
            sheetOf(page(resources = "/Font<</F0<<>>/F9<<>>>>/XObject<</N 7 0 R>>"), stream("/N Do"), wrapper(content, resources = resources), *forms).forms.single().content
        fun calling(vararg names: String) = bareForm(names.joinToString(" ") { "/$it Do" })
        val ways = 40
        val list = (0..ways).joinToString("", "/XObject<<", ">>") { "/A$it ${8 + 2 * it} 0 R/B$it ${9 + 2 * it} 0 R" }
        fun fan(last: String) = Array(2 * ways) { calling("A${it / 2 + 1}", "B${it / 2 + 1}") } + arrayOf(last, last)

        assertEquals("what they use is around them", "BT 0 Tc ET /A0 Do", placed("/XObject<</A0 8 0 R/A1 9 0 R>>/Font<</F0<<>>>>", calling("A1"), bareForm("BT /F0 9 Tf ET")))
        assertEquals("/N Do", placed("/XObject<</A0 8 0 R/A1 9 0 R>>/Font<</F1<<>>>>", calling("A1"), bareForm("BT /F0 9 Tf ET")))
        val twoPlaces = arrayOf(wrapper("BT 0 Tc ET /A1 Do", resources = "/Font<</F0<<>>>>"), wrapper("BT 0 Tc ET /D Do /A2 Do", resources = "/XObject<</D 8 0 R/A2 10 0 R>>"), bareForm("BT /F0 9 Tf ET"))
        for ((content, expected) in listOf("BT 0 Tc ET /A0 Do" to "BT 0 Tc ET /A0 Do", "BT 0 Tc ET /A1 Do" to "/N Do", "BT 0 Tc ET /A0 Do /A1 Do" to "/N Do")) {
            assertEquals("the same part in two places", expected, placed("/XObject<</A0 8 0 R/A1 9 0 R>>", *twoPlaces, content = content))
        }
        assertEquals("in a circle", "/N Do", placed("/XObject<</A0 8 0 R/A1 9 0 R>>", calling("A1"), bareForm("/A0 Do BT /F0 9 Tf ET")))
        val listed = wrapper("BT /F0 9 Tf ET", resources = "/ProcSet[/PDF]")
        assertEquals("one with a list that lacks it too", "BT 0 Tc ET /A0 Do", placed("/XObject<</A0 8 0 R>>/Font<</F0<<>>>>", listed))
        assertEquals("/N Do", placed("/XObject<</A0 8 0 R>>/Font<</F1<<>>>>", listed))
        val missingElsewhere = wrapper("BT /F7 9 Tf ET /A1 Do", resources = "/Font<</F0<<>>>>")
        assertEquals("the second way to it matters too", "/N Do", placed("/XObject<</A0 8 0 R/A1 9 0 R>>", missingElsewhere, bareForm("BT /F0 9 Tf ET"), content = "BT 0 Tc ET /A0 Do /A1 Do"))
        assertEquals("/N Do", placed("/XObject<</A0 8 0 R/A1 9 0 R>>", bareForm("/F0 gs"), wrapper("BT /F0 9 Tf ET", resources = "/ProcSet[/PDF]"), content = "BT 0 Tc ET /A1 Do /A0 Do"))
        fun users(count: Int) = placed(
            (0 until count).joinToString("", "/XObject<<", "/X0 6 0 R>>") { "/A$it ${8 + it} 0 R" }, *Array(count) { bareForm("/X0 Do % $it") }, content = (0 until count).joinToString(" ", "BT 0 Tc ET ") { "/A$it Do" }
        )
        assertTrue("one after the other, not one in the other", users(999).startsWith("BT 0 Tc ET /A0 Do /A1 Do"))
        assertEquals("/N Do", users(1_000))
        assertEquals("too many ways to follow", "/N Do", placed(list, *fan(bareForm("0 g"))))
        assertEquals("BT 0 Tc ET /A0 Do", placed(list, *fan(bareForm("0 g")).copyOfRange(2 * ways - 12, 2 * ways + 2)))
    }

    @Test
    fun theLettersOfADrawnFontAreJudgedTogether() {
        fun font(letters: Iterable<Int>, more: String = "") = "/Font<</T1<</CharProcs<<${letters.joinToString("") { "/a$it $it 0 R" }}>>$more>>>>"
        fun placed(resources: String, vararg letters: String) =
            sheetOf(page(resources = "/Font<</F0<<>>>>/XObject<</N 7 0 R/X9 6 0 R>>"), stream("/N Do"), wrapper("BT /T1 9 Tf ET", resources = resources), *letters).forms.single().content
        val plain = stream("0 0 9 9 re f")
        val picture = stream("BI /W 1 /H 1 /IM true ID x EI")
        val borrowing = stream("/X9 Do")

        assertEquals("BT /T1 9 Tf ET", placed(font(8..1_007), *Array(1_000) { if (it % 2 == 0) plain else picture }))
        assertEquals("more than any font can use", "/N Do", placed(font(8..1_008), *Array(1_001) { plain }))
        assertEquals("one letter is enough", "/N Do", placed(font(8..1_007), *Array(999) { plain }, borrowing))
        assertEquals("a letter in its own font", "BT /T1 9 Tf ET", placed(font(8..9), stream("BT /T1 9 Tf ET"), plain))
        assertEquals("/N Do", placed(font(8..9), stream("BT /T1 9 Tf ET"), borrowing))
        assertEquals("a list of its own on one of them", "BT /T1 9 Tf ET", placed(font(8..9), plain, stream("/X9 Do", "/Resources<</XObject<</X9 6 0 R>>>>")))
        assertEquals("/N Do", placed(font(8..9), stream("/X8 Do", "/Resources<</XObject<</X8 6 0 R>>>>"), borrowing))
        assertEquals("the font has a list", "BT /T1 9 Tf ET", placed(font(8..8, "/Resources<<>>"), borrowing))
        assertEquals("one name in two roles", "/N Do", placed(font(8..9), borrowing, stream("/X9 gs")))
        val (harmless, second) = listOf(8, 9).map { "<</CharProcs<</a$it $it 0 R>>>>" }
        assertEquals("the second font", "/N Do", sheetOf(
            page(resources = "/Font<</F0<<>>>>/XObject<</N 7 0 R/X9 6 0 R>>"), stream("/N Do"), wrapper("BT /T1 9 Tf /T2 9 Tf ET", resources = "/Font<</T1$harmless/T2$second>>"), plain, borrowing
        ).forms.single().content)
    }

    @Test(timeout = 5_000)
    fun theFormsAreReadOnceAndOnlyWhereItMatters() {
        val count = 1_000
        val large = deflated("0 g ".repeat(1_500_000))
        fun placed(content: String, forms: Int): String {
            val names = (0 until forms).joinToString("", "/XObject<<", ">>") { "/N$it ${5 + it} 0 R" }
            val pages = (0 until count).map { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources 3 0 R/Contents ${5 + forms + it} 0 R>>" }
            val contents = (0 until count).map { stream(content.replace("/N", "/N${it % forms}")) }
            val form = binary("/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<<>>/Filter/FlateDecode", large)
            val first = 5 + forms + count
            val file = RawPdf.write(
                temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[${pages.indices.joinToString(" ") { "${first + it} 0 R" }}]/Count $count>>",
                "<</Font<</F0 4 0 R>>$names>>", "<</Type/Font>>", *Array(forms) { form }, *contents.toTypedArray(), *pages.toTypedArray()
            )
            PdfDocument(PdfReader(TestSheets.flat(file, temp.newFile(), IDENTITY))).use { pdf ->
                assertEquals(count, pdf.numberOfPages)
                val placed = pdf.getPage(count).resources.pdfObject.getAsDictionary(PdfName.XObject).getAsStream(PdfName("Fm1"))
                return String(placed.bytes, Charsets.ISO_8859_1).take(12).trim()
            }
        }

        assertEquals("one form on every page", "0 g 0 g 0 g", placed("/N Do", 1))
        assertEquals("a form of its own under the text of every page", "/N999 Do BT", placed("/N Do BT 0 Tc ET", count))
    }

    @Test(timeout = 20_000)
    fun manySmallPartsOfManyPagesAreReadOnce() {
        val (count, parts) = 1_000 to 900
        val drawing = binary("/Filter/FlateDecode", deflated("0 g ".repeat(15_000)))
        val symbol = binary("/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<<>>/Filter/FlateDecode", deflated("0 g ".repeat(15_000)))
        fun placed(part: String, use: String, resources: String): String {
            val pages = List(count) { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources 3 0 R/Contents ${4 + parts + count + it} 0 R>>" }
            val first = 4 + parts + 2 * count
            val file = RawPdf.write(
                temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[${pages.indices.joinToString(" ") { "${first + it} 0 R" }}]/Count $count>>",
                "<</Font<</F0 1 0 R>>/XObject<<${pages.indices.joinToString("") { "/N$it ${4 + parts + it} 0 R" }}>>>>", *Array(parts) { part },
                *Array(count) { stream("$use % $it", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<<$resources>>") }, *Array(count) { stream("/N$it Do") }, *pages.toTypedArray()
            )
            return PdfDocument(PdfReader(TestSheets.flat(file, temp.newFile(), IDENTITY))).use { pdf ->
                assertEquals(count, pdf.numberOfPages)
                String(pdf.getPage(count).resources.pdfObject.getAsDictionary(PdfName.XObject).getAsStream(PdfName("Fm1")).bytes, Charsets.ISO_8859_1).trim()
            }
        }
        val list = (0 until parts).joinToString("") { "/a$it ${4 + it} 0 R" }

        assertEquals("the letters of a drawn font", "BT /T1 9 Tf ET % 999", placed(drawing, "BT /T1 9 Tf ET", "/Font<</T1<</CharProcs<<$list>>>>>>"))
        val using = binary("/Filter/FlateDecode", deflated("/a0 Do" + " ".repeat(60_000)))
        assertEquals("letters that need the form", "BT /T1 9 Tf ET % 999", placed(using, "BT /T1 9 Tf ET", "/XObject<</a0 4 0 R>>/Font<</T1<</CharProcs<<$list>>>>>>"))
        val uses = (0 until parts).joinToString(" ") { "/a$it Do" }
        assertEquals("symbols", "BT 0 Tc ET $uses % 999", placed(symbol, "BT 0 Tc ET $uses", "/XObject<<$list>>"))
    }

    @Test(timeout = 20_000)
    fun theLongListsOfManyPagesAreLookedThroughOnce() {
        val picture = stream("x", "/Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceGray/BitsPerComponent 8")
        val fonts = (0 until 3_000).joinToString("") { "/F$it 1 0 R" }
        val drawing = stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<</Font<<$fonts>>>>")
        fun irregular(listed: String, count: Int, pages: Int): String {
            val names = (0 until count).joinToString("") { "/N$it ${5 + it} 0 R" }
            val wrappers = Array(pages) { stream("BT 0 Tc ET % $it", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources 4 0 R") }
            return lastSheet(pages, { "/Resources<</XObject<</W ${5 + count + it} 0 R>>>>/Contents 3 0 R" }, stream("q /W Do Q Q"), "<</XObject<<$names>>>>", *Array(count) { listed }, *wrappers).single()
        }

        val listing = stream("BT 0 Tc ET", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources 4 0 R")
        for ((listed, count, pages) in listOf(Triple(picture, 25_000, 300), Triple(drawing, 250, 600), Triple(listing, 2_000, 300))) {
            val content = irregular(listed, count, pages)
            assertTrue(content, content.startsWith("q") && "BT 0 Tc ET % ${pages - 1}" in content && "/W Do" !in content)
        }
        val listings = 2_000
        fun takenApart(resources: String): List<String> {
            val names = (0 until listings).joinToString("", "<<", ">>") { "/N$it ${6 + it} 0 R" }
            val form = stream("BT 0 Tc ET", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources $resources")
            val wrappers = Array(300) { stream("/N7 Do % $it", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<</XObject<</N7 13 0 R>>>>") }
            return lastSheet(300, { "/Resources<</XObject<</W ${6 + listings + it} 0 R>>>>/Contents 3 0 R" }, stream("/W Do"), names, "<</XObject 4 0 R>>", *Array(listings) { form }, *wrappers)
        }
        for (resources in listOf("5 0 R", "<</XObject 4 0 R>>")) assertEquals("the forms of every wrapper list each other", listOf("BT 0 Tc ET"), takenApart(resources))
        val (count, colors) = 500 to (0 until 50_000).joinToString("") { "/C$it/DeviceGray" }
        val wrappers = Array(count) { stream("/X0 Do % $it", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources 4 0 R") }
        val list = "<</ColorSpace<<$colors>>/XObject<</X0 5 0 R${(0 until count).joinToString("") { "/W$it ${6 + it} 0 R" }}>>>>"
        val content = stream((0 until count).joinToString(" ") { "/W$it Do" })
        assertEquals("one list for the page and all its parts", listOf("0 g"), lastSheet(100, { "/Resources 4 0 R/Contents 3 0 R" }, content, list, stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<<>>"), *wrappers))
    }

    @Test(timeout = 20_000)
    fun whatIsKnownOfAPartIsNotReadAgainOnEveryPage() {
        val parts = 100
        fun names(prefix: String, count: Int, number: (Int) -> Int) = (0 until count).joinToString("") { "/$prefix$it ${number(it)} 0 R" }
        fun part(content: String, resources: String) = stream(content, "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources$resources")
        val content = stream((0 until parts).joinToString(" ") { "/S$it Do" })
        val placed = "/XObject<<${names("S", parts) { 5 + it }}>>"
        val fonts = "/Font<<${names("F", 2_100) { 1 }}>>"
        fun shared(list: String, resources: String) =
            lastSheet(400, { "/Resources 4 0 R/Contents 3 0 R" }, content, "<<$list>>", *Array(parts) { part("BT /F0 9 Tf ET % $it", "<<$resources>>") }).toSet()
        val expected = List(parts) { "BT /F0 9 Tf ET % $it" }.toSet()

        assertEquals("the page offers more than the long list of every part", expected, shared(placed, fonts))
        assertEquals("every part has the whole list of the page", expected, shared(placed + fonts, placed + fonts))
        val pages = 250
        val colors = "<<${(0 until 100_000).joinToString("") { "/C$it/DeviceGray" }}>>"
        val lists = arrayOf("<<${names("S", parts) { 1 }}>>", colors, colors, "<</XObject 4 0 R/ColorSpace 5 0 R>>")
        fun assertPlaced(list: Int, resources: (Int) -> String) {
            val sheet = lastSheet(
                pages, { page -> "/Resources<</ColorSpace $list 0 R/XObject<<${names("S", parts) { 8 + page * parts + it }}>>>>/Contents 3 0 R" },
                content, *lists, *Array(pages * parts) { part("0 g % $it", resources(it)) }
            )
            assertEquals("other parts on every page, the long list in $list", List(parts) { "0 g % ${(pages - 1) * parts + it}" }.toSet(), sheet.toSet())
        }

        assertPlaced(6) { " 7 0 R" }
        assertPlaced(5) { "<</XObject 4 0 R/ColorSpace 5 0 R/Font<</F$it 1 0 R>>>>" }
        assertPlaced(5) { "<</Font<</F$it 1 0 R>>>>" }
    }

    @Test
    fun thePartsOfOurOwnSheetsAreTakenAsTheyAre() {
        fun forms(entries: String, contents: String = "4 0 R") = sheetOf(
            page(entries, "/XObject<</A 7 0 R/B 6 0 R>>", contents), stream("/A Do /B Do"), wrapper("BT 0 Tc ET /B Do", resources = "/Font<<>>"), stream("1 w")
        ).forms.map { it.content }
        fun record(length: Int) = "/PieceInfo ${piece("/Base<</Streams 1/Length $length>>")}"

        assertEquals(listOf("BT 0 Tc ET /B Do", "0 g"), forms(record(11)))
        assertEquals("another program has changed it", listOf("/A Do /B Do"), forms(record(12)))
        assertEquals("another program has added to it", listOf("/A Do /B Do\n1 w"), forms(record(11), "[4 0 R 8 0 R]"))
        assertEquals(listOf("/A Do /B Do"), forms("/PieceInfo ${piece("/OwnRotate 90")}"))
    }

    @Test
    fun whatEndsInTheMiddleOfSomethingIsNotJoinedWithTheNext() {
        val unfinished = listOf(
            "(a", "<41 42", "[1 2", "<</A 1", "5", "/N", "BI /W 1 /H 1 /BPC 8 /CS /G ID x", "5 5 9 9 re", "0 0 9 9 re W", "0 0 9 9 re W*", "BT 1 Tr", "BT 0 Tc ET BT",
            "q 0 0 m 9 9 l Q", "0 0 9 9 re 1 w", "q 0 0 9 9 re W Q"
        )
        fun layers(first: String) = sheetOf(
            page(resources = "/XObject<</X0 6 0 R/A 7 0 R/B 8 0 R>>"), stream("/X0 Do /A Do /B Do"),
            wrapper("0 g $first", layer(), resources = "/Font<<>>"), wrapper("2 w", layer(), resources = "/Font<<>>")
        ).forms.size
        fun wrapped(inner: String) =
            sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("${"0 0 m 1 1 l S\n".repeat(600)}/W Do 3 w"), wrapper("0 g $inner", resources = "/Font<<>>")).forms.single().content

        for (whole in listOf("", "1 w", "BT 0 Tc ET", "0 0 9 9 re W n", "0 0 m 1 w 9 9 l S", "0 0 9 9 re W 1 w n", "BI /W 1 /H 1 /BPC 8 /CS /G ID x EI Q q")) {
            assertEquals(whole, if ("Q" in whole) 3 else 2, layers(whole))
            assertEquals(whole, "Q" in whole, "/W Do" in wrapped(whole))
        }
        for (end in unfinished) {
            assertEquals(end, 3, layers(end))
            assertTrue(end, "/W Do 3 w" in wrapped(end))
        }
    }

    @Test
    fun whatIsNestedTooDeeplyDoesNotStopTheLayout() {
        val deep = "/X0 Do ${"[".repeat(100_000)}"
        val small = "/X0 Do ${"[".repeat(15_000)}"

        assertEquals(deep, sheetOf(page(), stream(deep)).forms.single().content)
        assertEquals(small, sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper(small)).forms.single().content)
    }

    @Test
    fun aPageWithDefaultColorsOfItsOwnStaysWhole() {
        for (name in listOf("DefaultGray", "DefaultRGB", "DefaultCMYK")) {
            val colors = "/ColorSpace<</$name[/CalGray<</WhitePoint[1 1 1]>>]>>"
            val onPage = sheetOf(page(resources = "/XObject<</X0 6 0 R>>$colors"), stream("0.5 g 0 0 9 9 re f /X0 Do")).forms.single()
            val onWrapper = sheetOf(page(resources = "/XObject<</W 7 0 R>>"), stream("/W Do"), wrapper("0.5 g 0 0 9 9 re f /X0 Do", resources = "/XObject<</X0 6 0 R>>$colors"))

            for (form in listOf(onPage, onWrapper.forms.single())) {
                assertEquals(name, "0.5 g 0 0 9 9 re f /X0 Do", form.content)
                assertNotNull(name, form.dictionary.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.ColorSpace).get(PdfName(name)))
            }
        }
    }

    @Test
    fun wrappersThatCannotBeLaidFlatBecomeOneForm() {
        val many = "0 0 m 1 1 l S\n".repeat(600)
        fun collapsed(
            entries: String = "", inner: String = "0 g", innerEntries: String = "", content: String = "$many/W Do\n1 w", pageEntries: String = "", resources: String = "", offered: String = ""
        ) =
            sheetOf(
                page(pageEntries, resources = "/XObject<</W 7 0 R>>"), stream(content),
                wrapper("q 2 0 0 2 0 0 cm /I Do Q", "/Matrix[1 0 0 1 3 4]$entries", "[0 0 90 80]", "/XObject<</I 8 0 R>>$offered"),
                wrapper(inner, innerEntries, "[5 6 25 36]", "/ExtGState<</G0<</CA 1>>>>$resources")
            ).forms.single()

        val form = collapsed()
        assertEquals("${many.trimEnd()}\nq\n1 0 0 1 3 4 cm\n0 0 90 80 re W n\nq 2 0 0 2 0 0 cm\nq\n5 6 20 30 re W n\n0 g\n\nQ\n Q\n\nQ\n\n1 w", form.content)
        assertEquals(setOf(PdfName.ExtGState), form.dictionary.getAsDictionary(PdfName.Resources).keySet())
        assertTrue(collapsed(inner = "q q 0 g").content.contains("q q 0 g\n\nQ\nQ\nQ\n"))
        assertNotNull(collapsed(content = "q\n".repeat(600) + "/W Do" + " Q".repeat(600)).dictionary)
        assertTrue("a font nobody needs", "/W Do" !in collapsed(offered = "/Font<</F9<<>>>>").content)
        fun deeper(last: String) = sheetOf(
            page(resources = "/XObject<</W 7 0 R>>"), stream("$many/W Do"), wrapper("BT 0 Tc ET /I Do", resources = "/XObject<</I 8 0 R>>"),
            wrapper("/I Do", resources = "/XObject<</I 9 0 R>>"), wrapper("/I Do", resources = "/XObject<</I $last>>")
        ).forms.single().content
        assertTrue("forms inside forms", "/W Do" !in deeper("6 0 R"))
        assertTrue("a way back from deep inside", "/W Do" in deeper("7 0 R"))
        for ((name, whole) in mapOf(
            "a group beside painting" to collapsed(innerEntries = "/Group<</S/Transparency>>"),
            "a group on the way" to collapsed(entries = "/Group<</S/Transparency>>"),
            "a pattern" to collapsed(resources = "/Pattern<</P0<<>>>>"),
            "default colors" to collapsed(resources = "/ColorSpace<</DefaultRGB[/CalRGB<</WhitePoint[1 1 1]>>]>>"),
            "a way back" to collapsed(resources = "/XObject<</W 7 0 R>>"),
            "too many restores" to collapsed(inner = "0 g Q"),
            "a font of the wrapper" to collapsed(inner = "BT /F9 9 Tf ET", offered = "/Font<</F9<<>>>>"),
            "an optional wrapper" to collapsed(entries = "/OC 9 0 R"),
            "a turned page" to collapsed(pageEntries = "/Rotate 45"),
            "a page with a group" to collapsed(pageEntries = "/Group<</S/Transparency>>"),
            "a page with a unit" to collapsed(pageEntries = "/UserUnit 2/Tabs/S"),
            "a path in progress" to collapsed(content = "${many}0 0 5 5 re /W Do f")
        )) assertTrue(name, whole.content.contains("/W Do"))
    }

    @Test
    fun aGroupStaysOnTheInnermostFormWhenNothingIsPaintedAroundIt() {
        val states = "1 0 0 1 0 0 cm\n".repeat(20_000)
        val sheet = sheetOf(
            page(resources = "/XObject<</W 7 0 R>>"), stream("$states/W Do"), wrapper("0 g", "/Group<</S/Transparency/K true>>", resources = "/ExtGState<<>>")
        )

        assertTrue(sheet.forms.single().content.startsWith("1 0 0 1 0 0 cm\n"))
        assertTrue(sheet.forms.single().content.contains("0 0 200 200 re W n\n0 g"))
        assertEquals(PdfName.Transparency, sheet.forms.single().dictionary.getAsDictionary(PdfName.Group).getAsName(PdfName.S))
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
        assertTrue(content.takeLast(40), content.endsWith("\n0 0 1 rg\n1 g\n0 g\n"))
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
            val forms = (1..2).map { pdf.getPage(it).resources.pdfObject.getAsDictionary(PdfName.XObject).getAsStream(PdfName("Fm1")) }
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
    fun theListOfLayersStaysOutOfTheSheets() {
        val file = RawPdf.write(
            temp.newFile(), "<</Type/Catalog/Pages 2 0 R/OCProperties<</OCGs[6 0 R]/D<</Order[6 0 R]>>>>>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>",
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources<</Properties<</M0 6 0 R>>>>/Contents 4 0 R>>", stream("/OC /M0 BDC BT 0 Tc ET EMC"), "null",
            "<</Type/OCG/Name(a)>>"
        )
        val text = TestSheets.flat(file, temp.newFile(), IDENTITY).readText(Charsets.ISO_8859_1)

        assertTrue("/Type /OCG" in text)
        assertTrue("/OCProperties" !in text)
    }

    @Test
    fun onlyTheLayerThatBelongsToThePageIsMarked() {
        val own = sheetOf(page("/PieceInfo ${piece("/LayerForm 7 0 R")}", "/XObject<</X0 6 0 R/L 7 0 R>>"), stream("/X0 Do /L Do"), wrapper("0 0 1 rg", layer(), resources = "/Font<<>>"))
        val foreign = sheetOf(page("/PieceInfo ${piece("/LayerForm 7 0 R")}"), stream("/X0 Do"), wrapper("0 0 1 rg", layer(), resources = "/Font<<>>"))
        val marked = own.forms.single { it.content == "0 0 1 rg" }
        val data = checkNotNull(PdfEditProjection.privateData(marked.dictionary))

        assertEquals(0 to true, data.getAsNumber(PdfName("Source")).intValue() to data.getAsBool(PdfName("Layer")))
        assertEquals(36, data.getAsString(PdfName("Gen")).value.length)
        assertEquals(listOf("0 g"), foreign.forms.map { it.content })
        assertEquals(1 to 0, own.text.split("/Layer true").size - 1 to foreign.text.split("/Layer true").size - 1)
        assertEquals("the page's record and the layer's one", 2, own.text.split("/PieceInfo").size - 1)

        fun marks(content: String) = sheetOf(page("/PieceInfo ${piece("/LayerForm 7 0 R")}", "/XObject<</X0 6 0 R/L 7 0 R>>"), stream(content), wrapper("0 0 1 rg", resources = "/Font<<>>")).text.split("/Layer true").size - 1
        assertEquals("what the page does not draw is not brought along", 0, marks("/X0 Do"))
        assertEquals(1, marks("/X0 Do /L Do"))
        assertEquals("a page placed as a whole", 1, marks("BT 0 Tc ET /X0 Do /L Do"))
        val another = sheetOf(page("/PieceInfo ${piece("/LayerForm 7 0 R")}"), stream("BT 0 Tc ET /X0 Do"), wrapper("0 0 1 rg", resources = "/Font<<>>"))
        assertEquals("the layer of another page", 0, another.text.split("/Layer true").size - 1)
    }

    @Test
    fun earlierLayersInARowBecomeOne() {
        val font = "<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>"
        fun layers(first: String = "", second: String = "BT /F0 9 Tf ET q", content: String = "/X0 Do /A Do 0 0 m 5 5 l S /B Do 9 w", resources: String = "") = sheetOf(
            page(resources = "/XObject<</X0 6 0 R/A 7 0 R/B 8 0 R>>"), stream(content),
            wrapper("BT /F0 8 Tf ET", layer() + first, "[0 0 50 50]", "/Font<</F0 9 0 R>>$resources"), wrapper(second, layer(), resources = "/Font<</F0 9 0 R>>"), font
        )

        val merged = layers().forms.single { it.content != "0 g" }
        assertEquals(2, layers().forms.size)
        assertEquals(
            "\nq\n0 0 m\n50 0 l\n50 50 l\n0 50 l\nh\nW n\nBT\n/NUE1  8 Tf ET\nQ\n 0 0 m 5 5 l S\nq\nBT\n/NUE2  9 Tf ET q\nQ\nQ",
            tidy(merged.content)
        )
        assertEquals(setOf("NUE1", "NUE2"), merged.dictionary.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.Font).keySet().map { it.value }.toSet())
        val data = checkNotNull(PdfEditProjection.privateData(merged.dictionary))
        assertEquals(true to true, data.getAsBool(PdfName("Layer")) to data.getAsBool(PdfName("Merged")))
        assertEquals(3, layers("/Group<</S/Transparency>>").forms.size)
        assertEquals(3, layers("/OC 9 0 R").forms.size)
        assertEquals(3, layers(resources = "/Pattern<</P0<<>>>>").forms.size)
        assertEquals(3, layers(second = "0 g unknown").forms.size)
        assertEquals(3, layers(second = "0 g Q").forms.size)
        assertEquals(3, layers(content = "/A Do /X0 Do /B Do").forms.size)
        assertEquals(1, layers(content = "/A Do /B Do").forms.size)
        assertEquals(3, layers(resources = "/ColorSpace<</DefaultGray[/CalGray<</WhitePoint[1 1 1]>>]>>").forms.size)
        assertEquals(3, layers(second = "BX EX 0 g unknown").forms.size)
        assertEquals(2, layers(second = "BX unknown EX 0 g").forms.size)
        assertEquals("[-200 -200 400 400 ]", "${merged.dictionary.getAsArray(PdfName.BBox)}")
        assertTrue(tidy(layers(second = "q 5 w Q q 6 w Q").forms.single { it.content != "0 g" }.content).endsWith("\nq\nq 5 w Q q 6 w Q\nQ"))
    }

    @Test
    fun everythingAMergedLayerDrawsWithComesAlong() {
        val categories = mapOf(
            "ExtGState" to "/N gs", "ColorSpace" to "/N cs 1 sc", "Shading" to "/N sh", "XObject" to "/N Do", "Font" to "/N 9 Tf", "Properties" to "/OC /N BDC EMC"
        )
        for ((category, use) in categories) {
            val own = "/$category<</N<</Kept true>>>>"
            val sheet = sheetOf(
                page(resources = "/XObject<</X0 6 0 R/A 7 0 R/B 8 0 R>>"), stream("/X0 Do /A Do /B Do"),
                wrapper("$use $use", layer(), resources = own), wrapper(use.replace("/N", "/Missing"), layer(), resources = own)
            )
            val merged = sheet.forms.single { it.content != "0 g" }

            assertEquals(category, 2, merged.content.split("/NUE1").size - 1)
            assertTrue(category, "/N " !in merged.content && "/Missing" in merged.content)
            assertEquals(category, setOf("NUE1"), merged.dictionary.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName(category)).keySet().map { it.value }.toSet())
        }
    }

    @Test
    fun aLayerMergedBeforeStaysAsFlatAsItWas() {
        fun merged(content: String): String {
            val before = wrapper(content, "/PieceInfo ${piece("/Layer true/Merged true")}/LastModified(D:20260101)", "[-200 -200 400 400]", "/Font<<>>")
            val sheet = sheetOf(page(resources = "/XObject<</X0 6 0 R/A 7 0 R/B 8 0 R>>"), stream("/X0 Do q .5 0 0 .5 0 0 cm 1 0 0 rg /A Do Q /B Do"), before, wrapper("9 w", layer(), resources = "/Font<<>>"))
            return tidy(sheet.forms.single { it.content != "0 g" }.content).trimStart()
        }
        val outer = "q\n .5 0 0 .5 0 0 cm\n"
        val expected = mapOf(
            "q\n2 0 0 2 1 1 cm 0 0 9 9 re W n 0 g 3 w 5 5 m 6 6 l S\nQ\nq\n4 w 7 7 m S\nQ" to
                "${outer}2 0 0 2 1 1 cm\n 0 0 9 9 re\nW n\n 0 g\n 3 w\n 5 5 m 6 6 l S\nQ\n$outer 1 0 0 rg\n4 w\n 7 7 m S\nQ",
            "q 0 0 5 5 re W n BT 0 Tc ET Q" to "$outer 0 0 5 5 re\nW n\n 1 0 0 rg\n BT 0 Tc ET\nQ",
            "q q 1 w Q BT 0 Tc ET Q" to "$outer 1 0 0 rg\n q 1 w Q BT 0 Tc ET\nQ",
            "q 1 w Q 2 w" to "$outer 1 0 0 rg\nq 1 w Q 2 w\nQ",
            "q 0 0 5 5 re Q q 1 1 m S Q" to "$outer 1 0 0 rg\nq 0 0 5 5 re Q q 1 1 m S Q\nQ",
            "q 1 w" to "$outer 1 0 0 rg\nq 1 w\nQ\nQ"
        )

        for ((content, first) in expected) assertEquals(content, "$first\nq\n9 w\nQ", merged(content))
    }

    @Test
    fun mergedLayersOfTwoPagesAreNeverOne() {
        val pages = sheets(
            "[3 0 R 7 0 R]", page(resources = "/XObject<</A 8 0 R/B 9 0 R>>"), stream("/A Do /B Do"), page(resources = "/XObject<</A 8 0 R/B 9 0 R>>"),
            wrapper("1 w", layer(), resources = "/Font<<>>"), wrapper("2 w", layer(), resources = "/Font<<>>")
        )

        assertEquals(2, pages.map { it.forms.single().dictionary.indirectReference.objNumber }.toSet().size)
    }

    private fun lastSheet(pages: Int, page: (Int) -> String, vararg objects: String): List<String> {
        val file = RawPdf.write(
            temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[${(0 until pages).joinToString(" ") { "${3 + objects.size + it} 0 R" }}]/Count $pages>>",
            *objects, *Array(pages) { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]${page(it)}>>" }
        )
        return PdfDocument(PdfReader(TestSheets.flat(file, temp.newFile(), IDENTITY))).use { pdf ->
            assertEquals(pages, pdf.numberOfPages)
            val forms = pdf.getPage(pages).resources.pdfObject.getAsDictionary(PdfName.XObject)
            forms.keySet().map { String(forms.getAsStream(it).bytes, Charsets.ISO_8859_1).trim() }
        }
    }

    private fun sheetOf(vararg objects: String, matrix: DoubleArray = IDENTITY, isWholeSheet: Boolean = true): Sheet =
        sheets("[3 0 R]", *objects, matrix = matrix, isWholeSheet = isWholeSheet).single()

    private fun sheets(pages: String, vararg objects: String, matrix: DoubleArray = IDENTITY, isWholeSheet: Boolean = true): List<Sheet> {
        val out = TestSheets.flat(source(*objects, pages = pages), temp.newFile(), matrix, isWholeSheet = isWholeSheet)
        RawPdf.assertStrict(out)
        val pdf = PdfDocument(PdfReader(out)).also(opened::add)
        assertEquals("written, but nobody uses it", emptyList<Int>(), unusedIn(pdf))
        return (1..pdf.numberOfPages).map { number ->
            val page = pdf.getPage(number).pdfObject
            val forms = page.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.XObject)
            val placed = forms.keySet().map { name -> forms.getAsStream(name).let { Form(String(it.bytes, Charsets.ISO_8859_1).removeSuffix("\n"), it) } }
            Sheet(String(pdf.getPage(number).contentBytes, Charsets.ISO_8859_1), placed, page, out.readText(Charsets.ISO_8859_1))
        }
    }

    private fun sheetsAfterARepair(found: String): List<List<String>> {
        val file = RawPdf.write(
            temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R 7 0 R]/Count 2>>", page(resources = "/XObject<</W 9 0 R>>"), stream("/W Do"), "null", stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 200 200]/Resources<<>>"),
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]/Resources 8 0 R/Contents 4 0 R>>", "<</XObject<</W 10 0 R>>>>", wrapper("/X0 Do"), found
        )
        val text = file.readText(Charsets.ISO_8859_1)
        val entries = Regex("\\d{10} \\d{5} [nf] \n").findAll(text).map { it.value }.toList()
        val table = entries.take(10).mapIndexed { number, entry -> if (number == 8) entries[4] else entry }.joinToString("")
        file.writeText(text.replace("0 11\n" + entries.joinToString(""), "0 10\n$table").replace("/Size 11", "/Size 10"), Charsets.ISO_8859_1)

        PdfObjectSource.open(file).use { assertEquals(10, it.objectCount) }
        return PdfDocument(PdfReader(TestSheets.flat(file, temp.newFile(), IDENTITY))).use { pdf ->
            (1..2).map { number ->
                val forms = pdf.getPage(number).resources.pdfObject.getAsDictionary(PdfName.XObject)
                forms.keySet().map { String(forms.getAsStream(it).bytes, Charsets.ISO_8859_1).trim() }
            }
        }
    }

    private fun unusedIn(pdf: PdfDocument): List<Int> {
        val used = HashSet<Int>()
        val waiting = ArrayDeque<PdfObject?>(listOf(pdf.trailer))
        while (waiting.isNotEmpty()) when (val value = waiting.removeFirst()) {
            is PdfIndirectReference -> if (used.add(value.objNumber)) waiting += value.refersTo
            is PdfDictionary -> for (key in value.keySet()) waiting += value.get(key, false)
            is PdfArray -> repeat(value.size()) { waiting += value.get(it, false) }
        }
        return (1 until pdf.numberOfPdfObjects).filter { number ->
            val written = pdf.getPdfObject(number)
            written != null && number !in used && (written as? PdfDictionary)?.getAsName(PdfName.Type) != PdfName.XRef
        }
    }

    private fun inBox(sheet: Sheet): String =
        tidy(sheet.content).removePrefix("q\n1 0 0 1 0 0 cm\n0 0 200 200 re W n\n").removeSuffix("\n0 0 m\nn\nBT\nET\nQ\n").trimStart()

    private fun tidy(content: String): String = content.replace(Regex("\n{2,}"), "\n")

    private fun depthOf(owner: PdfDictionary): Int {
        val forms = owner.getAsDictionary(PdfName.Resources)?.getAsDictionary(PdfName.XObject) ?: return 0
        return forms.keySet().mapNotNull(forms::getAsStream).filter { it.getAsName(PdfName.Subtype) == PdfName.Form }.maxOfOrNull { 1 + depthOf(it) } ?: 0
    }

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

    private fun bareForm(content: String) = stream(content, "/Type/XObject/Subtype/Form/BBox[0 0 200 200]")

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
        val IDENTITY = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
    }
}
