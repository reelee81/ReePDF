package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfName
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfContentRulesTest {
    private val others = mapOf(PdfName("N") to PdfName("N_1"), PdfName("a b") to PdfName("a b_1"))

    private fun renamed(content: String): String = PdfContentRules.withOtherParts(PdfByteText().apply { add(content) }, others).let { String(it.bytes, 0, it.size, Charsets.ISO_8859_1) }

    @Test
    fun onlyTheOperandOfAPlacedPartGetsAnotherName() {
        val contents = mapOf(
            "/N Do" to "/N_1 Do", "q /N Do/N 12 Tf Q" to "q /N_1 Do/N 12 Tf Q", "/#4E Do /a#20b Do" to "/N_1 Do /a#20b_1 Do", "(/N Do) Tj [/N] /N Do" to "(/N Do) Tj [/N] /N_1 Do",
            "%/N Do\n/N\nDo" to "%/N Do\n/N_1\nDo", "BI /W 1/H 1/CS/N ID x EI /N Do" to "BI /W 1/H 1/CS/N ID x EI /N_1 Do", "/N /M Do /M /N Do" to "/N_1 /M Do /M /N Do", "/N/M Do" to "/N_1/M Do"
        )
        for ((content, expected) in contents) assertEquals(expected, renamed(content))
        val unchanged = listOf("", "/NN Do /n Do /M Do", "/N gs /N sh /N cs", "1 0 .5 /N scn /N SCN", "/N BMC EMC /N /N BDC EMC", "/N", "/N Do1", "12 Do", "Do")
        for (content in unchanged) assertEquals(content, renamed(content))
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
