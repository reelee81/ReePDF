package hu.reelee81.reepdf.pdf

import com.itextpdf.io.font.PdfEncodings
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfFieldLookTest {
    @Test
    fun aRadioButtonWithoutAStateAndWithoutPicturesIsNotSelected() {
        val group = dictionary(PdfName.FT to PdfName.Btn, PdfName.Ff to PdfNumber(RADIO), PdfName.V to PdfName("2"))
        assertFalse(look(PdfName.Parent to group).isOn)
        assertTrue(look(PdfName.Parent to group, PdfName.AS to PdfName("2")).isOn)
        assertTrue(look(PdfName.Parent to group, PdfName.AP to pictures("2", "Off")).isOn)
        assertFalse(look(PdfName.Parent to group, PdfName.AP to pictures("1", "Off")).isOn)
    }

    @Test
    fun aCheckBoxFollowsItsStateAndTheValueOnlyIfNoOtherBoxOwnsIt() {
        val group = dictionary(PdfName.FT to PdfName.Btn, PdfName.V to PdfName("2"))
        assertTrue(look(PdfName.Parent to group).isOn)
        assertTrue(look(PdfName.Parent to group, PdfName.AP to pictures("Off")).isOn)
        assertTrue(look(PdfName.Parent to group, PdfName.AP to pictures("2")).isOn)
        assertFalse(look(PdfName.Parent to group, PdfName.AP to pictures("1")).isOn)
        assertTrue(look(PdfName.Parent to group, PdfName.AP to pictures("1"), PdfName.AS to PdfName("3")).isOn)
        assertFalse(look(PdfName.Parent to group, PdfName.AS to PdfName("Off")).isOn)
        assertFalse(look(PdfName.FT to PdfName.Btn).isOn)
    }

    @Test
    fun theTextIsReadFromEveryKindOfValue() {
        val combo = PdfName.Ff to PdfNumber(COMBO)
        val rows = PdfName.Opt to PdfArray(listOf(PdfArray(listOf(PdfString("1"), PdfString("ONE"))), PdfArray(), PdfNumber(5), PdfString("TWO")))
        for (value in listOf(PdfString("1"), PdfArray(listOf(PdfString("1"), PdfString("TWO"))), PdfStream("1".toByteArray()), PdfName("1"))) {
            assertEquals("ONE", look(PdfName.FT to PdfName.Ch, combo, rows, PdfName.V to value).text)
        }
        assertEquals("TWO", look(PdfName.FT to PdfName.Ch, combo, rows, PdfName.V to PdfString("TWO")).text)
        assertEquals("", look(PdfName.FT to PdfName.Ch, combo, rows).text)
        val placeholder = PdfName.Opt to PdfArray(listOf(PdfArray(listOf(PdfString(""), PdfString("CHOOSE")))))
        assertEquals("CHOOSE", look(PdfName.FT to PdfName.Ch, combo, placeholder, PdfName.V to PdfString("")).text)
        assertEquals("", look(PdfName.FT to PdfName.Ch, combo, placeholder).text)
        assertEquals("", look(PdfName.FT to PdfName.Tx, PdfName.V to PdfNumber(1)).text)
        assertEquals("****", look(PdfName.FT to PdfName.Tx, PdfName.Ff to PdfNumber(PASSWORD), PdfName.V to PdfString("1234")).text)
        assertNull(PdfFieldLook.of(dictionary(PdfName.FT to PdfName.Sig), null))
    }

    @Test
    fun aLineBreakStaysOnlyWhereTheTextWrapsAndAnAccentJoinsItsLetter() {
        fun unicode(text: String) = PdfString(text, PdfEncodings.UNICODE_BIG)
        fun everyText(text: String): List<String> {
            val rows = PdfName.Opt to PdfArray(listOf(PdfArray(listOf(PdfString("1"), unicode(text)))))
            return listOf(
                look(PdfName.FT to PdfName.Tx, PdfName.V to unicode(text)).text,
                look(PdfName.FT to PdfName.Ch, PdfName.Ff to PdfNumber(COMBO), PdfName.V to PdfString("1"), rows).text,
                look(PdfName.FT to PdfName.Ch, rows).rows.single(),
                look(PdfName.FT to PdfName.Btn, PdfName.Ff to PdfNumber(PUSH_BUTTON), PdfName.MK to dictionary(PdfName.CA to unicode(text))).text,
                look(PdfName.FT to PdfName.Tx, PdfName.Ff to PdfNumber(WRAPPED), PdfName.V to unicode(text)).text
            )
        }
        val broken = "1\r\n2\r3\n4"
        assertEquals(List(4) { "1 2 3 4" } + broken, everyText(broken))
        val accent = Char(0x30B)
        val ideograph = Char(0xFA19)
        assertEquals(List(5) { "1ő x$accent $ideograph" }, everyText("1o$accent x$accent $ideograph"))
    }

    @Test
    fun aCombHasCellsOnlyIfTheirNumberMakesSense() {
        fun cells(count: Int, flags: Int = COMB): Int = look(PdfName.FT to PdfName.Tx, PdfName.Ff to PdfNumber(flags), PdfName.MaxLen to PdfNumber(count)).cells
        val sensible = listOf(1, 8, 500)
        assertEquals(sensible, sensible.map { cells(it) })
        for (count in listOf(-3, 0, 501, Int.MAX_VALUE)) assertEquals(0, cells(count))
        for (flags in listOf(0, COMB or WRAPPED, COMB or PASSWORD)) assertEquals(0, cells(8, flags))
    }

    @Test
    fun theStyleIsReadUpToTheFirstBrokenPart() {
        val plain = "Helvetica".take(4)
        fun style(described: String): String = look(PdfName.FT to PdfName.Tx, PdfName.DA to PdfString(described)).style.run { "$fontName $size $color" }
        assertEquals("$plain 9.5 0.1 0.2 0.3 rg", style("/Sans 9.5 Tf 0.1 0.2 0.3 rg"))
        assertEquals("ZaDb 0.0 0.0 0.0 0.0 1.0 k", style("0 0 0 1 k /ZaDb 0 Tf"))
        assertEquals("$plain 9.0 0.5 g", style("/Sans 9 Tf 0.5 g ("))
        assertEquals("$plain 12.0 0 g", style("/Sans -8 Tf 1 2 rg"))
        assertEquals("$plain 12.0 0 g", style("/Sans big Tf"))
        assertEquals("$plain 12.0 0 g", style(""))
        val form = dictionary(PdfName.DA to PdfString("/Sans 7 Tf"), PdfName.Q to PdfNumber(2))
        val inherited = checkNotNull(PdfFieldLook.of(dictionary(PdfName.FT to PdfName.Tx), form))
        assertEquals(7f, inherited.style.size)
        assertEquals(2, inherited.alignment)
    }

    @Test
    fun whatMakesNoSenseIsLeftOut() {
        val junk = listOf(PdfString("x"), PdfNumber(-3), PdfName("Abc"), PdfArray(listOf(PdfString("x"))), PdfDictionary(), numbers(1, 2))
        for (value in junk) {
            val look = look(
                PdfName.FT to PdfName.Ch, PdfName.Opt to PdfArray(listOf(PdfString("ONE"))), PdfName.TI to value, PdfName.Q to value, PdfName.MaxLen to value,
                PdfName.MK to dictionary(PdfName.BC to value, PdfName.BG to value, PdfName.R to value),
                PdfName.BS to dictionary(PdfName.W to value.takeUnless { it is PdfNumber }), PdfName.Border to value
            )
            assertEquals(listOf(0, 0, 0, 0), listOf(look.topRow, look.alignment, look.cells, look.rotation))
            assertFalse(look.frame.isVisible)
            assertEquals(1f, look.frame.width)
        }
        val framed = look(PdfName.FT to PdfName.Tx, PdfName.MK to dictionary(PdfName.BC to numbers(1)), PdfName.Border to numbers(0, 0, 3))
        assertTrue(framed.frame.isVisible)
        assertEquals(3f, framed.frame.width)
        val thick = look(PdfName.FT to PdfName.Tx, PdfName.BS to dictionary(PdfName.W to PdfNumber(2)), PdfName.Border to numbers(0, 0, 3))
        assertEquals(2f, thick.frame.width)
        assertEquals(0f, look(PdfName.FT to PdfName.Tx, PdfName.BS to dictionary(PdfName.W to PdfNumber(-2))).frame.width)
    }

    private fun look(vararg entries: Pair<PdfName, PdfObject?>): PdfFieldLook = checkNotNull(PdfFieldLook.of(dictionary(*entries), null))

    private fun dictionary(vararg entries: Pair<PdfName, PdfObject?>) =
        PdfDictionary().apply { for ((key, value) in entries) value?.let { put(key, it) } }

    private fun pictures(vararg states: String) =
        dictionary(PdfName.N to PdfDictionary().apply { for (state in states) put(PdfName(state), PdfStream(byteArrayOf(0))) })

    private fun numbers(vararg values: Int) = PdfArray(values)

    private companion object {
        const val WRAPPED = 1 shl 12
        const val PASSWORD = 1 shl 13
        const val RADIO = 1 shl 15
        const val PUSH_BUTTON = 1 shl 16
        const val COMBO = 1 shl 17
        const val COMB = 1 shl 24
    }
}
