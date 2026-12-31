package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.DeflaterOutputStream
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

    private fun source(vararg objects: String): File =
        RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *objects)

    private fun <T> asking(vararg objects: String, use: (ask: (number: Int, around: PdfDictionary) -> Boolean) -> T): T = asking(source(*objects), use = use)

    private fun <T> asking(file: File, memory: PdfPartMemory = PdfPartMemory(), use: (ask: (number: Int, around: PdfDictionary) -> Boolean) -> T): T =
        PdfObjectSource.open(file).use { source ->
            val known = PdfSourceObjects(source)
            val names = PdfBorrowedNames(known, memory)
            use { number, around -> names.any(checkNotNull(known.form(PdfIndirectReference(number))), around) }
        }

    @Test
    fun whatIsKnownOfAFileIsNotReadAgainWhenItIsOpenedAnew() {
        val long = "0 g ".repeat(500_000)
        val file = source(packed(long, ""), packed("/A Do $long", "/XObject<</A 4 0 R>>"), packed("0 g ".repeat(5_000_000), ""), packed(borrower, ""), packed(long, fontList(200)), form("$borrower /A Do", "/XObject<</A 4 0 R>>"), packed("/F9 9 Tf $long", ""), form("/A Do", "/XObject<</A 4 0 R>>"))
        val memory = PdfPartMemory()
        val expected = mapOf(4 to false, 5 to false, 6 to true, 7 to true, 9 to true, 10 to false)
        for (round in 1..3) asking(file, memory) { ask ->
            for ((number, isBorrower) in expected) {
                val read = TestMemory.allocatedBy { assertEquals("$number, round $round", isBorrower, ask(number, fonts("F0"))) }
                assertEquals("$number is read in round $round: $read", round == 1 && number in setOf(4, 5, 6, 10), read > 1_000_000)
            }
            assertFalse("beyond the limits, but nothing is offered", ask(6, fonts()))
            assertTrue("what it needs is not forgotten", ask(10, fonts("F9")))
            val around = TestMemory.allocatedBy { if (round > 1) assertFalse(ask(11, fonts("F0"))) }
            assertTrue("what a new one places is known: $around", around < 1_000_000)
            val settled = TestMemory.allocatedBy { repeat(2) { assertFalse(ask(8, fonts("G1"))) } }
            assertEquals("settled in round $round: $settled", round == 1, settled > 1_000_000)
        }
        asking(file) { ask -> assertTrue("another memory knows nothing", TestMemory.allocatedBy { ask(4, fonts("F0")) } > 1_000_000) }
    }

    @Test
    fun theContentsOfManyPartsTakeTheRoomOfOne() {
        val parts = Array(60) { packed("0 g ".repeat(40_000) + "$it w", "") }
        asking(*parts) { ask ->
            val taken = TestMemory.allocatedBy { for (number in parts.indices) assertFalse(ask(4 + number, fonts("F0"))) }
            assertTrue("$taken", taken < 60 * 160_000)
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
        fun isJudgedBefore(names: Int, inVain: Int): Boolean {
            val file = source(form(borrower, fontList(names)), form("0 g ".repeat(100_000), "/Font<<>>"))
            return asking(file) { ask ->
                repeat(inVain) { assertFalse(ask(4, fonts("G1"))) }
                val place = file.readText(Charsets.ISO_8859_1).indexOf(borrower)
                RandomAccessFile(file, "rw").use { it.seek(place.toLong()); it.write(borrower.replace("F0", "F9").toByteArray()) }
                assertFalse("another part is read in between", ask(5, fonts("F0")))
                ask(4, fonts("F0"))
            }
        }

        assertEquals("a short list is asked again and again", listOf(false, true), listOf(100, 101).map { isJudgedBefore(it, 2) })
        assertEquals("not at once", listOf(false, true), listOf(1, 2).map { isJudgedBefore(101, it) })
    }

    @Test
    fun everyPartIsReadToItsEnd() {
        val filling = "0 g ".repeat(1_100_000)
        asking(packed(filling, "/Font<<>>"), packed(filling + borrower, "/Font<<>>"), packed(filling + borrower, "/Font<</F0<<>>>>")) { ask ->
            assertEquals(listOf(false, true, false), listOf(4, 5, 6).map { ask(it, fonts("F0")) })
            assertFalse(ask(5, fonts("F1")))
        }
    }
}
