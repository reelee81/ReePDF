package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PdfObjectTest {
    @Test
    fun everyKindIsWrittenInItsOwnSyntax() {
        val dictionary = PdfDictionary()
        dictionary.put(PdfName("Flag"), PdfBoolean.of(true))
        dictionary.put(PdfName("Count"), PdfNumber(-12))
        dictionary.put(PdfName("Text"), PdfString(byteArrayOf(0, 40, -1)))
        dictionary.put(PdfName("Kids"), PdfArray(listOf(PdfIndirectReference(3), PdfNull, PdfName("A"))).apply { add(PdfBoolean.of(false)) })

        assertEquals("<</Flag true/Count -12/Text <0028FF>/Kids [3 0 R null /A  false]>>", "$dictionary")
        assertEquals("[]", "${PdfArray()}")
        assertEquals("null", "$PdfNull")
    }

    @Test
    fun aNameEscapesWhatItsSyntaxDoesNotAllow() {
        val names = listOf("Plain", "", "A B", "#", "a/b", "(x)", "é", "\u007F")

        assertEquals(listOf("/Plain ", "/ ", "/A#20B ", "/#23 ", "/a#2Fb ", "/#28x#29 ", "/#E9 ", "/#7F "), names.map { "${PdfName(it)}" })
        for (name in names) assertEquals(PdfName(name), PdfTokens.objectOf("${PdfName(name)}".toByteArray(Charsets.ISO_8859_1)))
    }

    @Test
    fun namesAndReferencesAreEqualByValue() {
        assertEquals(1, setOf(PdfName("A"), PdfName("A")).size)
        assertEquals(1, setOf(PdfIndirectReference(1), PdfIndirectReference(1)).size)
        assertNotEquals(PdfName("A"), PdfName("a"))
        assertNotEquals(PdfIndirectReference(1), PdfIndirectReference(2))
    }

    @Test
    fun aLaterValueReplacesTheEarlierOneInPlace() {
        val dictionary = PdfDictionary()
        for ((name, value) in listOf("A" to 1, "B" to 2, "A" to 3)) dictionary.put(PdfName(name), PdfNumber(value))

        assertEquals("<</A 3/B 2>>", "$dictionary")
        assertEquals(3, (dictionary[PdfName("A")] as PdfNumber).intValue())
    }
}
