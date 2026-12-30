package hu.reelee81.reepdf.core

import hu.reelee81.reepdf.core.PdfTokens.Token
import kotlin.random.Random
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
    fun theOperatorsWithNamesAreFoundWithoutTheRest() {
        fun named(content: String, size: Int = content.length): List<String> {
            val names = ArrayList<PdfName>()
            val tokens = PdfTokens(latin(content), size)
            return generateSequence { tokens.nextOperator(names)?.let { operator -> "$operator:${names.joinToString(",") { it.value }}" } }.toList()
        }

        assertEquals(listOf("Tf:F1", "Do:Im0", "gs:G H"), named("BT /F1 9 Tf (a) Tj ET q 1 0 0 1 5 5 cm /Im0 Do Q /G#20H gs"))
        assertEquals("the names of one operator", listOf("BDC:OC,MC0", "BDC:Span", "Do:A,B"), named("/OC /MC0 BDC /Span <</Lang(hu)/MCID 5>> BDC /A /B Do"))
        assertEquals("not in a text, a comment or an array", listOf("Tj:N"), named("(/A Do) Tj (\\(/B Do) Tj (a(/C Do)b) Tj <2f41> Tj % /D Do\n[/E 5 (x)] TJ /N (/F \\) Do) Tj"))
        assertEquals("values between them", listOf("Tf:A", "Tf:B", "Tf:C", "Tf:D"), named("/A true -.5 Tf /B null +5. ] Tf /C [1 [2]] <</X/Y>> Tf /D >> Tf"))
        assertEquals("what is no number ends the operands", listOf("1.2.3:A", "-:B", "x:C"), named("/A 1.2.3 Tf /B - Tf /C x Tf"))
        assertEquals("a stray bracket too", listOf("):A", "}:B", "{:C", ">:D", "Do:E"), named("/A ) Do /B } Do /C { Do /D > Do /E Do"))
        assertEquals("the picture and what follows it", listOf("BI:W,CS,Cs1", "Do:Z"), named("/A BI /W 5 /CS /Cs1 ID /X Do ( EI /Z Do"))
        assertEquals(listOf("BI:W,Q"), named("BI /W 5 gs /Q"))
        assertEquals("nothing without an operator", emptyList<String>(), named("0 g /A 5 (abc"))
        assertEquals("the content ends here", listOf("D:A"), named("/A Do", 4))
        assertEquals(emptyList<String>(), named("/A (abc\\"))
        assertEquals(emptyList<String>(), named("${"[".repeat(300)}/A Do"))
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
    fun anInlineImageTellsTheNamesOfItsHeader() {
        val read = generateSequence(PdfTokens(latin("BI /W 1 /CS /C0 /H (/N) ID /Data EI Q BI /CS /C1"))::next).toList()

        assertEquals(listOf(listOf("W", "CS", "C0", "H"), listOf("CS", "C1")), read.filterIsInstance<Token.InlineImage>().map { image -> image.names.map { it.value } })
    }

    @Test
    fun theEndOfAnInlineImageIsNotTakenFromItsData() {
        fun after(content: String): String? = PdfTokens(latin(content)).let { tokens -> tokens.next(); tokens.nextOperator() }

        assertEquals("Q", after("BI /W 1 ID abc EI Q"))
        assertEquals("a name may stand right behind it", "gs", after("BI /W 1 ID abc\nEI/N gs"))
        assertEquals("no text follows in the middle of the data", "Q", after("BI /W 1 ID a EI \u0001\u0002bc EI Q"))
        assertEquals("Q", after("BI /W 1 ID a EI Q\u00ff\u00fe EI Q"))
        assertEquals("data written as text has an end of its own", "Q", after("BI /W 1 /F[/A85/Fl] ID ab\nEI/xy\nEI<z~>\nEI Q"))
        assertEquals("Q", after("BI /W 1 /Filter/ASCII85Decode ID ab\nEI(xy~>EI Q"))
        assertEquals("its end is not always whole", "gs", after("BI /W 1 /F /A85 ID ab\nEI/xy ~ \nEI /N gs BI /W 1 /F /A85 ID ab~> EI Q"))
        assertEquals("Q", after("BI /W 1 /F /A85 ID ab EI Q"))
        assertEquals("not the end of a later one", "gs", after("BI /W 1 /F /A85 ID ab\nEI\n/N gs BI /W 1 /F /A85 ID cd~>\nEI Q"))
        assertEquals("Q", after("BI /W 1 /F /A85 ID EI Q"))
        assertEquals("gs", after("BI /W 1 /F /A85 ID a~>\n EI/N gs"))
        assertNull(after("BI /W 1 /F /A85 ID a>\nEI/N gs"))
        assertEquals("a zero byte is a space, several are data", "Q", after("BI /W 1 ID a EI \u0000\u0000Tj EI \u0000Q \u0000"))
        assertEquals("Q", after("BI /W 1 ID EI Q"))
    }

    @Test(timeout = 10_000)
    fun manyInlineImagesAreReadInOnePass() {
        val content = latin("BI /W 1 /F /A85 ID ab EI/x cd\n EI Q ".repeat(100_000))
        val tokens = PdfTokens(content)

        assertEquals(200_000, generateSequence { tokens.nextOperator() }.count())
    }

    @Test
    fun everyOperatorIsFoundAndWhatIsLeftBehindItIsKnown() {
        fun operators(content: String): Pair<List<String>, Boolean> = PdfTokens(latin(content)).let { tokens -> generateSequence { tokens.nextOperator() }.toList() to tokens.isInOperands }

        assertEquals(listOf("q", "cm", "Tj", "Do", "Q") to false, operators("q 1 0 0 1 .5 -5. cm (a(b)\\)) Tj /N Do Q"))
        assertEquals(listOf("g", "1.2.3", ")") to true, operators("0 g [1 2] <</A 1>> true 1.2.3 5 ) /N"))
        assertEquals(listOf("g", "BI") to true, operators("0 g BI /W 1 ID x EI"))
        assertEquals(listOf("BI", "Q") to false, operators("BI /W 1 ID x EI Q % 5"))
        assertEquals(listOf("g") to true, operators("0 g (abc"))
        assertEquals(emptyList<String>() to false, operators("  % g"))
    }

    @Test
    fun whatIsNestedTooDeeplyEndsTheContent() {
        for ((open, close) in listOf("[" to "]", "<</A " to ">>", "[<</A " to ">>]")) {
            val most = if (open.length > 5) 128 else 256
            fun read(levels: Int) = generateSequence(PdfTokens(latin(open.repeat(levels) + close.repeat(levels) + " 7 8"))::next).toList()

            assertEquals(open, listOf("7", "8"), read(most).drop(1).map(::textOf))
            assertEquals(open, 1, read(most + 1).size)
            assertEquals(open, 1, read(100_000).size)
        }
        assertEquals("[[1] [2] 3]", values("[[1] [2] 3]").joinToString(" "))
    }

    @Test
    fun signsAloneAreNoNumbers() {
        val read = generateSequence(PdfTokens(latin("- . 1-2 --3 4"))::next).toList()

        assertTrue(read.take(4).all { it is Token.Operator })
        assertEquals(4, number(read[4]).intValue())
    }

    @Test
    fun everyNumberHasExactlyTheValueItsTextSays() {
        val random = Random(1)
        fun digits(most: Int) = String(CharArray(random.nextInt(most + 1)) { '0' + random.nextInt(10) })
        val texts = listOf("0", "-0", "+0.0", "5.", ".5", "-.5", "+5", "000000000000000001", "999999999999999", "9999999999999999", "0.000000000000001", "0.0000000000000001", "123456789012345.6", "0.1", "-841.89", "4294967296") +
            List(200_000) { listOf("", "", "-", "+").random(random) + digits(12) + listOf("", ".", ".").random(random) + digits(7) }

        for (text in texts) {
            val expected = text.toDoubleOrNull()
            val token = PdfTokens(latin(text)).next()
            assertEquals(text, expected?.toRawBits(), ((token as? Token.Value)?.value as? PdfNumber)?.doubleValue()?.toRawBits())
            if (text.isNotEmpty()) assertEquals(text, expected != null, PdfTokens(latin(text)).let { it.nextOperator() == null && it.isInOperands })
        }
    }

    @Test
    fun markedTextHoldsReferencesAndKeys() {
        val text = "<<${KEY}/A ${REFERENCE}12 0 R${KEY}/B [${REFERENCE}7 0 R 3 <41>]>>"

        assertEquals("<</A 12 0 R/B [7 0 R 3 <41>]>>", "${PdfTokens.objectOf(latin(text))}")
        assertEquals("null", "${PdfTokens.objectOf(latin("null and more"), 4)}")
        assertEquals("null", "${PdfTokens.objectOf(latin(""))}")
        assertEquals(PdfIndirectReference(5), PdfTokens.objectOf(latin("${REFERENCE}5 0 R")))
    }

    @Test
    fun aMarkEndsTheValueBeforeIt() {
        val text = "<<${KEY}/A 45${KEY}/B true${KEY}/C null${KEY}/D .5${KEY}/E (a)${KEY}/F [1${REFERENCE}7 0 R]>>"

        assertEquals("<</A 45/B true/C null/D .5/E <61>/F [1 7 0 R]>>", "${PdfTokens.objectOf(latin(text))}")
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
