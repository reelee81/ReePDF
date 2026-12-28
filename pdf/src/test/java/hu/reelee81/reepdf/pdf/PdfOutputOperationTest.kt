package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.exceptions.BadPasswordException
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfVersion
import com.itextpdf.kernel.pdf.ReaderProperties
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import java.io.File
import java.text.Normalizer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfOutputOperationTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var dir: File
    private val password = "secret".toByteArray(Charsets.UTF_8)

    @Before
    fun setUp() {
        dir = temp.newFolder()
    }

    @Test
    fun theLayoutIsCopiedUnderTheCleanedNameIntoItsOwnFolderWhereOlderExportsGo() {
        writeLayout(3)
        File(out(), "earlier").mkdirs()
        File(out(), "earlier/older.pdf").writeText("old export")
        File(out(), "older.pdf").writeText("old export")
        File(dir, "nup_temp_copy.pdf").writeText("copy")
        File(dir, "edited_1.pdf").writeText("viewer save")
        File(dir, "source_temp").mkdirs()

        val result = runBlocking { operation(baseName = "Profile_2: 1").execute {} }

        assertAlone("Profile_2_ 1.pdf", result.file)
        assertArrayEquals(nup().readBytes(), result.file.readBytes())
        assertEquals(setOf("nup_temp.pdf", "nup_temp_copy.pdf", "edited_1.pdf", "source_temp", "output"), dir.list()!!.toSet())
    }

    @Test
    fun anExportNeverTakesThePlaceOfAnEarlierOneOfTheSameName() {
        writeLayout(2)
        val earlier = HashSet<File>()

        for ((pwd, packed) in listOf(null to false, null to true, password to true, null to false)) {
            val result = runBlocking { operation(password = pwd, packed = packed).execute {} }

            assertAlone("Profile_2.pdf", result.file)
            assertTrue(earlier.add(result.file))
            assertEquals(listOf(result.file), earlier.filter { it.exists() })
        }
    }

    @Test
    fun aPackedExportKeepsEveryPageAndItsMarkersInObjectStreams() {
        writeLayout(5)
        TestPdfs.assertWorkFile(nup())
        val before = nup().readBytes()

        val result = runBlocking { operation(packed = true).execute {} }

        assertAlone("Profile_2.pdf", result.file)
        TestPdfs.assertPacked(result.file)
        assertEquals(pageContents(nup(), null), pageContents(result.file, null))
        assertEquals(pageWidths(nup(), null), pageWidths(result.file, null))
        assertEquals(pageMarkers(nup(), null), pageMarkers(result.file, null))
        assertArrayEquals(before, nup().readBytes())
    }

    @Test
    fun aMissingLayoutFailsWithTheGivenMessage() {
        val failure = runCatching { runBlocking { operation().execute {} } }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("layout missing", failure!!.message)
    }

    @Test
    fun aPasswordEncryptsThePackedExportAndKeepsEveryPage() {
        writeLayout(5)

        val result = runBlocking { operation(password = password, packed = true).execute {} }

        assertTrue(runCatching { PdfDocument(PdfReader(result.file)).use { } }.exceptionOrNull() is BadPasswordException)
        assertEquals(pageContents(nup(), null), pageContents(result.file, password))
        assertEquals(pageWidths(nup(), null), pageWidths(result.file, password))
        assertEquals(pageMarkers(nup(), null), pageMarkers(result.file, password))
        assertAlone("Profile_2.pdf", result.file)
        assertEquals(5, PdfDocument(PdfReader(nup())).use { it.numberOfPages })
    }

    @Test
    fun aPasswordExportIsPdf20WithRevision6AndNoMac() {
        writeLayout(3)

        val result = runBlocking { operation(password = password, packed = true).execute {} }

        assertEquals("%PDF-2.0", header(result.file))
        PdfDocument(reader(result.file, password)).use { pdf ->
            assertEquals(PdfVersion.PDF_2_0, pdf.pdfVersion)
            val encrypt = pdf.trailer.getAsDictionary(PdfName.Encrypt)
            assertEquals(5, encrypt.getAsNumber(PdfName.V).intValue())
            assertEquals(6, encrypt.getAsNumber(PdfName.R).intValue())
            assertEquals(PdfName.AESV3, encrypt.getAsDictionary(PdfName.CF).getAsDictionary(PdfName.StdCF).getAsName(PdfName.CFM))
            assertNull(pdf.trailer.get(PdfName.AuthCode))
        }
    }

    @Test
    fun aPackedExportWithoutPasswordStaysUnencryptedPdf17() {
        writeLayout(3)

        val result = runBlocking { operation(packed = true).execute {} }

        assertEquals("%PDF-1.7", header(result.file))
        PdfDocument(reader(result.file, null)).use { pdf ->
            assertEquals(PdfVersion.PDF_1_7, pdf.pdfVersion)
            assertFalse(pdf.reader.isEncrypted)
            assertNull(pdf.trailer.get(PdfName.Encrypt))
        }
    }

    @Test
    fun anAccentedPasswordOpensTheExportOnlyAsUtf8() {
        writeLayout(2)
        val accented = "árvíztűrő tükörfúrógép"

        val result = runBlocking { operation(password = accented.toByteArray(Charsets.UTF_8), packed = true).execute {} }

        assertEquals(pageContents(nup(), null), pageContents(result.file, accented.toByteArray(Charsets.UTF_8)))
        val withoutAccents = Normalizer.normalize(accented, Normalizer.Form.NFD).filter { it.category != CharCategory.NON_SPACING_MARK }
        for (wrong in listOf(accented.toByteArray(Charsets.ISO_8859_1), withoutAccents.toByteArray(Charsets.UTF_8))) {
            assertTrue(runCatching { pageContents(result.file, wrong) }.exceptionOrNull() is BadPasswordException)
        }
    }

    @Test
    fun aPasswordOver127BytesIsCutThereEvenInsideALetter() {
        writeLayout(1)
        val long = "é".repeat(100).toByteArray(Charsets.UTF_8)

        val result = runBlocking { operation(password = long, packed = true).execute {} }

        for (accepted in listOf(long, long.copyOf(127))) {
            assertEquals(pageContents(nup(), null), pageContents(result.file, accepted))
        }
        assertTrue(runCatching { pageContents(result.file, long.copyOf(126)) }.exceptionOrNull() is BadPasswordException)
    }

    @Test
    fun theBatchesDoNotChangeThePackedPages() {
        writeLayout(5)
        val expected = pageContents(nup(), null)

        for (pwd in listOf(null, password)) {
            for (batchSize in listOf(1, 2, 10)) {
                for (budget in listOf(0L, Long.MAX_VALUE)) {
                    val result = runBlocking {
                        operation(password = pwd, packed = true, batchSize = batchSize, budget = budget).execute {}
                    }
                    assertEquals(expected, pageContents(result.file, pwd))
                }
            }
        }
    }

    @Test
    fun aPasswordLocksALayoutWhoseImagesShareTheirFilterToo() {
        val pictures = listOf("First", "Second").associate { PdfName(it) to it.toByteArray() }
        PdfDocument(PdfIo.workFileWriter(nup().absolutePath)).use { pdf ->
            val filter = PdfName("DCTDecode").makeIndirect(pdf)
            val images = PdfDictionary()
            for ((name, content) in pictures) images.put(name, PdfStream(content).apply { put(PdfName.Filter, filter) })
            pdf.addNewPage(PageSize.A6).pdfObject.put(PdfName.Resources, PdfDictionary().apply { put(PdfName.XObject, images) })
        }

        for (pwd in listOf(null, password)) {
            val result = runBlocking { operation(password = pwd, packed = true).execute {} }

            PdfDocument(reader(result.file, pwd)).use { pdf ->
                val saved = pdf.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject)
                for ((name, content) in pictures) assertArrayEquals(content, saved.getAsStream(name).getBytes(false))
            }
        }
    }

    @Test
    fun aDiscardRemovesTheExport() {
        writeLayout(2)
        val operation = operation(password = password, packed = true)
        val result = runBlocking { operation.execute {} }
        File(result.file.parentFile, "output_pack.work").writeText("left over")

        runBlocking { operation.discard() }

        assertNothingIsLeft()
        assertTrue(nup().exists())
    }

    @Test
    fun aCancelAsThePackingStartsLeavesNoExportBehind() {
        writeLayout(4)
        val before = nup().readBytes()
        var job: Job? = null
        val operation = operation(packed = true, clock = { job?.cancel(); 0L })

        runBlocking {
            val started = launch(Dispatchers.Default, start = CoroutineStart.LAZY) { operation.execute {} }
            job = started
            started.start()
            started.join()
            assertTrue(started.isCancelled)
            operation.discard()
        }

        assertNothingIsLeft()
        assertArrayEquals(before, nup().readBytes())
    }

    @Test
    fun whenTheExportCannotBeWrittenTheOperationFailsAndTheLayoutIsLeftAlone() {
        writeLayout(2)
        val before = nup().readBytes()

        for ((pwd, packed) in listOf(null to false, null to true, password to true)) {
            val operation = operation(password = pwd, packed = packed, folder = File(nup(), "output"))

            val failure = runCatching { runBlocking { operation.execute {} } }.exceptionOrNull()
            runBlocking { operation.discard() }

            assertTrue(failure != null)
            assertArrayEquals(before, nup().readBytes())
        }
    }

    @Test
    fun runningOutOfMemoryLeavesNoHalfPackedFile() {
        writeLayout(4)
        val before = nup().readBytes()
        fun packing() = out().walk().filter { it.name == "output_pack.work" }.toList()
        val operation = operation(packed = true, clock = { if (packing().isEmpty()) 0L else throw OutOfMemoryError() })

        val failure = runCatching { runBlocking { operation.execute {} } }.exceptionOrNull()

        assertTrue(failure is OutOfMemoryError)
        assertEquals(emptyList<File>(), packing())
        assertArrayEquals(before, nup().readBytes())
    }

    @Test
    fun theNamesOfTheWorkFilesAreFreeAndLeaveTheWorkFilesAlone() {
        writeLayout(2)
        val before = nup().readBytes()
        File(dir, "nup_temp_copy.pdf").writeText("copy")

        for (name in listOf("nup_temp", "nup_temp_copy")) {
            for (packed in listOf(false, true)) {
                val secret = if (packed) password else null
                val result = runBlocking { operation(baseName = name, password = secret, packed = packed).execute {} }

                assertAlone("$name.pdf", result.file)
                assertEquals(pageContents(nup(), null), pageContents(result.file, secret))
            }
        }
        assertArrayEquals(before, nup().readBytes())
        assertEquals("copy", File(dir, "nup_temp_copy.pdf").readText())
    }

    @Test
    fun theBaseNameKeepsItsEndingAndADeviceNameBeforeTheFirstDotGetsAPrefix() {
        writeLayout(1)

        for ((base, expected) in listOf("Invoice.pdf" to "Invoice.pdf.pdf", "Invoice." to "Invoice..pdf", "NUL.txt" to "_NUL.txt.pdf")) {
            val result = runBlocking { operation(baseName = base).execute {} }

            assertAlone(expected, result.file)
            assertEquals(expected, result.name)
        }
    }

    @Test
    fun aDirectOpenGivesTheLayoutItselfWithTheCleanedNameAndLeavesTheOutputAlone() {
        writeLayout(3)
        val before = nup().readBytes()
        out().mkdirs()
        File(out(), "older.pdf").writeText("old export")

        val operation = operation(baseName = "Profile_2: 1", direct = true)
        val result = runBlocking { operation.execute {} }
        runBlocking { operation.discard() }

        assertEquals(nup(), result.file)
        assertEquals("Profile_2_ 1.pdf", result.name)
        assertArrayEquals(before, nup().readBytes())
        assertEquals(listOf("older.pdf"), out().list()!!.toList())
        assertEquals(setOf("nup_temp.pdf", "output"), dir.list()!!.toSet())
    }

    @Test
    fun aDirectOpenTakesTheNameOfAWorkFileToo() {
        writeLayout(2)

        val result = runBlocking { operation(baseName = "nup_temp", direct = true).execute {} }

        assertEquals(nup(), result.file)
        assertEquals("nup_temp.pdf", result.name)
        assertTrue(nup().isFile)
        assertFalse(out().exists())
    }

    @Test
    fun theLongestAllowedNamesAreExportedInEveryMode() {
        writeLayout(2)

        for (base in listOf("a".repeat(300), "ő".repeat(200))) {
            for ((pwd, packed) in listOf(null to false, null to true, password to true)) {
                val result = runBlocking { operation(baseName = base, password = pwd, packed = packed).execute {} }

                assertTrue(result.file.name.toByteArray(Charsets.UTF_8).size <= 255)
                assertEquals(pageContents(nup(), null), pageContents(result.file, pwd))
                assertAlone(result.name, result.file)
            }
        }
    }

    private fun nup() = File(dir, "nup_temp.pdf")

    private fun out() = File(dir, "output")

    private fun assertAlone(name: String, export: File) {
        assertEquals(listOf(export), out().walk().filter { it.isFile }.toList())
        assertEquals(listOf(export.parentFile), out().listFiles()!!.toList())
        assertEquals(name, export.name)
    }

    private fun assertNothingIsLeft() = assertEquals(emptyList<String>(), out().list()!!.toList())

    private fun writeLayout(pages: Int) {
        val generation = PdfEditProjection.newGeneration()
        PdfDocument(PdfIo.workFileWriter(nup().absolutePath)).use { pdf ->
            repeat(pages) { index ->
                val page = pdf.addNewPage(PageSize(200f + index, 300f))
                PdfCanvas(page).rectangle(10.0 + index, 10.0, 100.0, 100.0).fill().release()
                val matrix = doubleArrayOf(1.0, 0.0, 0.0, 1.0, index.toDouble(), 0.0)
                PdfEditProjection.markNupPage(page, listOf(PdfEditProjection.Cell(index, matrix)), generation)
            }
        }
    }

    private fun header(file: File): String = String(file.readBytes().copyOf(8), Charsets.ISO_8859_1)

    private fun reader(file: File, password: ByteArray?): PdfReader =
        PdfReader(file.absolutePath, ReaderProperties().apply { if (password != null) setPassword(password) })

    private fun pageContents(file: File, password: ByteArray?): List<String> =
        PdfDocument(reader(file, password)).use { pdf ->
            (1..pdf.numberOfPages).map { String(pdf.getPage(it).contentBytes, Charsets.ISO_8859_1) }
        }

    private fun pageWidths(file: File, password: ByteArray?): List<Float> =
        PdfDocument(reader(file, password)).use { pdf -> (1..pdf.numberOfPages).map { pdf.getPage(it).pageSize.width } }

    private fun pageMarkers(file: File, password: ByteArray?): List<String> =
        PdfDocument(reader(file, password)).use { pdf ->
            (1..pdf.numberOfPages).map { pdf.getPage(it).pdfObject.getAsDictionary(PdfName.PieceInfo).toString() }
        }

    private fun operation(
        baseName: String = "Profile_2",
        password: ByteArray? = null,
        packed: Boolean = false,
        batchSize: Int = 2,
        budget: Long = Long.MAX_VALUE,
        direct: Boolean = false,
        folder: File = out(),
        clock: () -> Long = { 0L }
    ) = PdfOutputOperation(
        files = PdfOutputOperation.Files(folder, nup()),
        input = PdfOutputOperation.Input(
            baseName = baseName,
            password = password,
            packed = packed,
            batchSize = batchSize,
            messages = PdfOutputOperation.Messages("layout missing", "rename failed"),
            budget = budget,
            direct = direct
        ),
        progress = PdfLayoutChangeOperation.Progress(clock, tickMs = 500L, idleMs = 1_000L)
    )
}
