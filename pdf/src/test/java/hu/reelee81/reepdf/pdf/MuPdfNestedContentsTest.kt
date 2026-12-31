package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Page
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MuPdfNestedContentsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val bar = "1 0 0 rg 0 40 200 20 re f"
    private val fonts = "/Font<</F0 5 0 R>>"
    private val green = "0 0.6 0 rg"

    private fun <T> read(content: String, resources: String, objects: Array<out String>, use: (Page) -> T): T {
        val file = RawPdf.write(
            temp.newFile(), "<</Type/Catalog/Pages 2 0 R/OCProperties<</OCGs[6 0 R 7 0 R]/D<</OFF[6 0 R]>>>>>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>",
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 $WIDTH $HEIGHT]/Resources<<$fonts$LAYERS$resources>>/Contents 4 0 R>>", RawPdf.stream(content), "<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>",
            "<</Type/OCG/Name(Off)>>", "<</Type/OCG/Name(On)>>", *objects
        )
        val document = MuPdfStart.document(file.path)
        return use(document.loadPage(0)).also {
            document.destroy()
            file.delete()
        }
    }

    private fun drawn(content: String, resources: String = "", vararg objects: String): ByteArray = read(content, resources, objects) { page ->
        val picture = page.toPixmap(Matrix(1f), ColorSpace.DeviceRGB, false)
        picture.samples.also { picture.destroy() }
    }

    private fun text(mode: Int, paint: String = "", shown: String = "(CLIP) Tj") = "BT /F0 60 Tf $mode Tr $paint 20 30 Td $shown"

    private fun form(content: String, entries: String = "") = RawPdf.stream(content, "/Type/XObject/Subtype/Form/BBox[0 0 $WIDTH $HEIGHT]/Resources<<$fonts$LAYERS/Pattern<</P9 9 0 R>>>>$entries")

    private fun cell(content: String, size: Int, entries: String = "", box: String = "0 0 $size $size") =
        RawPdf.stream(content, "/Type/Pattern/PatternType 1/PaintType 1/TilingType 1/BBox[$box]/XStep $size/YStep $size/Resources<<$fonts$LAYERS/Pattern<</P9 9 0 R>>>>$entries")

    private fun rightHalf(picture: ByteArray): ByteArray = ByteArray(picture.size / 2) { at ->
        val row = at / (WIDTH / 2 * COLORS)
        picture[row * WIDTH * COLORS + WIDTH / 2 * COLORS + at % (WIDTH / 2 * COLORS)]
    }

    private fun isRed(picture: ByteArray, x: Int, y: Int): Boolean {
        val at = ((HEIGHT - 1 - y) * WIDTH + x) * COLORS
        return picture[at].toInt() and 0xFF > 200 && picture[at + 1].toInt() and 0xFF < 60
    }

    private fun redIn(picture: ByteArray): Int = (0 until HEIGHT).sumOf { y -> (0 until WIDTH).count { x -> isRed(picture, x, y) } }

    private inner class Nested(val paint: String, val call: String, val resources: String, val end: String, private val part: (left: String) -> String) {
        fun drawnIn(around: String, left: String): ByteArray {
            val content = around.replace("PAINT", paint).replace("CALL", call).replace("END", "$end 1 0 0 rg")
            return drawn(content, resources, part(left), cell("$green 0 0 9 9 re f BT /F0 5 Tf (y) Tj ET", 9))
        }

        fun rightHalfOf(around: String, left: String): ByteArray = rightHalf(drawnIn("$around $GOES_ON", left))
    }

    private val nested = mapOf(
        "a form" to Nested(green, "/X0 Do", "/XObject<</X0 8 0 R>>", "") { form("$green 10 10 60 20 re f $it") },
        "a group" to Nested(green, "/X0 Do", "/XObject<</X0 8 0 R>>", "") { form("$green 10 10 60 20 re f $it", "/Group<</S/Transparency>>") },
        "a mask" to Nested("/G0 gs $green", "", "/ExtGState<</G0<</SMask<</S/Luminosity/G 8 0 R>>>>/G1<</SMask/None>>>>", "/G1 gs") { form("1 g 0 0 $WIDTH $HEIGHT re f $it", "/Group<</S/Transparency/CS/DeviceGray>>") },
        "a tile" to Nested("/Pattern cs /P0 scn", "", "/Pattern<</P0 8 0 R>>", "") { cell("$green 0 0 12 12 re f $it", 12) },
        "a large cell" to Nested("/Pattern cs /P0 scn", "", "/Pattern<</P0 8 0 R>>", "") { cell("$green 0 0 400 400 re f $it", 400) }
    )

    @Test(timeout = 60_000)
    fun nothingThatNestedContentsLeaveOpenReachesTheContentsAroundThem() {
        val left = listOf(
            "BT /F0 8 Tf 1 1 Td (x) Tj ET", "q BT /F0 8 Tf 7 Tr 1 1 Td (x) Tj ET Q", "q 2 0 0 2 1 1 cm BT /F0 4 Tf 7 Tr (x) Tj ET Q", "BT /F0 8 Tf 1 1 Td (x) Tj", "BT /F0 8 Tf 7 Tr 1 1 Td (x) Tj", "0 0.6 0 RG BT /F0 8 Tf 5 Tr 1 1 Td (x) Tj",
            "0 0 m 5 5 l", "0 0 5 5 re W*", "W", "0 0 5 5 re W n", "q 2 0 0 2 0 0 cm q", "Q Q Q", "3 0 0 3 5 5 cm 0 0 1 rg 9 w /F0 3 Tf 50 Tz 7 Tr",
            "/OC /Off BDC", "/OC /On BDC", "EMC EMC EMC", "/T BMC", "none ) >> 1 2 ] /X9 Do", "/Pattern cs /P9 scn 0 0 5 5 re W f BT /F0 8 Tf 4 Tr 1 1 Td (x) Tj ET"
        )
        for ((what, part) in nested) for (around in AROUND + if (part.call.isEmpty()) PAINTED else CALLED) {
            val expected = part.rightHalfOf(around, "")
            for (open in left) assertArrayEquals("$what that leaves $open in $around", expected, part.rightHalfOf(around, open))
        }
    }

    @Test
    fun nestedContentsBeginWithNothingOfWhatIsBegunAroundThem() {
        val own = "0 0 1 rg 0 0 5 9 re f 1 0 0 rg 5 0 4 9 re f q 1 0 0 1 2 2 cm 0 0 3 3 re W n 0 g 0 0 9 9 re f Q q BT /F0 9 Tf 7 Tr 1 1 Td (M) Tj ET 1 1 0 rg 0 0 9 9 re f Q"
        val begun = listOf("5 5 m 190 90 l CALL n", "5 5 20 20 re W CALL n", "BT /F0 30 Tf 7 Tr 5 60 Td (AB) Tj CALL ET", "BT /F0 30 Tf 3 Tr 5 60 Td (AB) Tj CALL ET", "/T BMC CALL EMC")
        for ((what, part) in nested) {
            if (part.call.isEmpty()) {
                assertArrayEquals(what, part.drawnIn("q PAINT 5 50 150 40 re f Q", own), part.drawnIn("q PAINT 5 50 150 40 re W f Q", own))
            } else {
                for (around in begun) assertArrayEquals("$what in $around", part.drawnIn("CALL", own), part.drawnIn("q $around Q", own))
            }
        }
        val (whole, clipping) = listOf("f", "W f").map { drawn("q /Pattern cs /P0 scn 5 50 150 40 re $it Q", "/Pattern<</P0 8 0 R>>", cell(own, 9)) }
        assertArrayEquals("a tile that is painted in two halves", whole, clipping)
    }

    @Test
    fun nothingGetsThroughFromALayerThatIsOff() {
        fun glyphs(number: Int) =
            "<</Type/Font/Subtype/Type3/FontBBox[0 0 1000 1000]/FontMatrix[.001 0 0 .001 0 0]/FirstChar 97/LastChar 97/Widths[1000]/Encoding<</Differences[97/a]>>/CharProcs<</a $number 0 R>>/Resources<<>>>>"

        val area = "10 20 60 30 re"
        val placed = "/Subtype/Form/BBox[0 0 $WIDTH $HEIGHT]"
        val lists = "/Font<</F0 5 0 R/F1 11 0 R/F2 12 0 R>>$LAYERS/XObject<</X0 9 0 R/X1 10 0 R/I0 15 0 R>>/Pattern<</P0 16 0 R>>/Shading<</S0 17 0 R>>/ExtGState<</G0<</SMask<</S/Alpha/G 10 0 R>>>>/G1<</ca .5/BM/Multiply>>>>"
        val parts = arrayOf(
            RawPdf.stream("EMC EMC $area f", placed), RawPdf.stream("$area f", "$placed/Group<</S/Transparency>>"), glyphs(13), glyphs(14), RawPdf.stream("1000 0 d0 1 0 0 rg 0 0 900 900 re f"), RawPdf.stream("1000 0 0 0 900 900 d1 0 0 900 900 re f"),
            RawPdf.stream("0", "/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceGray/BitsPerComponent 8"), cell("$green 0 0 5 9 re f", 9), "<</ShadingType 1/ColorSpace/DeviceGray/Domain[0 $WIDTH 0 $HEIGHT]/Function 18 0 R>>",
            RawPdf.stream("{pop pop 0}", "/FunctionType 4/Domain[0 $WIDTH 0 $HEIGHT]/Range[0 1]")
        )
        fun seen(content: String): Pair<List<Byte>, String> =
            read("/X0 Do BT /F0 12 Tf 140 8 Td (after) Tj ET", "/XObject<</X0 8 0 R>>", arrayOf(RawPdf.stream(content, "$placed/Resources<<$lists>>"), *parts)) { page ->
                val picture = page.toPixmap(Matrix(1f), ColorSpace.DeviceRGB, false)
                (picture.samples.toList() to page.toStructuredText().asText()).also { picture.destroy() }
            }

        val ways = listOf("f", "S", "B", "W n /S0 sh").map { "$area $it" } + listOf("/Pattern cs /P0 scn", "/G0 gs", "/G1 gs").map { "$it $area f" } + listOf("/I0 Do", "BI /W 1/H 1/CS/G/BPC 8 ID 0 EI").map { "60 0 0 30 10 20 cm $it" } +
            listOf("/F0 30 Tf", "/F0 30 Tf 2 Tr", "/F0 30 Tf 3 Tr", "/F1 30 Tf", "/F2 30 Tf", "/Pattern cs /P0 scn /F0 30 Tf", "/Pattern cs /P0 scn /F1 30 Tf").map { "BT $it 10 20 Td (aa) Tj ET" } + listOf("/X0 Do", "/X1 Do")
        val alone = seen("")
        assertEquals("what is on is seen", ways, ways.filter { seen("/OC /On BDC q $it Q EMC") != alone })
        assertEquals("what is off is not", emptyList<String>(), ways.filter { seen("/OC /Off BDC q $it Q EMC") != alone })
    }

    @Test
    fun aTextBeforeAFormIsPaintedUnderIt() {
        val (shown, cover) = "$green BT /F0 40 Tf 5 40 Td (AB) Tj" to form("0 0 1 rg 20 30 40 30 re f")
        assertArrayEquals(drawn("q $shown ET Q /X0 Do", "/XObject<</X0 8 0 R>>", cover), drawn("q $shown /X0 Do ET Q", "/XObject<</X0 8 0 R>>", cover))
    }

    @Test
    fun markedContentLeftOpenEndsWithTheNestedContents() {
        val span = "/Span<</ActualText(whole)>>BDC"
        fun textWith(left: String) = read("$span BT /F0 12 Tf 5 60 Td (one) Tj ET /X0 Do BT /F0 12 Tf 60 60 Td (two) Tj ET EMC BT /F0 12 Tf 5 20 Td (three) Tj ET", "/XObject<</X0 8 0 R>>", arrayOf(form(left))) { page ->
            page.toStructuredText().asText().filterNot(Char::isWhitespace)
        }

        assertEquals("whole" + "three", textWith(""))
        for (left in listOf("EMC", "EMC EMC EMC", "/T BMC", "/Span<</ActualText(other)>>BDC", "/OC /On BDC")) assertEquals(left, textWith(""), textWith(left))
    }

    @Test
    fun theContentsAroundGoOnAsIfNothingHadBeenNested() {
        for ((what, part) in nested) for (around in AROUND + if (part.call.isEmpty()) PAINTED else CALLED) {
            val plain = rightHalf(drawn("${around.replace("PAINT", green).replace("CALL", "").replace("END", "1 0 0 rg")} $GOES_ON"))
            val picture = part.rightHalfOf(around, "BT /F0 8 Tf 1 1 Td (x) Tj ET")
            val farthest = plain.indices.maxOf { abs((plain[it].toInt() and 0xFF) - (picture[it].toInt() and 0xFF)) }
            assertTrue("$what in $around: $farthest", farthest < 40)
        }
    }

    @Test
    fun aTextThatIsPaintedAndClipsDoesBothWhateverItIsPaintedWith() {
        val cells = listOf(green, "q 1 0 0 1 1 0 cm $green Q", "BT /F0 9 Tf 0 Tr (a) Tj ET", "BT /F0 9 Tf 7 Tr (a) Tj ET").map { "$green 0 0 5 9 re f $it" }
        val masks = listOf("", "q 1 0 0 1 9 9 cm 0 g 0 0 9 9 re f Q", "0 g BT /F0 9 Tf 0 Tr 20 40 Td (a) Tj ET", "BT /F0 9 Tf 7 Tr (a) Tj").map { "1 g 0 0 200 100 re f $it" }
        val ways = listOf(Triple("0 0 1 rg", "", "null")) + cells.map { Triple("/Pattern cs /P0 scn", "/Pattern<</P0 8 0 R>>", cell(it, 9)) } +
            masks.map { Triple("/G0 gs 0 0 1 rg", "/ExtGState<</G0<</SMask<</S/Luminosity/G 8 0 R>>>>>>", form(it, "/Group<</S/Transparency/CS/DeviceGray>>")) }

        for ((paint, resources, part) in ways) {
            val both = drawn("q ${text(4, paint)} ET $bar Q", resources, part)
            assertArrayEquals("$paint $part", drawn("q ${text(0, paint)} ET ${text(7)} ET $bar Q", resources, part), both)
            assertFalse("$paint $part", drawn("q ${text(0, paint)} ET $bar Q", resources, part).contentEquals(both))
        }
    }

    @Test
    fun aClipKeepsItsPlaceWhenTheMatrixChangesBeforeItsEnd() {
        val (moved, back) = "1 0 0 1 3 4 cm" to "1 0 0 1 -3 -4 cm"

        assertArrayEquals("after it", drawn("q ${text(7)} ET $bar Q"), drawn("q ${text(7)} $moved ET $back $bar Q"))
        assertArrayEquals("in the middle of it", drawn("q ${text(7, shown = "(CL) Tj [-50] TJ 4 Ts (IP) Tj")} ET $bar Q"), drawn("q ${text(7, shown = "(CL) Tj $moved (IP) Tj")} ET $back $bar Q"))
    }

    @Test
    fun aTextThatNeverEndsClipsOnlyTogetherWithTheNextOneThatClips() {
        val next = "q 1 0 0 1 9 9 cm $bar Q"
        val whole = drawn(next)
        for (start in listOf("q ${text(7)} Q", text(7), "q ${text(7)} Q BT 0 Tr ET", "${text(7)} BT ET", "/X0 Do")) {
            assertArrayEquals(start, whole, drawn("$start $next", "/XObject<</X0 8 0 R>>", form(text(7))))
        }

        val (first, second) = "BT /F0 40 Tf 7 Tr 9 30 Td (CL) Tj" to "7 Tr /F0 40 Tf 1 0 0 1 90 30 Tm (IP) Tj ET"
        val together = drawn("$first $second $bar")
        assertFalse("both of them clip", drawn("BT $second $bar").contentEquals(together))
        for (between in listOf("BT", "q Q BT", "1 0 0 1 5 5 cm 1 0 0 1 -5 -5 cm BT")) assertArrayEquals(between, together, drawn("$first $between $second $bar"))
    }

    @Test
    fun aTextThatNeverEndsIsStillPaintedInItsOwnWay() {
        for (mode in listOf(0, 1, 2, 4)) {
            val (first, second) = "0 0 1 RG $green BT /F0 40 Tf $mode Tr 9 30 Td (CL) Tj" to "BT /F0 40 Tf 0 Tr 90 30 Td (IP) Tj ET"
            assertArrayEquals("mode $mode", drawn("q $first ET Q $green $second"), drawn("$first $second"))
        }
    }

    @Test
    fun aPatternCellIsCutAtItsBox() {
        val slanted = "/Matrix[0.866 0.5 -0.5 0.866 0 0]"
        fun red(content: String, size: Int, area: String, entries: String = "", box: String = "0 0 $size $size") =
            drawn("/Pattern cs /P0 scn $area re f", "/Pattern<</P0 8 0 R>>", cell("1 0 0 rg $content", size, entries, box))

        for (area in listOf("50 20 20 20", "10 10 180 80")) {
            assertArrayEquals(area, red("0 0 60 60 re W n 30 10 90 90 re f", 60, area), red("30 10 90 90 re f", 60, area))
        }
        for ((size, area) in listOf(30 to "0 0 200 100", 90 to "60 20 50 50")) {
            val (inside, beyond) = listOf(size - 15, size).map { redIn(red("15 15 $it $it re f", size, area, slanted)) }
            assertTrue("$beyond beside $inside", beyond in inside..inside * 3 / 2)
        }
        val (fill, seams) = "0 0 90 90 re f" to "40 20 90 70"
        assertArrayEquals("what fills the cell", red(fill, 90, seams, slanted, "-4 -4 94 94"), red(fill, 90, seams, slanted))
        for (area in listOf("0 0 200 100", "0 0 15 15")) assertTrue("a flat box in $area", redIn(red("0 -2 10 4 re f", 20, area, box = "0 0 20 0")) > 0)
    }

    @Test
    fun contentsMayNestAsDeepAsTheyCouldBefore() {
        val levels = 60
        val ways = mapOf(
            "forms" to Triple("/X0 Do", "/XObject<</X0", "/Subtype/Form/BBox[0 0 200 100]"),
            "groups" to Triple("/X0 Do", "/XObject<</X0", "/Subtype/Form/BBox[0 0 200 100]/Group<</S/Transparency>>"),
            "cells" to Triple("/Pattern cs /P0 scn 0 0 200 100 re f", "/Pattern<</P0", "/PatternType 1/PaintType 1/TilingType 1/BBox[0 0 400 400]/XStep 400/YStep 400")
        )
        for ((what, way) in ways) {
            val (use, list, entries) = way
            val parts = Array(levels) { level -> if (level == levels - 1) RawPdf.stream(bar, entries) else RawPdf.stream(use, "$entries/Resources<<$list ${9 + level} 0 R>>>>") }
            assertEquals(what, 200 * 20, redIn(drawn(use, "$list 8 0 R>>", *parts)))
        }
    }

    private companion object {
        const val WIDTH = 200
        const val HEIGHT = 100
        const val COLORS = 3
        const val LAYERS = "/Properties<</Off 6 0 R/On 7 0 R>>"
        const val GOES_ON = "1 0 0 rg 105 5 30 15 re f 0 0 1 RG 3 w 110 30 m 190 35 l S BT /F0 12 Tf 140 8 Td (goes on) Tj ET q 150 40 30 10 re W n 0 g 0 0 200 100 re f Q"
        val AROUND = listOf(
            "q PAINT CALL 10 20 40 30 re f Q", "q PAINT BT /F0 30 Tf 14 TL 5 60 Td (AB) Tj CALL END (CD) Tj T* (g) Tj ( more) Tj ET Q", "q PAINT 0 0 1 RG BT /F0 30 Tf 5 60 Td (AB) Tj CALL 1 Tr (CDE) Tj ET Q",
            "q PAINT BT /F0 40 Tf 4 Tr 5 60 Td (ABC) Tj CALL (D) Tj ET END 0 55 200 30 re f Q", "q BT /F0 40 Tf 7 Tr 5 60 Td (ABC) Tj PAINT CALL (D) Tj ET END 0 55 200 30 re f Q",
            "q PAINT 5 50 150 40 re 40 60 90 20 re W* CALL f END 0 45 200 50 re f Q", "/OC /On BDC q PAINT CALL 5 50 30 30 re f Q END 110 50 30 30 re f EMC 160 50 30 30 re f",
            "/OC /Off BDC q PAINT CALL 5 50 30 30 re f Q END 110 50 30 30 re f EMC 160 50 30 30 re f", "q PAINT BT /F0 30 Tf 5 60 Td /T BMC (AB) Tj CALL EMC END (CD) Tj ET Q"
        )
        val PAINTED = listOf("q PAINT 5 50 150 40 re W f END 0 45 200 50 re f Q")
        val CALLED = listOf("S", "f").map { "q PAINT 0 0 1 RG 3 w 110 60 m 190 60 l CALL 150 90 l $it Q" }
    }
}
