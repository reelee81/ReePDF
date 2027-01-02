package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PdfContentRulesTest {
    private val others = mapOf(PdfFormKeys.X_OBJECT to mapOf(PdfName("N") to PdfName("N_1"), PdfName("a b") to PdfName("a b_1")), PdfFormKeys.FONT to mapOf(PdfName("N") to PdfName("N_2")), PdfFormKeys.PATTERN to mapOf(PdfName("N") to PdfName("N_3")))

    private fun renamed(content: String): String = PdfContentRules.renamed(PdfByteText().apply { add(content) }, others).let { String(it.bytes, 0, it.size, Charsets.ISO_8859_1) }

    @Test
    fun onlyTheOperandOfItsOwnOperatorGetsAnotherName() {
        val contents = mapOf(
            "/N Do" to "/N_1 Do", "q /N Do/N 12 Tf Q" to "q /N_1 Do/N_2 12 Tf Q", "1 0 .5 /N scn /N SCN" to "1 0 .5 /N_3 scn /N_3 SCN", "/#4E Do /a#20b Do" to "/N_1 Do /a#20b_1 Do", "(/N Do) Tj [/N] /N Do" to "(/N Do) Tj [/N] /N_1 Do",
            "%/N Do\n/N\nDo" to "%/N Do\n/N_1\nDo", "BI /W 1/H 1/CS/N ID x EI /N Do" to "BI /W 1/H 1/CS/N ID x EI /N_1 Do", "/N /M Do /M /N Do" to "/N_1 /M Do /M /N Do", "/N/M Do" to "/N_1/M Do"
        )
        for ((content, expected) in contents) assertEquals(expected, renamed(content))
        for (content in listOf("", "/NN Do /n Do /M Do", "/N gs /N sh /N cs", "/N BMC EMC /N /N BDC EMC", "/N", "/N Do1", "12 Do", "Do")) assertEquals(content, renamed(content))
    }

    @Test
    fun aNameIsToldWithEveryRoleItHas() {
        fun roles(content: String): Map<String, Set<String>>? = PdfContentRules.names(PdfByteText().apply { add(content) })?.entries?.associate { (name, bits) ->
            name.value to PdfFormKeys.CATEGORIES.withIndex().filter { (index) -> PdfFormKeys.hasBit(bits, index) }.mapTo(HashSet()) { it.value.value }
        }
        val contents = mapOf(
            "0 g" to emptyMap(), "/N Do /M gs /F 9 Tf" to mapOf("N" to setOf("XObject"), "M" to setOf("ExtGState"), "F" to setOf("Font")),
            "/C cs /D CS /S sh /P scn 1 /R SCN" to mapOf("C" to setOf("ColorSpace"), "D" to setOf("ColorSpace"), "S" to setOf("Shading"), "P" to setOf("Pattern"), "R" to setOf("Pattern")),
            "/OC /M BDC EMC /Tag /R DP /Tag BMC EMC /Tag MP" to mapOf("M" to setOf("Properties"), "R" to setOf("Properties")),
            "/N Do /N gs /N 9 Tf" to mapOf("N" to setOf("XObject", "ExtGState", "Font")),
            "BI /W 1 /CS /N ID x EI /N Do" to mapOf("W" to setOf("ColorSpace"), "CS" to setOf("ColorSpace"), "N" to setOf("ColorSpace", "XObject"))
        )
        for ((content, expected) in contents) assertEquals(content, expected, roles(content))
        assertEquals("more names than that are not told", listOf(10_000, null), listOf(10_000, 10_001).map { count -> roles((1..count).joinToString(" ") { "/G$it gs" })?.size })
    }

    @Test
    fun withoutOtherNamesTheContentIsTheSame() {
        val content = PdfByteText().apply { add("/N Do") }
        assertSame(content, PdfContentRules.renamed(content, emptyMap()))
    }

    @Test
    fun whatIsPlacedIsToldInItsOrderAndOnlyWhereNothingElseIsNamed() {
        fun placed(content: String) = PdfContentRules.placedParts(PdfByteText().apply { add(content) })?.map { it.value }

        for ((content, names) in mapOf(
            "" to "", "0 g 5 5 9 9 re f [3] 0 d" to "", "/N Do" to "N", "q 1 0 0 1 5 5 cm /B Do Q /A Do/C Do /B Do" to "B A C", "/#41 Do BT ET" to "A", "(/N Do) Tj /M Do" to "M", "/M Do /N" to "M", "/M /N Do" to "M"
        )) assertEquals(content, names, placed(content)?.joinToString(" "))
        for (content in listOf("/N Do /F 9 Tf", "/G gs /N Do", "/Tag BMC /N Do EMC", "/P scn /N Do", "/N Do BI /W 1 /H 1 /CS /G ID x EI")) assertEquals(content, null, placed(content))
    }
}
