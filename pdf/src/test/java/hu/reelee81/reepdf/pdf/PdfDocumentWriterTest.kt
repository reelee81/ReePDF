package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfVersion
import com.itextpdf.kernel.pdf.ReaderProperties
import hu.reelee81.reepdf.core.PdfString
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfDocumentWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val password = "secret".toByteArray()

    @Test
    fun everyPageIsFoundWhateverTheirNumber() {
        for (pages in listOf(1, 99, 100, 101, 250)) for (packed in listOf(false, true)) {
            val file = written(packed) { target -> repeat(pages) { target.writeEmptyPage(100f + it, 50.5f) } }

            opened(file) { pdf ->
                assertEquals(pages, pdf.numberOfPages)
                assertEquals(List(pages) { 100f + it }, (1..pages).map { pdf.getPage(it).pageSize.width })
                assertEquals(50.5f, pdf.getPage(pages).pageSize.height, 0f)
            }
            if (packed) {
                TestPdfs.assertPacked(file)
            } else {
                TestPdfs.assertWorkFile(file)
                val counts = Regex("/Count (\\d+)").findAll(file.readText(Charsets.ISO_8859_1)).map { it.groupValues[1].toInt() }.toList()
                assertEquals(pages, counts.last())
                assertEquals(pages, counts.dropLast(1).sum())
            }
        }
    }

    @Test
    fun everyObjectIsFoundWhateverTheirNumber() {
        for (count in listOf(1, 199, 200, 201, 70_000)) {
            lateinit var numbers: List<Int>
            val file = written(packed = true) { target ->
                numbers = List(count) { index -> target.newNumber().also { target.writeObject(it, text("<</Index $index>>")) } }
                target.writeEmptyPage(10f, 10f)
            }

            opened(file) { pdf ->
                assertEquals(List(count) { it }, numbers.map { (pdf.getPdfObject(it) as PdfDictionary).getAsNumber(PdfName("Index")).intValue() })
            }
        }
    }

    @Test
    fun objectsLargerThanAnObjectStreamAreKept() {
        val sizes = listOf(10, 700_000, 700_000, 3_000_000, 10)
        lateinit var numbers: List<Int>
        val file = written(packed = true) { target ->
            numbers = sizes.map { size -> target.newNumber().also { target.writeObject(it, text("<</Text<${"41".repeat(size)}>>>")) } }
            target.writeEmptyPage(10f, 10f)
        }

        opened(file) { pdf ->
            assertEquals(sizes, numbers.map { (pdf.getPdfObject(it) as PdfDictionary).getAsString(PdfName("Text")).valueBytes.size })
        }
        assertEquals(5, Regex("/Type/ObjStm").findAll(file.readText(Charsets.ISO_8859_1)).count())
    }

    @Test
    fun aNumberThatWasNeverWrittenIsNull() {
        for (packed in listOf(false, true)) {
            var free = 0
            val file = written(packed) { target ->
                free = target.newNumber()
                target.writeEmptyPage(10f, 10f)
            }

            opened(file) { pdf -> assertNull(pdf.getPdfObject(free)) }
        }
    }

    @Test
    fun streamsOfEverySizeOpenWithThePassword() {
        val random = Random(5)
        val contents = listOf(0, 1, 15, 16, 17, 65_535, 65_536, 65_537, 131_072, 200_001).map(random::nextBytes)
        for (packs in listOf(false, true)) for (isSizeKnown in listOf(false, true)) {
            lateinit var numbers: List<Int>
            val file = written(packed = true, password) { target ->
                numbers = contents.map { content ->
                    target.newNumber().also { number ->
                        if (isSizeKnown) {
                            target.beginStream(number, text("<</Note<4142>/Empty<>"), packs, encrypts = true, content.size)
                        } else {
                            target.beginStream(number, text("<</Note<4142>/Empty<>"), packs, encrypts = true)
                        }
                        target.append(content, 0, content.size)
                        target.endStream()
                    }
                }
                target.writeEmptyPage(10f, 10f)
            }

            opened(file, password) { pdf ->
                for ((number, content) in numbers.zip(contents)) {
                    val stream = pdf.getPdfObject(number) as PdfStream
                    assertEquals("AB", stream.getAsString(PdfName("Note")).value)
                    assertEquals("", stream.getAsString(PdfName("Empty")).value)
                    assertArrayEquals("$packs ${content.size}", content, stream.bytes)
                }
            }
        }
    }

    @Test
    fun textsOfEveryLengthOpenWithThePassword() {
        val random = Random(6)
        val contents = listOf(0, 1, 15, 16, 17, 31, 32, 33, 1_000).map(random::nextBytes)
        lateinit var numbers: List<Int>
        val file = written(packed = true, password) { target ->
            numbers = contents.map { content ->
                target.newNumber().also { number ->
                    target.beginStream(number, text("<</Note${PdfString(content)}"), compresses = false, encrypts = true)
                    target.endStream()
                }
            }
            target.writeEmptyPage(10f, 10f)
        }

        opened(file, password) { pdf ->
            for ((number, content) in numbers.zip(contents)) {
                assertArrayEquals("${content.size}", content, (pdf.getPdfObject(number) as PdfStream).getAsString(PdfName("Note")).valueBytes)
            }
        }
    }

    @Test
    fun theProducerAndTheDatesAreWrittenOnlyWhenAsked() {
        for (secret in listOf(null, password)) {
            val file = written(packed = true, secret, producer = "ReePDF 1.0") { it.writeEmptyPage(10f, 10f) }
            opened(file, secret) { pdf ->
                assertEquals(if (secret == null) PdfVersion.PDF_1_7 else PdfVersion.PDF_2_0, pdf.pdfVersion)
                assertEquals("ReePDF 1.0".takeIf { secret == null }, pdf.documentInfo.producer)
                for (date in listOf(PdfName.CreationDate, PdfName.ModDate)) {
                    val written = pdf.trailer.getAsDictionary(PdfName.Info).getAsString(date).value
                    assertTrue(written, Regex("""D:\d{14}[+-]\d\d'\d\d""").matches(written))
                }
            }
        }
        opened(written(packed = false) { it.writeEmptyPage(10f, 10f) }) { pdf -> assertNull(pdf.trailer.get(PdfName.Info)) }
    }

    @Test
    fun aLockedFileAllowsEverythingAndHidesEmptyTextsToo() {
        val file = written(packed = true, password) { target ->
            val number = target.newNumber()
            target.beginStream(number, text("<</Empty<>"), compresses = false, encrypts = true)
            target.endStream()
            target.writeEmptyPage(10f, 10f)
        }

        val protection = file.readText(Charsets.ISO_8859_1).let { text ->
            assertFalse(text.contains("<>"))
            text.substringAfter("<</Filter/Standard").substringBefore("\nendobj\n")
        }
        assertTrue(protection, protection.startsWith("/V 5/R 6/Length 256/O<") && "/P -4/CF<</StdCF<</AuthEvent/DocOpen/CFM/AESV3/Length 32>>>>" in protection)
        opened(file, password) { pdf -> assertEquals(1, pdf.numberOfPages) }
    }

    @Test
    fun theCipherIsStartedOnlyOnceForAWholeFile() {
        val source = File("src/main/java/hu/reelee81/reepdf/pdf/PdfCipher.kt").readText()

        assertEquals(1, source.split("cipher.init(").size - 1)
        assertFalse("init(" in source.substringAfter("fun start()"))
    }

    @Test
    fun everyPieceOfALockedFileStartsWithABlockOfItsOwn() {
        val pieces = 200
        val file = written(packed = true, password) { target ->
            repeat(pieces) {
                target.beginStream(target.newNumber(), text("<<"), compresses = false, encrypts = true, size = 0)
                target.endStream()
            }
            target.writeEmptyPage(10f, 10f)
        }

        val written = file.readText(Charsets.ISO_8859_1).split("<</Length 32>>\nstream\n").drop(1).map { it.take(32) }
        assertTrue("${written.size}", written.size >= pieces)
        assertEquals(written.size, written.map { it.take(16) }.toSet().size)
        assertEquals(written.size, written.map { it.drop(16) }.toSet().size)
    }

    @Test
    fun theSizeOfAnEmptyPageIsWrittenInFull() {
        val file = written(packed = false) { it.writeEmptyPage(2e7f, 1e-4f) }

        assertTrue(file.readText(Charsets.ISO_8859_1).contains("/MediaBox[0 0 20000000 0.00010]"))
    }

    @Test
    fun everyFileGetsAnIdOfItsOwn() {
        fun id(): String {
            var id = ""
            opened(written(packed = false) { it.writeEmptyPage(10f, 10f) }) { pdf -> id = "${pdf.trailer.getAsArray(PdfName.ID)}" }
            return id
        }

        assertNotEquals(id(), id())
    }

    private fun written(packed: Boolean, password: ByteArray? = null, producer: String? = null, write: (PdfDocumentWriter) -> Unit): File {
        val file = File(temp.root, "written.pdf").apply { writeBytes(ByteArray(5_000_000)) }
        PdfDocumentWriter(file, packed, password, producer).use {
            write(it)
            it.finish()
        }
        RawPdf.assertStrict(file)
        return file
    }

    private fun opened(file: File, password: ByteArray? = null, check: (PdfDocument) -> Unit) =
        PdfDocument(PdfReader(file.path, ReaderProperties().apply { if (password != null) setPassword(password) })).use(check)

    private fun text(content: String) = PdfByteText().apply { add(content) }
}
