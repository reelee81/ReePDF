package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.mac.MacValidationException
import com.itextpdf.kernel.pdf.CompressionConstants
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfPage
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PageArraysFile
import hu.reelee81.reepdf.core.PdfCropRect
import hu.reelee81.reepdf.core.WorkFileBackup
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class PdfImportOperationTest(private val importsAlone: Boolean) {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var dir: File
    private val crop = PdfCropRect(0.1f, 0.1f, 0.9f, 0.9f)
    private val config = NupConfig(1, 2, 0, isLandscape = true, drawFrame = false, scaleIndividually = false, fitIndividually = false)
    private val singleUp = NupConfig(1, 1, 0, isLandscape = false, drawFrame = false, scaleIndividually = false, fitIndividually = false)
    private val helpless = PdfImportOperation.Repair { _, _, _, _, _, _ -> null }

    @Before
    fun setUp() {
        dir = temp.newFolder()
    }

    @Test
    fun aPdfIsAppendedAndTheLayoutIsRebuiltAfterTheBackups() {
        writeMarked(source(), 3, firstWidth = 200f)
        nup().writeText("old layout")
        val imported = writeMarked(File(dir, "1_in.pdf"), 2, firstWidth = 300f)
        val crops = mapOf(1 to crop)

        val result = runBlocking {
            operation(
                listOf(PdfImportOperation.Source(imported, null, null)),
                crops = crops,
                rotation = intArrayOf(1, 2, 3),
                position = intArrayOf(9)
            ).execute {}
        }

        assertEquals(listOf(200f, 201f, 202f, 300f, 301f), pageWidths(source()))
        assertArrayEquals(intArrayOf(1, 2, 3, 0, 0), result.rotation)
        assertArrayEquals(intArrayOf(9, 5, 5, 5, 5), result.position)
        assertEquals(crops, result.crops)
        assertEquals(config, result.config)
        assertEquals(3, pageCount(nup()))
        TestPdfs.assertWorkFile(nup())
        assertEquals(3, pageCount(File(dir, "source_temp_copy/0001.pdf")))
        assertEquals("old layout", File(dir, "nup_temp_copy.pdf").readText())
        assertFalse(imported.exists())
        assertFalse(File(dir, "nup_temp.pdf.part").exists())
        assertNull(result.pageSizes)
        assertTrue(result.importWarnings.isEmpty())
    }

    @Test
    fun theSelectedSourcePagesAreRegroupedForTheNewLayout() {
        writeMarked(source(), 4, firstWidth = 200f)
        val imported = writeMarked(File(dir, "1_in.pdf"), 1, firstWidth = 300f)

        val result = runBlocking {
            operation(
                listOf(PdfImportOperation.Source(imported, null, null)),
                config = singleUp,
                oldPerGroup = 2,
                selected = listOf(1)
            ).execute {}
        }

        assertEquals(listOf(2, 3), result.selected.sorted())
        assertEquals(5, pageCount(nup()))
        val sizes = result.pageSizes!!
        assertArrayEquals(floatArrayOf(200f, 201f, 202f, 203f, 300f), sizes.widths, 0f)
    }

    @Test
    fun theFirstImportCreatesTheSourceWithoutSelection() {
        val imported = writeMarked(File(dir, "1_in.pdf"), 3, firstWidth = 300f)

        val result = runBlocking {
            operation(listOf(PdfImportOperation.Source(imported, null, null)), selected = listOf(0)).execute {}
        }

        assertEquals(listOf(300f, 301f, 302f), pageWidths(source()))
        assertArrayEquals(intArrayOf(0, 0, 0), result.rotation)
        assertArrayEquals(intArrayOf(5, 5, 5), result.position)
        assertEquals(emptyList<Int>(), result.selected)
        assertEquals(2, pageCount(nup()))
        assertFalse(File(dir, "source_temp_copy").exists())
    }

    @Test
    fun severalFilesAreAppendedInOrderForEveryBatchSize() {
        for (batchSize in listOf(1, 2, 10)) {
            writeMarked(source(), 1, firstWidth = 200f)
            val first = writeMarked(File(dir, "1_a.pdf"), 2, firstWidth = 300f)
            val second = writeMarked(File(dir, "2_b.pdf"), 3, firstWidth = 400f)

            runBlocking {
                operation(
                    listOf(PdfImportOperation.Source(first, null, null), PdfImportOperation.Source(second, null, null)),
                    batchSize = batchSize
                ).execute {}
            }

            assertEquals(listOf(200f, 300f, 301f, 400f, 401f, 402f), pageWidths(source()))
            assertFalse(first.exists())
            assertFalse(second.exists())
        }
    }

    @Test
    fun importsAfterAFullPartGoIntoANewPartAndLeaveTheFullOneUntouched() {
        writeMarked(source(), 1000, firstWidth = 200f)
        val full = source().readBytes()

        for ((round, entry) in listOf(300f to 2, 400f to 1).withIndex()) {
            val imported = writeMarked(File(dir, "${round}_in.pdf"), entry.second, firstWidth = entry.first)
            runBlocking {
                operation(listOf(PdfImportOperation.Source(imported, null, null)), config = singleUp, batchSize = 50).execute {}
            }
        }

        assertEquals(listOf("0001.pdf", "0002.pdf"), sourceDir().list()!!.sorted())
        assertArrayEquals(full, source().readBytes())
        assertEquals(listOf(300f, 301f, 400f), pageWidths(File(sourceDir(), "0002.pdf")))
        assertEquals(1003, pageCount(nup()))
    }

    @Test
    fun anImageIsConvertedBeforeItIsAppended() {
        writeMarked(source(), 1, firstWidth = 200f)
        val image = File(dir, "1_photo.png").apply { writeText("png") }
        val converted = mutableListOf<File>()

        runBlocking {
            operation(
                listOf(PdfImportOperation.Source(image, null, null, isImage = true)),
                imageToPdf = { file, _ ->
                    converted += file
                    writeMarked(File(dir, "from_image.pdf"), 1, firstWidth = 500f)
                }
            ).execute {}
        }

        assertEquals(listOf(image), converted)
        assertEquals(listOf(200f, 500f), pageWidths(source()))
        assertFalse(image.exists())
        assertFalse(File(dir, "from_image.pdf").exists())
    }

    @Test
    fun theConversionOfAnImageNoticesThatTheImportIsCancelled() {
        val image = File(dir, "1_photo.png").apply { writeText("png") }
        var asked = 0
        val failure = runCatching {
            runBlocking {
                val operation = operation(
                    listOf(PdfImportOperation.Source(image, null, null, isImage = true)),
                    imageToPdf = { _, ensureActive ->
                        ensureActive()
                        asked++
                        cancel()
                        ensureActive()
                        error("the conversion went on")
                    }
                )
                operation.execute {}
            }
        }.exceptionOrNull()

        assertEquals(1, asked)
        assertTrue("$failure", failure is CancellationException)
    }

    @Test
    fun aPasswordProtectedPdfIsAppendedWithItsPassword() {
        writeMarked(source(), 1, firstWidth = 200f)
        val locked = TestPdfs.locked(File(dir, "1_locked.pdf"))

        runBlocking {
            operation(listOf(PdfImportOperation.Source(locked, "secret".toByteArray(), null))).execute {}
        }

        assertEquals(listOf(200f, 300f), pageWidths(source()))
    }

    @Test
    fun aFileThatDidNotOpenGoesStraightToTheRepair() {
        writeMarked(source(), 1, firstWidth = 200f)
        val broken = writeMarked(File(dir, "1_broken.pdf"), 1, firstWidth = 300f)
        val repairedPart = writeMarked(File(dir, "part.pdf"), 2, firstWidth = 600f)
        val repaired = mutableListOf<File>()

        runBlocking {
            operation(
                listOf(PdfImportOperation.Source(broken, null, IOException("open failed"))),
                repair = { input, _, _, _, _, block ->
                    repaired += input
                    block(listOf(repairedPart))
                    PdfMuPdfRepair.Repaired(skippedPages = 0, annotationsLost = false)
                }
            ).execute {}
        }

        assertEquals(listOf(broken), repaired)
        assertEquals(listOf(200f, 600f, 601f), pageWidths(source()))
    }

    @Test
    fun aPartlyRepairedFileIsReportedWithItsNameSkippedPagesAndLostAnnotations() {
        writeMarked(source(), 1, firstWidth = 200f)
        val good = writeMarked(File(dir, "1_good.pdf"), 1, firstWidth = 300f)
        val broken = writeMarked(File(dir, "2_broken.pdf"), 1, firstWidth = 400f)
        val repairedPart = writeMarked(File(dir, "part.pdf"), 2, firstWidth = 600f)

        val result = runBlocking {
            operation(
                listOf(
                    PdfImportOperation.Source(good, null, null, name = "good.pdf"),
                    PdfImportOperation.Source(broken, null, IOException("open failed"), name = "broken.pdf")
                ),
                repair = { _, _, _, _, _, block ->
                    block(listOf(repairedPart))
                    PdfMuPdfRepair.Repaired(skippedPages = 3, annotationsLost = true)
                }
            ).execute {}
        }

        assertEquals(listOf(200f, 300f, 600f, 601f), pageWidths(source()))
        val warning = result.importWarnings.single()
        assertEquals("broken.pdf", warning.name)
        assertEquals(3, warning.skippedPages)
        assertTrue(warning.missingContent)
        assertFalse(warning.earlierRevision)
    }

    @Test
    fun aPageThatCannotBeReadIsLeftOutAndTheOthersKeepTheirRotations() {
        assumeTrue(importsAlone)
        writeMarked(source(), 1, firstWidth = 200f)
        val pages = listOf("/MediaBox[0 0 300 900]/Rotate 90", ") )", "/MediaBox[0 0 301 900]", "/MediaBox[0 0 302 900]/Rotate 180")
        val damaged = RawPdf.write(
            File(dir, "1_damaged.pdf"), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R 4 0 R 5 0 R 6 0 R 99 0 R]/Count 5>>",
            *pages.map { "<</Type/Page/Parent 2 0 R$it>>" }.toTypedArray()
        )
        val good = writeMarked(File(dir, "2_good.pdf"), 2, firstWidth = 400f)

        val result = runBlocking {
            operation(
                listOf(PdfImportOperation.Source(damaged, null, null, name = "damaged.pdf", pages = 5), PdfImportOperation.Source(good, null, null, pages = 2)),
                rotation = intArrayOf(2),
                position = intArrayOf(7)
            ).execute {}
        }

        assertEquals(listOf(200f, 300f, 301f, 302f, 400f, 401f), pageWidths(source()))
        assertArrayEquals(intArrayOf(2, 3, 0, 2, 0, 0), result.rotation)
        assertArrayEquals(intArrayOf(7, 5, 5, 5, 5, 5), result.position)
        val warning = result.importWarnings.single()
        assertEquals("damaged.pdf" to 2, warning.name to warning.skippedPages)
        assertFalse(warning.missingContent || warning.earlierRevision)
    }

    @Test
    fun aFileOpenedFromAnEarlierRevisionIsReported() {
        writeMarked(source(), 1, firstWidth = 200f)
        val valid = writeMarked(File(dir, "valid.pdf"), 1, firstWidth = 300f).readBytes()
        val overwritten = File(dir, "1_overwritten.pdf").apply {
            writeBytes(valid + "\n9 0 obj\n<</Garbage true>>\nendobj\ntrailer\n<</Size 10/Root 9 0 R>>\nstartxref\n0\n%%EOF\n".toByteArray(Charsets.ISO_8859_1))
        }

        val result = runBlocking {
            operation(
                listOf(PdfImportOperation.Source(overwritten, null, IOException("open failed"), name = "overwritten.pdf")),
                repair = helpless
            ).execute {}
        }

        assertEquals(listOf(200f, 300f), pageWidths(source()))
        val warning = result.importWarnings.single()
        assertEquals("overwritten.pdf", warning.name)
        assertEquals(0, warning.skippedPages)
        assertFalse(warning.missingContent)
        assertTrue(warning.earlierRevision)
    }

    @Test
    fun aRevisionNestedTooDeeplyIsPassedOverForAnEarlierOne() {
        val valid = writeMarked(File(dir, "valid.pdf"), 1, firstWidth = 300f).readBytes()
        val nested = TestPdfs.nested(File(dir, "nested.pdf"), inCatalog = true).readBytes()
        val damaged = File(dir, "1_damaged.pdf").apply { writeBytes(valid + nested + "damaged\n%%EOF\n".toByteArray()) }

        val result = runBlocking {
            operation(
                listOf(PdfImportOperation.Source(damaged, null, IOException("open failed"))),
                repair = helpless
            ).execute {}
        }

        assertEquals(listOf(300f), pageWidths(source()))
        assertTrue(result.importWarnings.single().earlierRevision)
    }

    @Test
    fun aPictureWhoseFilterIsNoFilterComesInDirectlyAndFromARepairedPart() {
        val filters: List<(PdfPage) -> PdfObject> = listOf({ PdfNumber(5) }, { page -> page.getContentStream(0) })
        for ((index, filter) in filters.withIndex()) {
            val picture = writePicture(File(dir, "1_picture.pdf"), 300f + index, filter)
            val part = picture.copyTo(File(dir, "part.pdf"), overwrite = true)
            val damaged = File(dir, "2_damaged.pdf").apply { writeText("damaged") }

            runBlocking {
                operation(
                    listOf(PdfImportOperation.Source(picture, null, null), PdfImportOperation.Source(damaged, null, IOException("open failed"))),
                    config = singleUp,
                    oldPerGroup = 1,
                    repair = { _, _, _, _, _, block ->
                        block(listOf(part))
                        PdfMuPdfRepair.Repaired(skippedPages = 0, annotationsLost = false)
                    }
                ).execute {}
            }

            assertEquals(List(2) { 300f + index }, pageWidths(source()).takeLast(2))
            assertEquals(2 * (index + 1), pageCount(nup()))
        }
    }

    @Test
    fun anUnrepairableFileFailsWithTheOpenFailureAndRestoresTheWorkFiles() {
        writeMarked(source(), 2, firstWidth = 200f)
        nup().writeText("old layout")
        val good = writeMarked(File(dir, "1_good.pdf"), 1, firstWidth = 300f)
        val broken = File(dir, "2_broken.pdf").apply { writeText("not a pdf") }
        val operation = operation(
            listOf(PdfImportOperation.Source(good, null, null), PdfImportOperation.Source(broken, null, IOException("open failed"))),
            repair = helpless
        )

        val failure = runCatching { runBlocking { operation.execute {} } }.exceptionOrNull()

        assertTrue(failure is IOException)
        if (!importsAlone) assertEquals("open failed", failure?.message)
        assertEquals(listOf(200f, 201f), pageWidths(source()))
        assertEquals("old layout", nup().readText())
        assertFalse(good.exists())
        assertFalse(broken.exists())
        assertFalse(File(dir, "source_temp_copy").exists())
        assertFalse(File(dir, "nup_temp_copy.pdf").exists())

        runBlocking { operation.restoreIfBackedUp() }
        assertEquals(listOf(200f, 201f), pageWidths(source()))
    }

    @Test
    fun runningOutOfMemoryRestoresTheWorkFilesAndTriesNoRepair() {
        for (moment in listOf("source_temp/0001.pdf.work", "nup_temp.pdf.part")) {
            dir.listFiles().orEmpty().forEach { it.deleteRecursively() }
            writeMarked(source(), 2, firstWidth = 200f)
            nup().writeText("old layout")
            val imported = writeMarked(File(dir, "1_in.pdf"), 1, firstWidth = 300f)
            val progress = TestPdfs.outOfMemoryWhen { File(dir, moment).exists() }

            val failure = runCatching {
                runBlocking { operation(listOf(PdfImportOperation.Source(imported, null, null)), progress = progress).execute {} }
            }.exceptionOrNull()

            assertTrue(moment, failure is OutOfMemoryError)
            assertEquals(moment, listOf(200f, 201f), pageWidths(source()))
            assertEquals(moment, "old layout", nup().readText())
            assertTrue(moment, dir.listFiles().orEmpty().all { it == sourceDir() || it == nup() })
        }
    }

    @Test
    fun aCancelDuringTheCopyingOrTheLayoutBringsTheOldPagesBack() {
        for (moment in listOf("source_temp/0001.pdf.work", "nup_temp.pdf.part")) {
            dir.listFiles().orEmpty().forEach { it.deleteRecursively() }
            writeMarked(source(), 2, firstWidth = 200f)
            nup().writeText("old layout")
            val imported = writeMarked(File(dir, "1_in.pdf"), 3, firstWidth = 300f)
            var job: Job? = null
            val cancelling = PdfLayoutChangeOperation.Progress({ if (File(dir, moment).exists()) job?.cancel(); 0L }, tickMs = 60_000L, idleMs = 1_000L)
            val operation = operation(listOf(PdfImportOperation.Source(imported, null, null)), progress = cancelling)

            runBlocking {
                val running = launch(Dispatchers.Default, start = CoroutineStart.LAZY) { operation.execute {} }
                job = running
                running.join()
                assertTrue(moment, running.isCancelled)
                operation.restoreIfBackedUp()
            }

            assertEquals(moment, listOf(200f, 201f), pageWidths(source()))
            assertEquals(moment, "old layout", nup().readText())
            assertEquals(moment, listOf("0001.pdf"), sourceDir().list().orEmpty().asList())
            assertTrue(moment, dir.listFiles().orEmpty().all { it == sourceDir() || it == nup() })
        }
    }

    @Test
    fun aPdfNestedTooDeeplyGoesToTheRepair() {
        val nested = TestPdfs.nested(File(dir, "1_nested.pdf"), inCatalog = false)
        val repairedPart = writeMarked(File(dir, "part.pdf"), 1, firstWidth = 600f)
        assertNull(PdfImportOperation.probe(nested, null, {}) { _, _ -> false }.failure)

        runBlocking {
            operation(
                listOf(PdfImportOperation.Source(nested, null, null)),
                repair = { _, _, _, _, _, block ->
                    block(listOf(repairedPart))
                    PdfMuPdfRepair.Repaired(skippedPages = 0, annotationsLost = false)
                }
            ).execute {}
        }

        assertEquals(listOf(600f), pageWidths(source()))
    }

    @Test
    fun aPdfWhoseCatalogIsNestedTooDeeplyIsADamagedOne() {
        val probe = PdfImportOperation.probe(TestPdfs.nested(File(dir, "1_nested.pdf"), inCatalog = true), null, {}) { _, _ -> false }

        assertTrue(probe.canOpen)
        assertTrue(probe.failure is IOException)
    }

    @Test
    fun theWorkFilesAreRestoredOnlyAfterTheyWereBackedUp() {
        writeMarked(source(), 2, firstWidth = 200f)
        nup().writeText("old layout")
        val imported = writeMarked(File(dir, "1_in.pdf"), 1, firstWidth = 300f)
        val operation = operation(listOf(PdfImportOperation.Source(imported, null, null)))

        runBlocking { operation.restoreIfBackedUp() }
        assertEquals(2, pageCount(source()))
        assertTrue(imported.exists())

        runBlocking { operation.execute {} }
        assertEquals(3, pageCount(source()))

        runBlocking { operation.restoreIfBackedUp() }
        assertEquals(listOf(200f, 201f), pageWidths(source()))
        assertEquals("old layout", nup().readText())
        assertTrue(dir.listFiles().orEmpty().all { it == sourceDir() || it == nup() })
    }

    @Test
    fun theProbeTellsPlainLockedAndBrokenFilesApart() {
        val plain = writeMarked(File(dir, "plain.pdf"), 1, firstWidth = 300f)
        val locked = TestPdfs.locked(File(dir, "locked.pdf"))
        val broken = File(dir, "broken.pdf").apply { writeText("not a pdf") }
        val accepts = { _: File, _: ByteArray? -> false }

        val plainProbe = PdfImportOperation.probe(plain, null, {}, accepts)
        val lockedProbe = PdfImportOperation.probe(locked, null, {}, accepts)
        val wrongProbe = PdfImportOperation.probe(locked, "wrong", {}, accepts)
        val unlockedProbe = PdfImportOperation.probe(locked, "secret", {}, accepts)
        val rejectedProbe = PdfImportOperation.probe(locked, "secret", {}) { _, _ -> true }
        val brokenProbe = PdfImportOperation.probe(broken, null, {}, accepts)

        assertTrue(plainProbe.canOpen)
        assertNull(plainProbe.failure)
        assertFalse(plainProbe.noPages)
        assertEquals(1, plainProbe.pages)
        assertEquals(0, brokenProbe.pages)
        assertFalse(lockedProbe.canOpen)
        assertFalse(wrongProbe.canOpen)
        assertTrue(unlockedProbe.canOpen)
        assertArrayEquals("secret".toByteArray(), unlockedProbe.password)
        assertNull(lockedProbe.password)
        assertFalse(rejectedProbe.canOpen)
        assertTrue(brokenProbe.canOpen)
        assertNotNull(brokenProbe.failure)
    }

    @Test
    fun anAccentedPasswordOpensTheFilesEncryptedWithItsUtf8AndItsPdfDocEncodingBytes() {
        val typed = "Café"
        val utf8 = typed.toByteArray(Charsets.UTF_8)
        val pdfDocEncoded = typed.toByteArray(Charsets.ISO_8859_1)
        val asked = mutableListOf<Pair<String, List<Byte>?>>()
        val accepts = { file: File, password: ByteArray? ->
            asked += file.name to password?.toList()
            false
        }

        for (revision in 2..6) {
            val asUtf8 = TestPdfs.encrypted(File(dir, "unicode_$revision.pdf"), utf8, revision)
            val asPdfDoc = TestPdfs.encrypted(File(dir, "legacy_$revision.pdf"), pdfDocEncoded, revision)

            val probes = listOf(asUtf8, asPdfDoc).map { PdfImportOperation.probe(it, typed, {}, accepts) }

            assertEquals("R$revision", listOf(true, true), probes.map { it.canOpen })
            assertEquals("R$revision", listOf(utf8.toList(), pdfDocEncoded.toList()), probes.map { it.password?.toList() })
        }
        val expected = (2..6).flatMap { listOf("unicode_$it.pdf" to utf8.toList(), "legacy_$it.pdf" to pdfDocEncoded.toList()) }
        assertEquals(expected, asked)
    }

    @Test
    fun aPasswordWithANoBreakSpaceOpensAFileEncryptedWithItsPreparedForm() {
        val typed = "Café${Typography.nbsp}1"
        val prepared = "Café 1".toByteArray(Charsets.UTF_8)
        val accepts = { _: File, _: ByteArray? -> false }

        for (revision in 5..6) {
            val file = TestPdfs.encrypted(File(dir, "prepared_$revision.pdf"), prepared, revision)

            val probe = PdfImportOperation.probe(file, typed, {}, accepts)

            assertTrue("R$revision", probe.canOpen)
            assertArrayEquals("R$revision", prepared, probe.password)
        }
    }

    @Test
    fun aCandidateWinsOnlyWhenMuPdfAcceptsItToo() {
        val typed = "Café"
        val utf8 = typed.toByteArray(Charsets.UTF_8)
        val file = TestPdfs.encrypted(File(dir, "unicode.pdf"), utf8, 4)
        val asked = mutableListOf<List<Byte>?>()

        val probe = PdfImportOperation.probe(file, typed, {}) { _, password ->
            asked += password?.toList()
            true
        }

        assertFalse(probe.canOpen)
        assertNull(probe.password)
        assertEquals(listOf(utf8.toList()), asked)
    }

    @Test
    fun aFileThatFailsAfterTheRightPasswordGoesToTheRepairWithThatPassword() {
        val typed = "Café"
        val pdfDocEncoded = typed.toByteArray(Charsets.ISO_8859_1)
        val file = TestPdfs.encrypted(File(dir, "legacy.pdf"), pdfDocEncoded, 3)
        val text = String(file.readBytes(), Charsets.ISO_8859_1)
        val root = Regex("/Root [0-9] 0 R").findAll(text).single()
        file.writeBytes(text.replaceRange(root.range, "/Root 9 0 R").toByteArray(Charsets.ISO_8859_1))
        val accepts = { _: File, _: ByteArray? -> false }

        val wrong = PdfImportOperation.probe(file, "wrong", {}, accepts)
        val probe = PdfImportOperation.probe(file, typed, {}, accepts)

        assertFalse(wrong.canOpen)
        assertTrue(probe.canOpen)
        assertNotNull(probe.failure)
        assertArrayEquals(pdfDocEncoded, probe.password)
    }

    @Test
    fun aPdfWhoseMacCannotBeCheckedGoesToTheRepairWithItsPassword() {
        val passwords = listOf("secret", "Café")
        val files = passwords.map { TestPdfs.macProtected(File(dir, "$it.pdf"), it.toByteArray()) }
        val repairedPart = writeMarked(File(dir, "part.pdf"), 1, firstWidth = 600f)
        val given = mutableListOf<String?>()

        val result = TestPdfs.withoutDigests {
            val sources = files.zip(passwords) { file, typed ->
                assertFalse(PdfImportOperation.probe(file, "wrong", {}) { _, _ -> false }.canOpen)
                val probe = PdfImportOperation.probe(file, typed, {}) { _, _ -> false }
                assertTrue(probe.canOpen && probe.failure is MacValidationException)
                PdfImportOperation.Source(file, probe.password, probe.failure)
            }
            runBlocking {
                operation(
                    sources,
                    repair = { _, password, _, _, _, block ->
                        given += password?.decodeToString()
                        block(listOf(repairedPart))
                        PdfMuPdfRepair.Repaired(skippedPages = 0, annotationsLost = false)
                    }
                ).execute {}
            }
        }

        assertEquals(passwords, given)
        assertEquals(listOf(600f, 600f), pageWidths(source()))
        assertTrue(result.importWarnings.isEmpty())
    }

    @Test
    fun aCancelledProbeTriesNoFurtherCandidate() {
        assertProbeStopsAtTheSecondCheck(Charsets.ISO_8859_1)
    }

    @Test
    fun aCancelledProbeDoesNotOpenTheFileWithMuPdf() {
        assertProbeStopsAtTheSecondCheck(Charsets.UTF_8)
    }

    private fun assertProbeStopsAtTheSecondCheck(charset: Charset) {
        val typed = "Café"
        val file = TestPdfs.encrypted(File(dir, "${charset.name()}.pdf"), typed.toByteArray(charset), 4)
        var checks = 0
        val asked = mutableListOf<List<Byte>?>()

        val thrown = runCatching {
            PdfImportOperation.probe(file, typed, {
                checks++
                if (checks > 1) throw CancellationException("cancelled")
            }) { _, password ->
                asked += password?.toList()
                false
            }
        }.exceptionOrNull()

        assertTrue(charset.name(), thrown is CancellationException)
        assertEquals(charset.name(), 2, checks)
        assertEquals(charset.name(), emptyList<List<Byte>?>(), asked)
    }

    @Test
    fun thePageArraysFileHoldsTheGrownArraysOfTheNewLayout() {
        writeMarked(source(), 3, firstWidth = 200f)
        nup().writeText("old layout")
        val imported = writeMarked(File(dir, "1_in.pdf"), 2, firstWidth = 300f)

        val result = runBlocking {
            operation(
                listOf(PdfImportOperation.Source(imported, null, null)),
                crops = mapOf(1 to crop),
                rotation = intArrayOf(1, 2, 3),
                position = intArrayOf(9)
            ).execute {}
        }

        val written = PageArraysFile(dir).read(nup())
        assertEquals(PageArrays(intArrayOf(1, 2, 3, 0, 0), intArrayOf(9, 5, 5, 5, 5), mapOf(1 to crop)), written)
        assertEquals(PageArrays(result.rotation, result.position, result.crops), written)
    }

    private fun sourceDir() = File(dir, "source_temp")

    private fun source() = File(sourceDir(), "0001.pdf")

    private fun nup() = File(dir, "nup_temp.pdf")

    private fun writeMarked(file: File, pages: Int, firstWidth: Float): File {
        file.parentFile?.mkdirs()
        PdfDocument(PdfWriter(file)).use { pdf ->
            repeat(pages) { index ->
                val page = pdf.addNewPage(PageSize(firstWidth + index, 300f))
                PdfCanvas(page).rectangle(10.0, 10.0, 100.0, 100.0).fill().release()
            }
        }
        return file
    }

    private fun writePicture(file: File, width: Float, filter: (PdfPage) -> PdfObject): File {
        PdfDocument(PdfWriter(file)).use { pdf ->
            val page = pdf.addNewPage(PageSize(width, 300f))
            val picture = PdfStream(ByteArray(300) { it.toByte() }, CompressionConstants.NO_COMPRESSION).apply {
                put(PdfName.Subtype, PdfName.Image)
                put(PdfName.Width, PdfNumber(10))
                put(PdfName.Height, PdfNumber(10))
                put(PdfName.ColorSpace, PdfName.DeviceRGB)
                put(PdfName.BitsPerComponent, PdfNumber(8))
                put(PdfName.Filter, filter(page))
                makeIndirect(pdf)
            }
            page.resources.pdfObject.put(PdfName.XObject, PdfDictionary().apply { put(PdfName("Im"), picture) })
            page.getContentStream(0).setData("q 200 0 0 200 20 20 cm /Im Do Q".toByteArray())
        }
        return file
    }

    private fun pageCount(file: File): Int = PdfDocument(PdfReader(file)).use { it.numberOfPages }

    private fun pageWidths(file: File): List<Float> =
        PdfDocument(PdfReader(file)).use { pdf -> (1..pdf.numberOfPages).map { pdf.getPage(it).pageSize.width } }

    private fun operation(
        sources: List<PdfImportOperation.Source>,
        config: NupConfig = this.config,
        oldPerGroup: Int = 2,
        crops: Map<Int, PdfCropRect> = emptyMap(),
        rotation: IntArray = IntArray(0),
        position: IntArray = IntArray(0),
        selected: List<Int> = emptyList(),
        batchSize: Int = 2,
        progress: PdfLayoutChangeOperation.Progress = PdfLayoutChangeOperation.Progress({ 0L }, tickMs = 500L, idleMs = 1_000L),
        imageToPdf: (image: File, ensureActive: () -> Unit) -> File = { _, _ -> error("no image expected") },
        repair: PdfImportOperation.Repair? = null
    ) = PdfImportOperation(
        files = PdfLayoutChangeOperation.Files(
            dir,
            sourceDir(),
            nup(),
            WorkFileBackup(dir, "source_temp", "nup_temp.pdf", "source_temp_copy", "nup_temp_copy.pdf", PageArraysFile(dir))
        ),
        input = PdfImportOperation.Input(
            sources = sources,
            oldPerGroup = oldPerGroup,
            config = config,
            crops = crops,
            rotation = rotation,
            position = position,
            defaultPosition = 5,
            batchSize = batchSize,
            selected = selected
        ),
        progress = progress,
        imageToPdf = imageToPdf,
        repair = repair ?: PdfImportOperation.Repair { _, _, _, _, _, _ -> error("no repair expected") },
        noPages = if (importsAlone && (repair == null || repair === helpless)) "no pages" else null
    )

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "alone: {0}")
        fun ways() = listOf(false, true)
    }
}
