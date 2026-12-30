package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfBorrowedNamesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val borrower = "BT /F0 9 Tf ET"

    private fun form(content: String, resources: String) = RawPdf.stream(content, "/Type/XObject/Subtype/Form/BBox[0 0 9 9]/Resources<<$resources>>")

    private fun packed(content: String, resources: String): String {
        val bytes = ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(content.toByteArray()) } }.toByteArray()
        return RawPdf.stream(String(bytes, Charsets.ISO_8859_1), "/Type/XObject/Subtype/Form/BBox[0 0 9 9]/Resources<<$resources>>/Filter/FlateDecode")
    }

    private fun fontList(count: Int) = (1..count).joinToString("", "/Font<<", ">>") { "/G$it<<>>" }

    private fun offering(category: String, entries: Map<String, PdfObject>) = PdfDictionary().also { resources ->
        resources.put(PdfName(category), PdfDictionary().also { list -> for ((name, value) in entries) list.put(PdfName(name), value) })
    }

    private fun fonts(vararg names: String) = offering("Font", names.associateWith { PdfDictionary() })

    private fun forms(vararg entries: Pair<String, Int>) = offering("XObject", entries.associate { (name, number) -> name to PdfIndirectReference(number) })

    private fun <T> asking(vararg objects: String, use: (ask: (number: Int, around: PdfDictionary) -> Boolean) -> T): T {
        val file = RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *objects)
        return PdfObjectSource.open(file).use { source ->
            val known = PdfSourceObjects(source)
            val names = PdfBorrowedNames(known)
            use { number, around -> names.startsWithAny(checkNotNull(known.form(PdfIndirectReference(number))), around) }
        }
    }

    @Test
    fun whatIsMetInACircleIsJudgedByItself() {
        val nested = 20
        asking(
            form("/A Do /C Do", "/XObject<</A 5 0 R/C 6 0 R>>"), form("/B Do", "/XObject<</B 4 0 R>>"), *Array(nested) { form("/D Do", "/XObject<</D ${7 + it} 0 R>>") }, form(borrower, "")
        ) { ask ->
            for ((offered, expected) in listOf("F1" to false, "F0" to true)) {
                for (number in listOf(4, 5, 6, 6 + nested)) assertEquals("$offered in $number", expected, ask(number, fonts(offered)))
            }
        }
    }

    @Test
    fun aPartIsNoOfferToItselfButToTheOthersWithItsList() {
        val twins = arrayOf(form("/A Do", "/Font 6 0 R"), form("/A Do", "/Font 6 0 R"), "<<>>")
        val itself = forms("A" to 4)
        for (order in listOf(listOf(4, 5, 4), listOf(5, 4, 5))) asking(*twins) { ask ->
            for (number in order) assertEquals("$number in $order", number == 5, ask(number, itself))
        }
        asking(*twins) { ask ->
            assertFalse("twice the same", ask(4, forms("A" to 4, "B" to 4)))
            assertTrue("and another one", ask(4, forms("A" to 4, "B" to 4, "C" to 5)))
        }
    }

    @Test
    fun everyPairOfListsIsComparedByItself() {
        val lists = arrayOf(form(borrower, "/Font<<>>"), form(borrower, "/Font<</F0<<>>>>"))
        val (nothing, another, font) = listOf(fonts(), fonts("F1"), fonts("F0"))
        for (order in listOf(listOf(4, 5, 4), listOf(5, 4, 5))) asking(*lists) { ask ->
            for (number in order) assertEquals("$number in $order", number == 4, ask(number, font))
        }
        asking(*lists) { ask ->
            for (around in listOf(nothing, font, another, font, nothing)) assertEquals(around.toString(), around === font, ask(4, around))
        }
    }

    @Test
    fun aPartWithALongListIsJudgedWhenItWasAskedInVainBefore() {
        val noise = "%" + String(CharArray(60_000) { '0' + Random(it).nextInt(10) }) + "\n"
        val filling = "0 g ".repeat(1_100_000)
        fun isFound(names: Int, inVain: Int) = asking(packed(noise + borrower, fontList(names)), packed(filling, "/Font<<>>")) { ask ->
            repeat(inVain) { assertFalse(ask(4, fonts("G1"))) }
            assertFalse("the two megabytes are gone", ask(5, fonts("F0")))
            ask(4, fonts("F0")).also { assertFalse(ask(4, fonts("G1"))) }
        }

        assertEquals("a short list is asked again and again", listOf(false, true), listOf(100, 101).map { isFound(it, 2) })
        assertEquals("not at once", listOf(false, true), listOf(1, 2).map { isFound(101, it) })
        asking(packed(filling, fontList(101)), packed(noise + borrower, "/Font<<>>")) { ask ->
            repeat(3) { assertFalse(ask(4, fonts("G1"))) }
            assertTrue("it takes nothing from the two megabytes", ask(5, fonts("F0")))
        }
    }
}
