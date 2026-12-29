package hu.reelee81.reepdf.core

import hu.reelee81.reepdf.core.PdfTokens.Token
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTokensTest {
    @Test
    fun valuesAndOperatorsComeWithTheirPlaces() {
        val tokens = PdfTokens(latin("q\n1 0 0 -1.50 .5 +7 cm % note\n/Name Do"))
        val read = generateSequence(tokens::next).toList()

        assertEquals(listOf("q", "1", "0", "0", "-1.50", ".5", "+7", "cm", "/Name ", "Do"), read.map(::textOf))
        assertEquals(listOf(0, 2, 4, 6, 8, 14, 17, 20, 30, 36), read.map { it.start })
        assertEquals(38, tokens.position)
        assertEquals(-1.5, number(read[4]).doubleValue(), 0.0)
        assertEquals(7, number(read[6]).intValue())
    }

    @Test
    fun stringsAreReadAsTheirBytes() {
        assertBytes("a(b)c", "(a(b)c)")
        assertBytes("(\\)\n\r\t\b\u000c*", """(\(\\\)\n\r\t\b\f\*)""")
        assertBytes("A\u00FF\u00078", """(\101\377\78)""")
        assertBytes("123", "(1\\\n2\\\r\n3)")
        assertBytes("\u0001\u00ABp", "<01 aB\n7>")
        assertBytes("", "()")
        assertBytes("", "<>")
        assertBytes("open", "(open")
    }

    @Test
    fun namesLoseTheirEscapes() {
        assertEquals(listOf("A B", "#", "", "C#G1", "D"), values("/A#20B /#23 / /C#G1 /D").map { (it as PdfName).value })
    }

    @Test
    fun arraysAndDictionariesHoldTheirValues() {
        val (array, dictionary) = values("[1 [true false] null /N (s) word] <</A 1/B<</C[2]>>/D null 5 6 /E>>")

        assertEquals("[1 [true false] null /N  <73> null]", "$array")
        assertEquals("<</A 1/B <</C [2]>>/D null>>", "$dictionary")
        assertEquals("[2]", "${((dictionary as PdfDictionary)[PdfName("B")] as PdfDictionary)[PdfName("C")]}")
        assertNull(dictionary[PdfName("E")])
    }

    @Test
    fun whatIsLeftOpenEndsWithTheContent() {
        assertEquals(listOf("[1 [2]]"), values("[1 [2").map { "$it" })
        assertEquals(listOf("<</A 1>>"), values("<</A 1").map { "$it" })
        assertEquals(listOf("<</A 1>>"), values("<</A 1/B").map { "$it" })
        assertEquals(listOf("null", "null", "3"), values("] >> 3").map { "$it" })
    }

    @Test
    fun anInlineImageIsOneToken() {
        val read = generateSequence(PdfTokens(latin("BI /W 1 /H 1 ID \u0001EIx EI Q BI /W 2"))::next).toList()

        assertEquals(listOf("image", "Q", "image"), read.map(::textOf))
        assertEquals(listOf(0, 24, 26), read.map { it.start })
    }

    @Test
    fun signsAloneAreNoNumbers() {
        val read = generateSequence(PdfTokens(latin("- . 1-2 --3 4"))::next).toList()

        assertTrue(read.take(4).all { it is Token.Operator })
        assertEquals(4, number(read[4]).intValue())
    }

    @Test
    fun markedTextHoldsReferencesAndKeys() {
        val text = "<<${KEY}/A ${REFERENCE}12 0 R${KEY}/B [${REFERENCE}7 0 R 3 <41>]>>"

        assertEquals("<</A 12 0 R/B [7 0 R 3 <41>]>>", "${PdfTokens.objectOf(latin(text))}")
        assertEquals("null", "${PdfTokens.objectOf(latin("null and more"), 4)}")
        assertEquals("null", "${PdfTokens.objectOf(latin(""))}")
        assertEquals(PdfIndirectReference(5), PdfTokens.objectOf(latin("${REFERENCE}5 0 R")))
    }

    private fun assertBytes(expected: String, content: String) =
        assertArrayEquals(content, latin(expected), (values(content).single() as PdfString).bytes)

    private fun values(content: String): List<PdfObject> =
        generateSequence(PdfTokens(latin(content))::next).map { (it as Token.Value).value }.toList()

    private fun number(token: Token) = (token as Token.Value).value as PdfNumber

    private fun textOf(token: Token): String = when (token) {
        is Token.Value -> "${token.value}"
        is Token.Operator -> token.name
        is Token.InlineImage -> "image"
    }

    private fun latin(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    private companion object {
        const val REFERENCE = PdfTokens.REFERENCE.toChar()
        const val KEY = PdfTokens.KEY.toChar()
    }
}
