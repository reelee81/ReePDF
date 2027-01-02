package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.font.PdfFontFactory
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.StampingProperties
import com.itextpdf.kernel.pdf.WriterProperties
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfRevisionRecoveryTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun aLeftoverTailAfterAValidFileIsCutOff() {
        val valid = makePdf("VALID REVISION")
        val input = temporary.newFile("overwritten.pdf").apply {
            writeBytes(valid + "\n9 0 obj\n<</Garbage true>>\nendobj\ntrailer\n<</Size 10/Root 9 0 R>>\nstartxref\n0\n%%EOF\n".toByteArray(Charsets.ISO_8859_1))
        }
        var text = ""
        var recoveredBytes = ByteArray(0)
        val recovered = PdfRevisionRecovery.withEarlierRevision(input, temporary.root, {}, ::hasPages) { revision ->
            recoveredBytes = revision.readBytes()
            text = PdfDocument(PdfReader(revision)).use { PdfTextExtractor.getTextFromPage(it.getPage(1)) }
        }
        assertTrue(recovered)
        assertTrue(text.contains("VALID REVISION"))
        assertArrayEquals(valid.copyOf(recoveredBytes.size), recoveredBytes)
        assertTrue(temporary.root.listFiles().orEmpty().none { it.name.startsWith("revision_") })
    }

    @Test
    fun aFileWithASingleRevisionIsNotTouched() {
        val input = temporary.newFile("single.pdf").apply { writeBytes(makePdf("ONLY")) }
        var called = false
        val recovered = PdfRevisionRecovery.withEarlierRevision(input, temporary.root, {}, ::hasPages) { called = true }
        assertFalse(recovered)
        assertFalse(called)
    }

    @Test
    fun theSuppliedOverwrittenFileOpensFromItsValidRevision() {
        val input = TestPdfs.file("issue9418.pdf")
        var pages = 0
        val recovered = PdfRevisionRecovery.withEarlierRevision(input, temporary.root, {}, ::hasPages) { revision ->
            pages = PdfDocument(PdfReader(revision)).use { it.numberOfPages }
        }
        assertTrue(recovered)
        assertEquals(1, pages)
    }

    @Test
    fun aCancelledSearchStopsBeforeTryingARevisionAndLeavesNoRevisionFile() {
        val valid = makePdf("VALID REVISION")
        val input = temporary.newFile("cancelled.pdf").apply {
            writeBytes(valid + "\n9 0 obj\n<</Garbage true>>\nendobj\n%%EOF\n".toByteArray(Charsets.ISO_8859_1))
        }
        var checks = 0
        var tried = false

        assertThrows(CancellationException::class.java) {
            PdfRevisionRecovery.withEarlierRevision(
                input, temporary.root, { if (++checks == 4) throw CancellationException("cancelled") }, { tried = true; true }
            ) { }
        }

        assertFalse(tried)
        assertTrue(temporary.root.listFiles().orEmpty().none { it.name.startsWith("revision_") })
    }

    @Test
    fun aCutInsideALaterSaveLeadsBackToTheLastWholeOne() {
        for (isPacked in listOf(false, true)) {
            val first = makePdf("FIRST", isPacked)
            val both = withLaterSave(first, isPacked)
            val whole = endOfLastMarker(first)
            val text = both.toString(Charsets.ISO_8859_1)
            val firstObject = Regex("\\d+ \\d+ obj").find(text, first.size)!!.range.last + 1
            val table = if (isPacked) text.indexOf("/XRef", first.size) + "/XRef".length else text.indexOf("xref", first.size) + "xref".length
            val input = temporary.newFile()

            for (size in 0..both.size) {
                input.writeBytes(both.copyOf(size))
                val expected = if (size in firstObject until table) whole.toLong() else null
                assertEquals("$isPacked $size", expected, PdfRevisionRecovery.lastWholeSaveBeforeACut(input) {})
            }
        }
    }

    @Test
    fun whatStandsBehindAWholeFileIsNoCutUnlessItHoldsAnObject() {
        val whole = makePdf("WHOLE")
        val end = endOfLastMarker(whole).toLong()
        val padding = "\u0000".repeat(100_000)
        val tails = mapOf(
            "" to null, "\n" to null, padding to null, "\n5 objects" to null, "x 0 obj" to null, "90 obj" to null, "\n9 0obj" to null, "9 0 endobj" to null,
            "\n9 0 obj" to end, "$padding\n9 0 obj\n<<>>\nendobj" to end, "\n9 0 obj$padding" to end, "\n9 0\r\nobj" to end,
            "\n9 0 obj\nxref\n0 1" to null, "\n9 0 obj<</Type/XRef" to null, "\n9 0 obj\nxref\n10 0 obj" to end, "\n9 0 obj\nstartxref" to end,
            "\n9 0 obj\nstartxref\n0\n%%EOF" to end, "\n9 0 obj\nstartxref\n%%EOF" to end, "\n9 0 obj\n77\n%%EOF" to end, "\n9 0 obj\nstartxref\n77\n%%EOF" to null
        )
        for ((tail, expected) in tails) {
            val input = temporary.newFile().apply { writeBytes(whole + tail.toByteArray(Charsets.ISO_8859_1)) }
            assertEquals(tail.take(40), expected, PdfRevisionRecovery.lastWholeSaveBeforeACut(input) {})
        }
        val cut = temporary.newFile().apply { writeBytes(whole.copyOf(whole.size - 200)) }
        assertNull(PdfRevisionRecovery.lastWholeSaveBeforeACut(cut) {})
    }

    @Test
    fun theTableOfASaveIsLookedForFromTheHeaderToo() {
        val whole = makePdf("WHOLE")
        val end = endOfLastMarker(whole).toLong()
        val text = whole.toString(Charsets.ISO_8859_1)
        fun found(file: ByteArray) = PdfRevisionRecovery.lastWholeSaveBeforeACut(temporary.newFile().apply { writeBytes(file + "\n9 0 obj\n<<>>\n".toByteArray()) }) {}

        val junk = "junk before the header\n".toByteArray()
        assertEquals("counted from the header", end + junk.size, found(junk + whole))
        val table = Regex("startxref\n(\\d+)").find(text)!!.groupValues[1].toInt()
        assertEquals("counted from the start of the file", end + junk.size, found(junk + text.replace("startxref\n$table", "startxref\n${table + junk.size}").toByteArray(Charsets.ISO_8859_1)))
        for (shift in listOf(-3, 1, 5_000_000)) assertNull("$shift", found(text.replace("startxref\n$table", "startxref\n${table + shift}").toByteArray(Charsets.ISO_8859_1)))
        assertEquals("a space before the table", end + 2, found(text.replace("xref\n0 ", "  xref\n0 ").toByteArray(Charsets.ISO_8859_1)))
    }

    @Test
    fun aTableOutsideTheFileIsNoTableAndNoError() {
        val whole = makePdf("WHOLE")
        val text = whole.toString(Charsets.ISO_8859_1)
        val table = Regex("startxref\n(\\d+)").find(text)!!.groupValues[1]
        for (before in listOf("", "junk before the header\n")) {
            val first = before.toByteArray() + whole
            for (place in listOf(5L * first.size, 1L shl 31, 1L shl 44, 1L shl 62, Long.MAX_VALUE - 5, Long.MAX_VALUE)) {
                val second = text.replace("startxref\n$table", "startxref\n$place").toByteArray(Charsets.ISO_8859_1)
                val input = temporary.newFile().apply { writeBytes(first + second + "\n9 0 obj\n<<>>\n".toByteArray()) }
                assertEquals("$before$place", endOfLastMarker(first).toLong(), PdfRevisionRecovery.lastWholeSaveBeforeACut(input) {})
            }
        }
    }

    @Test
    fun theEndOfASaveIsFoundWhereverItFallsAmongTheBlocks() {
        val save = "startxref\n123\n%%EOF\n".toByteArray()
        for (shift in 0..2 * save.size) {
            val input = temporary.newFile()
            val before = ByteArray(64 * 1024 - save.size - 8 + shift).also { "xref".toByteArray().copyInto(it, 123) }
            input.writeBytes(before + save + "9 0 obj\n".toByteArray() + ByteArray(5_000))
            assertEquals("$shift", 64L * 1024 - 8 + shift - 1, PdfRevisionRecovery.lastWholeSaveBeforeACut(input) {})
        }
    }

    @Test
    fun aWholeFileIsOnlyReadAtItsEnd() {
        val whole = AttachedPdf().apply { addPage(300, "0 g ".repeat(80_000)) }.apply { save() }.bytes
        val wrongAddress = whole.toString(Charsets.ISO_8859_1).replace("startxref\n", "startxref\n1").toByteArray(Charsets.ISO_8859_1)
        val input = temporary.newFile()
        for ((file, expected) in listOf(whole to 2, wrongAddress to 8)) {
            var checks = 0
            input.writeBytes(file)
            assertNull(PdfRevisionRecovery.lastWholeSaveBeforeACut(input) { checks++ })
            assertEquals(expected, checks)
        }

        var checks = 0

        input.appendBytes(ByteArray(5_000))
        assertThrows(CancellationException::class.java) {
            PdfRevisionRecovery.lastWholeSaveBeforeACut(input) { if (++checks == 5) throw CancellationException("cancelled") }
        }
    }

    private fun withLaterSave(first: ByteArray, isPacked: Boolean): ByteArray {
        val bytes = ByteArrayOutputStream()
        val properties = WriterProperties().setFullCompressionMode(isPacked)
        PdfDocument(PdfReader(first.inputStream()), PdfWriter(bytes, properties), StampingProperties().useAppendMode()).use { pdf ->
            PdfCanvas(pdf.getPage(1)).beginText().setFontAndSize(PdfFontFactory.createFont(), 12f).moveText(20.0, 600.0).showText("LATER").endText()
        }
        return bytes.toByteArray()
    }

    private fun endOfLastMarker(file: ByteArray): Int = file.toString(Charsets.ISO_8859_1).lastIndexOf("%%EOF") + "%%EOF".length

    private fun hasPages(file: File): Boolean = try {
        PdfDocument(PdfReader(file).setMemorySavingMode(true)).use { it.numberOfPages > 0 }
    } catch (_: Exception) {
        false
    }

    private fun makePdf(text: String, isPacked: Boolean = false): ByteArray {
        val bytes = ByteArrayOutputStream()
        PdfDocument(PdfWriter(bytes, WriterProperties().setFullCompressionMode(isPacked))).use { pdf ->
            PdfCanvas(pdf.addNewPage()).beginText().setFontAndSize(PdfFontFactory.createFont(), 12f)
                .moveText(20.0, 700.0).showText(text).endText()
        }
        return bytes.toByteArray()
    }
}
