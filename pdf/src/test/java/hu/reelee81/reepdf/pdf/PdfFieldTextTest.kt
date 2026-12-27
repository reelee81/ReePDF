package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfArray
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfFieldTextTest {
    private val textSize = PdfFieldTextSize { it.length / 2f }

    @Test
    fun theLettersOfACombFitBetweenItsDividers() {
        fun size(line: Float? = null, cells: Int = 10, size: Float = 0f, letter: Float = 0.5f, rotation: Int = 0): Float {
            val frame = line?.let { PdfFieldLook.Frame(border = PdfArray(intArrayOf(0)), width = it) } ?: PdfFieldLook.Frame()
            val comb = PdfFieldLook(PdfFieldLook.Kind.TEXT, PdfFieldLook.TextStyle("", size, "0 g"), "xx", cells = cells, rotation = rotation, frame = frame)
            return PdfFieldTextSize { it.length * letter }.of(comb, if (rotation == 0) Rectangle(0f, 0f, 100f, 34f) else Rectangle(0f, 0f, 34f, 100f))
        }
        for (rotation in listOf(0, 90, 270)) {
            assertEquals(9.5f / 0.6f, size(rotation = rotation), 0.001f)
            assertEquals(7f / 0.6f, size(line = 1f, rotation = rotation), 0.001f)
            assertEquals(4f / 0.6f, size(line = 2f, rotation = rotation), 0.001f)
        }
        assertEquals(9.5f, size(letter = 1f), 0.001f)
        assertEquals(25f, size(cells = 2), 0.001f)
        assertEquals(9.5f / 0.6f, size(size = 20f), 0.001f)
        assertEquals(12f, size(size = 12f), 0f)
        assertEquals(4f, size(line = 40f), 0f)
        assertEquals(3f, size(line = 40f, size = 3f), 0f)
    }

    @Test
    fun onlyTheLettersInTheCellsAreMeasuredAndEachOnlyOnce() {
        val measured = ArrayList<String>()
        val counting = PdfFieldTextSize { text -> text.length / 2f.also { measured += text } }
        fun size(text: String): Float =
            counting.of(PdfFieldLook(PdfFieldLook.Kind.TEXT, PdfFieldLook.TextStyle("", 0f, "0 g"), text, cells = 4), Rectangle(0f, 0f, 46f, 34f))
        assertEquals(size("1213"), size("1213" + "4567".repeat(50_000)), 0f)
        assertEquals(List(2) { listOf("1", "2", "3") }.flatten(), measured)
    }

    @Test
    fun theAutomaticSizeLetsTheWholeTextShow() {
        fun size(rect: Rectangle, look: PdfFieldLook) = textSize.of(look, rect)
        fun field(text: String, size: Float = 0f) = PdfFieldLook(PdfFieldLook.Kind.TEXT, PdfFieldLook.TextStyle("", size, "0 g"), text)
        val box = Rectangle(0f, 0f, 106f, 34f)
        assertEquals(9.8f, size(box, field("x".repeat(20))), 0.001f)
        assertEquals(25f, size(box, field("xx")), 0.001f)
        assertEquals(4f, size(box, field("x".repeat(200))), 0f)
        assertEquals(8f, size(box, field("x".repeat(200), size = 8f)), 0f)
        assertEquals(2.744f.coerceAtLeast(4f), size(box, field("x".repeat(20)).copy(rotation = 90)), 0f)
        assertEquals(9.8f, size(Rectangle(0f, 0f, 34f, 106f), field("x".repeat(20)).copy(rotation = 270)), 0.001f)
        assertEquals(12f, size(box, field("xx xx").copy(wraps = true)), 0f)
        assertEquals(8f, size(box, field(List(6) { "x".repeat(10) }.joinToString(" ")).copy(wraps = true)), 0.5f)
        val list = field("").copy(kind = PdfFieldLook.Kind.LIST, rows = listOf("xx", "x".repeat(28)))
        assertEquals(7f, size(box, list), 0.001f)
        assertEquals(12f, size(box, list.copy(rows = listOf("xx"))), 0f)
        assertEquals(8f, size(Rectangle(0f, 0f, 106f, 13.6f), list.copy(rows = listOf("xx"))), 0.001f)
        assertEquals(9.8f, size(box, field("x".repeat(20) + " xx").copy(wraps = true)), 0.5f)
        assertEquals(8.624f, size(box, field("x".repeat(20)).copy(frame = PdfFieldLook.Frame(width = 3f))), 0.001f)
        val button = field("x".repeat(20)).copy(kind = PdfFieldLook.Kind.PUSH_BUTTON)
        assertEquals(9.8f, size(box, button), 0.001f)
        assertEquals(List(3) { 4f } + 10f, listOf(6f, 8f, 8.8f, 16f).map { size(Rectangle(0f, 0f, 206f, it), button) })
    }

    @Test
    fun theSpacesALineBeginsWithTakeTheirRoomToo() {
        fun size(text: String): Float =
            textSize.of(PdfFieldLook(PdfFieldLook.Kind.TEXT, PdfFieldLook.TextStyle("", 0f, "0 g"), text, wraps = true), Rectangle(0f, 0f, 106f, 34f))
        val line = "12345 123456"
        assertEquals(12f, size("$line\n$line"), 0f)
        assertEquals(9.5f, size(List(2) { " ".repeat(8) + line }.joinToString("\n")), 0f)
        assertEquals(9.5f, size(List(2) { line.replace(" ", " ".repeat(9)) }.joinToString("\n")), 0f)
        assertEquals(12f, size("  \n "), 0f)
    }

    @Test
    fun whatStandsNextToAWideLetterIsMeasuredWide() {
        val wide = listOf(0x6771, 0x3072, 0x30AB, 0xC11C, 0x3105, 0x3002, 0xFF21).map { Char(it) }
        fun size(text: String, change: PdfFieldLook.() -> PdfFieldLook = { this }): Float =
            textSize.of(PdfFieldLook(PdfFieldLook.Kind.TEXT, PdfFieldLook.TextStyle("", 0f, "0 g"), text).change(), Rectangle(0f, 0f, 106f, 34f))
        for (letter in wide) {
            assertEquals(98f / 10, size("$letter 1-2 (3)."), 0.001f)
            assertEquals(98f / 7, size("1-2 3$letter$letter"), 0.001f)
            assertEquals(98f / 9.5f, size("abc${Char(0x3B1)}${Char(0x416)} 1-2 3$letter"), 0.001f)
            assertEquals(98f / 4, size("$letter${Char(0x30B)} 1"), 0.001f)
        }
        assertEquals(98f / 5, size("abc 1-2 3."), 0.001f)
        val lines = "${wide[0]}\n12345678 1"
        assertEquals(98f / 10, size(lines) { copy(wraps = true) }, 0.5f)
        assertEquals(12f, size(lines.replace(wide[0], 'x')) { copy(wraps = true) }, 0f)
        val rows = listOf("123456789 1", "${wide[0]}")
        assertEquals(98f / 11, size("") { copy(kind = PdfFieldLook.Kind.LIST, rows = rows) }, 0.001f)
        assertEquals(12f, size("") { copy(kind = PdfFieldLook.Kind.LIST, rows = rows.take(1)) }, 0f)
        assertEquals(List(2) { 10.6f * 0.95f }, listOf("${wide[0]}1", "1${wide[0]}").map { size(it) { copy(cells = 10) } })
    }
}
