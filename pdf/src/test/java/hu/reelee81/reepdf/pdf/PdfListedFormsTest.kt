package hu.reelee81.reepdf.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfListedFormsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val picture = RawPdf.stream("x", "/Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceGray/BitsPerComponent 8")

    private fun form(resources: String?) = RawPdf.stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 9 9]" + if (resources == null) "" else "/Resources $resources")

    private fun list(vararg numbers: Int) = "<</XObject<<${numbers.withIndex().joinToString("") { (name, number) -> "/N$name $number 0 R" }}>>>>"

    private fun <T> listed(vararg objects: String, use: (PdfListedForms) -> T): T {
        val file = RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *objects)
        return PdfObjectSource.open(file).use { use(PdfListedForms(PdfSourceObjects(it))) }
    }

    @Test
    fun aWayBackIsFoundThroughEveryListedForm() = listed(
        form(list(5, 7, 6)), picture, form(list(8)), form("<</Font<<>>>>"), form("9 0 R"), "<</XObject 10 0 R>>", "<</Back 11 0 R/Same 6 0 R/None 99 0 R/Direct 5>>", form(null)
    ) { forms ->
        repeat(2) { round ->
            for ((number, isReached) in mapOf(4 to false, 5 to false, 6 to true, 7 to true, 8 to true, 9 to false, 11 to true, 99 to false)) {
                assertEquals("from 4 to $number, round $round", isReached, forms.leadBack(4, setOf(number)))
            }
            assertTrue("a circle", forms.leadBack(6, setOf(6)))
            assertTrue("one of several", forms.leadBack(8, setOf(4, 11)))
            for (number in listOf(5, 7, 11, 99)) assertFalse("nothing is listed in $number", forms.leadBack(number, setOf(number, 4)))
        }
    }

    @Test
    fun aFormBehindTwoReferencesIsTheSameForm() = listed(form(list(5)), "6 0 R", form(list(5))) { forms ->
        repeat(2) { assertEquals(listOf(true, false), listOf(6, 5).map { forms.leadBack(4, setOf(it)) }) }
        assertTrue(forms.leadBack(6, setOf(6)))
    }

    @Test
    fun tooManyFormsOrTooManyLevelsAreAWayBack() {
        fun wide(count: Int, vararg first: Int) = listed(form(list(*first, *IntArray(count) { 6 + it })), picture, *Array(count) { form(list()) }) { it.leadBack(4, setOf(4)) }
        fun deep(levels: Int, last: String?) = listed(*Array(levels) { form(list(5 + it)) }, form(last)) { it.leadBack(4, setOf(4)) }

        assertEquals(listOf(false, true), listOf(256, 257).map { wide(it) })
        assertFalse("what is no form does not count", wide(256, *IntArray(300) { 5 }))
        assertFalse("nor does the same form under many names", wide(256, *IntArray(300) { 6 }))
        assertTrue("the forms of all lists together", listed(form(list(5, *IntArray(200) { 6 + it })), form(list(*IntArray(200) { 206 + it })), *Array(400) { form(null) }) { it.leadBack(4, setOf(4)) })
        assertTrue("a way back behind three hundred names of one form", listed(form(list(*IntArray(301) { if (it == 99) 4 else 5 })), form(null)) { it.leadBack(4, setOf(4)) })
        assertEquals(listOf(false, true), listOf(15, 16).map { deep(it, list()) })
        assertEquals("without a list of its own", listOf(false, true), listOf(16, 17).map { deep(it, null) })
    }
}
