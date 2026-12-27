package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.geom.Rectangle
import java.lang.Character.UnicodeScript
import kotlin.math.max
import kotlin.math.min

internal class PdfFieldTextSize(private val textWidth: (String) -> Float) {
    fun of(look: PdfFieldLook, rect: Rectangle): Float {
        if (!look.style.isAutomatic && look.cells == 0) return look.style.size
        val widthOf = if (look.letters.any(::isWide)) ::widthAmongWide else textWidth
        val isTurned = look.rotation % 180 != 0
        val length = if (isTurned) rect.height else rect.width
        val width = (length - SIDES * look.frame.width) * USED_WIDTH
        val height = (if (isTurned) rect.width else rect.height) - ENDS * look.frame.width
        return when {
            look.cells > 0 -> inCells(look, length / look.cells, height / LINE_HEIGHT, widthOf)
            look.kind == PdfFieldLook.Kind.LIST -> fitting(look.rows.maxOfOrNull(widthOf) ?: 0f, width, min(LARGEST, height / LINE_HEIGHT))
            look.wraps -> wrapped(look.text, width, height, widthOf)
            else -> fitting(widthOf(look.text), width, height / LINE_HEIGHT)
        }
    }

    private fun isWide(letter: Char): Boolean =
        UnicodeScript.of(letter.code) in wideScripts || letter.code in wideSigns || letter.code in fullWidthForms

    private fun widthAmongWide(text: String): Float {
        val (narrow, wide) = text.partition { !isWide(it) && UnicodeScript.of(it.code) !in sharedScripts }
        return textWidth(narrow) + wide.length
    }

    private fun inCells(look: PdfFieldLook, cell: Float, tallest: Float, widthOf: (String) -> Float): Float {
        val widest = max(look.text.take(look.cells).toSet().maxOfOrNull { widthOf(it.toString()) } ?: 0f, WIDEST_DIGIT)
        val room = min(cell * USED_CELL, cell - if (look.frame.border == null) 0f else DIVIDERS * look.frame.width)
        val largest = if (look.style.isAutomatic) max(tallest, SMALLEST) else look.style.size
        return min(largest, max(room / widest, SMALLEST))
    }

    private fun fitting(longest: Float, width: Float, largest: Float): Float =
        max(if (longest > 0f) min(largest, width / longest) else largest, SMALLEST)

    private fun wrapped(text: String, width: Float, height: Float, widthOf: (String) -> Float): Float {
        val space = widthOf(" ")
        val paragraphs = text.lines().map { line -> line.split(' ').map(widthOf) }
        var size = fitting(paragraphs.maxOf { it.max() }, width, LARGEST)
        while (size > SMALLEST && paragraphs.sumOf { linesOf(it, space, width / size) } * LINE_HEIGHT * size > height) size -= STEP
        return size
    }

    private fun linesOf(words: List<Float>, space: Float, room: Float): Int {
        var lines = 1
        var used = words.first()
        for (word in words.drop(1)) {
            val next = used + space + word
            if (next > room) lines++
            used = if (next > room) word else next
        }
        return lines
    }

    private companion object {
        val wideScripts = setOf(UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.HANGUL, UnicodeScript.BOPOMOFO)
        val sharedScripts = setOf(UnicodeScript.COMMON, UnicodeScript.INHERITED)
        val wideSigns = 0x3000..0x303F
        val fullWidthForms = 0xFF01..0xFFEE
        const val LINE_HEIGHT = 1.2f
        const val LARGEST = 12f
        const val SMALLEST = 4f
        const val STEP = 0.5f
        const val USED_WIDTH = 0.98f
        const val USED_CELL = 0.95f
        const val WIDEST_DIGIT = 0.6f
        const val SIDES = 6
        const val DIVIDERS = 3
        const val ENDS = 4
    }
}
