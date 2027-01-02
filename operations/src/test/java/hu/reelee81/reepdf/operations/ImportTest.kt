package hu.reelee81.reepdf.operations

import com.itextpdf.kernel.pdf.EncryptionConstants
import com.itextpdf.kernel.pdf.WriterProperties
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.SharedFiles
import hu.reelee81.reepdf.pdf.PdfImportOperation
import hu.reelee81.reepdf.pdf.PdfMuPdfRepair
import hu.reelee81.reepdf.viewer.MainImageSize
import hu.reelee81.reepdf.viewer.MainPasswordError
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainWorkKind
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class ImportTest(private val importsAlone: Boolean) {
    @get:Rule
    val temp = TemporaryFolder()

    private val files = HashMap<String, ExternalFile>()
    private val bench by lazy { Bench(temp.root, files, Bench.withoutMuPdf(importsAlone = importsAlone)) }

    @After
    fun tearDown() = bench.close()

    @Test
    fun aChosenPdfBecomesPagesAndLeavesNoTemporaryFile() {
        files["one"] = file("one.pdf", 200, 210)

        bench.import("one")

        assertEquals(listOf(200, 210), bench.sources())
        assertEquals(2, bench.screen.list.count)
        assertEquals(listOf(true, true), listOf(bench.operations.hasWorkFile, bench.operations.hasSourceParts))
        assertEquals(setOf("nup_temp.pdf", "source_temp", "page_arrays.bin"), bench.cache())
        assertEquals(emptyList<MainScreenMessage>(), bench.told)
    }

    @Test
    fun sharedPdfsComeInTogetherInTheirOrderWithoutTheOtherFiles() {
        files["one"] = file("one.pdf", 200)
        files["notes"] = FakeFile("notes.txt", "text/plain", "notes".toByteArray())
        files["two"] = file("two.pdf", 210, 220)

        share(null, "one", "notes", "two")

        assertEquals(listOf(200, 210, 220), bench.sources())
        assertEquals(listOf(PdfOperationKind.IMPORT), bench.kinds)
        assertEquals(listOf("window"), bench.platform.calls)
    }

    @Test
    fun aJpegIsPlacedOnAPageOfItsOwnSize() {
        files["photo"] = image("photo.jpg", "photo.jpg")

        bench.import("photo")

        assertEquals(listOf(60), bench.sources())
        assertEquals(emptyList<String>(), bench.platform.calls)
    }

    @Test
    fun aPngIsRecognizedByItsContentAndBecomesAPageOfItsOwnSize() {
        files["scan"] = image("scan.jpg", "scan.png")

        share("scan", "scan")

        assertEquals(listOf(50), bench.sources())
        assertEquals(listOf("window"), bench.platform.calls)
        assertEquals(setOf("nup_temp.pdf", "source_temp", "page_arrays.bin"), bench.cache())
    }

    @Test
    fun anImageUnderAnotherNameComesInByItsContent() {
        files["dot"] = photo("dot.jpg", byteArrayOf(71, 73, 70, 56, 57, 97, 1, 0, 1, 0, -128, 0, 0, 0, 0, 0, -1, -1, -1, 44, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 68, 1, 0, 59))
        files["small"] = photo("small.png", bitmap(3, 2))
        files["large"] = photo("large.jpg", bitmap(50, 40))

        bench.import("dot", "small", "large")

        assertEquals(emptyList<MainScreenMessage>(), bench.told)
        assertEquals(listOf(1, 3, 50), bench.sources())
    }

    @Test
    fun anImageThatIsTooLargeOrUnreadableIsRefusedWithItsReason() {
        val refused = mapOf("wide.png" to png(8412, 10), "tall.png" to png(10, 8412)).mapValues { (_, content) -> content to "IMAGE_TOO_LARGE" } + mapOf(
            "flat.png" to png(10, 0), "negative.png" to png(-1, 10), "signature.png" to png(10, 10).copyOf(8), "cut.png" to png(10, 10).copyOf(45),
            "empty.png" to ByteArray(0), "notes.jpg" to "notes of a meeting".toByteArray(), "scan.jpg" to "RIFF1234WEBP".toByteArray()
        ).mapValues { (_, content) -> content to "IMAGE_UNREADABLE" }
        for ((name, expected) in refused) {
            files["image"] = photo(name, expected.first)
            bench.told.clear()
            bench.import("image")
            assertEquals(name, listOf(failed(expected.second)), bench.told)
            assertEquals(name, emptySet<String>(), bench.cache() - "page_arrays.bin")
        }

        files["largest"] = photo("largest.png", png(8411, 8411))
        bench.import("largest")
        assertEquals(listOf(8411), bench.sources())
    }

    @Test
    fun aJpegThatTheDrawingEngineCannotOpenIsRefused() {
        files["photo"] = image("photo.jpg", "photo.jpg")
        Bench(temp.newFolder(), files, Bench.withoutMuPdf(imageSize = { MainImageSize(0, 0) }, importsAlone = importsAlone)).use { blind ->
            blind.import("photo")

            assertEquals(listOf(failed("IMAGE_UNREADABLE")), blind.told)
            assertEquals(emptySet<String>(), blind.cache() - "page_arrays.bin")
        }
    }

    @Test
    fun aRunningImportAsksNothingOfTheScreen() {
        files["scan"] = image("scan.png", "scan.png")
        files["wide"] = photo("wide.png", png(8412, 10))
        files["notes"] = photo("notes.jpg", "notes of a meeting".toByteArray())
        bench.platform.asking = { check(!bench.host.runner.state.value.isBusy) { "$it is asked while the import runs" } }

        bench.import("scan", "wide", "notes")

        assertEquals(listOf(failed("IMAGE_TOO_LARGE"), failed("IMAGE_UNREADABLE")), bench.told)
        assertEquals(listOf(50), bench.sources())
    }

    @Test
    fun aSharedImageOfAnotherKindIsRefusedAndAnUnknownFileIsLeftOut() {
        files["scan"] = FakeFile("scan.webp", "image/webp", ByteArray(4))
        files["notes"] = FakeFile("notes.txt", "text/plain", ByteArray(4))

        share("scan", "scan")
        share("notes", "notes")

        assertEquals(listOf(MainScreenMessage.UnsupportedImage), bench.told)
        assertEquals(emptyList<PdfOperationKind>(), bench.kinds)
    }

    @Test
    fun aLockedPdfIsAskedForItsPasswordUntilItOpens() {
        files["locked"] = locked()
        bench.onMain { bench.operations.fileChosen("locked") }

        assertEquals("locked.pdf", bench.password().fileName)
        bench.answer("wrong")
        assertEquals(MainPasswordError.WRONG, bench.password(isWrong = true).error)
        bench.answer("secret")
        bench.free()

        assertEquals(listOf(240), bench.sources())
        assertEquals(emptyList<MainScreenMessage>(), bench.told)
    }

    @Test
    fun aPasswordThatTheOtherEngineRefusesIsAskedForAgain() {
        files["locked"] = locked()
        var refusals = 2
        Bench(temp.newFolder(), files, Bench.withoutMuPdf(rejectsPassword = { _, _ -> refusals-- > 0 })).use { strict ->
            strict.onMain { strict.operations.fileChosen("locked") }
            strict.password()
            repeat(2) {
                strict.answer("secret")
                strict.password(isWrong = true)
            }
            strict.answer("secret")
            strict.free()

            assertEquals(listOf(240), strict.sources())
        }
    }

    @Test
    fun aDamagedPdfComesInFromItsRepairedParts() {
        files["damaged"] = FakeFile("damaged.pdf", content = "damaged".toByteArray())
        val repair = PdfImportOperation.Repair { _, _, workDir, _, _, use ->
            use(listOf(pdf(File(workDir, "repaired.pdf"), 230)))
            PdfMuPdfRepair.Repaired(skippedPages = 2, annotationsLost = false)
        }
        Bench(temp.newFolder(), files, Bench.withoutMuPdf(repair = repair)).use { repairing ->
            repairing.import("damaged")

            assertEquals(listOf(230), repairing.sources())
            assertEquals(emptyList<MainScreenMessage>(), repairing.told)
            assertEquals(listOf(MainDialog.IMPORT_WARNINGS), repairing.screen.dialogs.shown.map { it.kind })
        }
    }

    @Test
    fun aClosedPasswordQuestionLeavesOnlyThatFileOut() {
        files["one"] = file("one.pdf", 200)
        files["locked"] = locked()
        files["two"] = file("two.pdf", 210)
        bench.onMain { bench.screen.works.receive(SharedFiles(listOf("one", "locked", "two"), null)) }

        val asked = bench.password()
        bench.onMain { bench.screen.dialogs.close(asked.kind) }
        bench.free()

        assertEquals(listOf(200, 210), bench.sources())
        assertEquals(setOf("nup_temp.pdf", "source_temp", "page_arrays.bin"), bench.cache())
    }

    @Test
    fun aFileThatCannotBeReadIsReportedAndLeavesNothingBehind() {
        files["gone"] = FakeFile("gone.pdf")
        files["broken"] = FakeFile("broken.pdf").apply { opening = { throw IOException("no connection") } }
        files["damaged"] = FakeFile("damaged.pdf", content = "damaged".toByteArray())

        bench.import("gone", "broken")
        assertEquals(listOf(failed("INPUT_MISSING"), failed("no connection")), bench.told)
        assertEquals(emptyList<PdfOperationKind>(), bench.kinds)

        files["cut"] = FakeFile("cut.pdf").apply { opening = { Cut() } }
        bench.told.clear()
        bench.import("cut")
        assertEquals(listOf(failed("connection lost")), bench.told)
        assertEquals(emptySet<String>(), bench.cache())

        bench.told.clear()
        bench.import("damaged")
        assertEquals(1, bench.told.size)
        assertEquals(MainFailure.IMPORT, (bench.told.single() as MainScreenMessage.OperationFailed).failure)
        assertEquals(emptyList<Int>(), bench.sources())
        assertEquals(emptySet<String>(), bench.cache() - "page_arrays.bin")
    }

    @Test
    fun runningOutOfMemoryIsReportedAndLeavesThePagesAlone() {
        files["one"] = file("one.pdf", 200)
        files["encrypted"] = locked(password = "")
        files["damaged"] = FakeFile("damaged.pdf", content = "damaged".toByteArray())
        files["photo"] = image("photo.jpg", "photo.jpg")
        val (first, second) = if (importsAlone) listOf("photo", "photo") else listOf("encrypted", "damaged")
        val native = Bench.withoutMuPdf({ _, _ -> throw OutOfMemoryError() }, { throw OutOfMemoryError() }, importsAlone = importsAlone) { _, _, _, _, _, _ -> throw OutOfMemoryError() }
        Bench(temp.newFolder(), files, native).use { small ->
            small.import("one")
            val cache = small.cache()

            small.import(first)
            assertEquals(listOf(failed("OUT_OF_MEMORY")), small.told)
            if (!importsAlone) assertEquals(listOf(PdfOperationKind.IMPORT), small.kinds)
            small.import(second)

            assertEquals(List(2) { failed("OUT_OF_MEMORY") }, small.told)
            assertEquals(listOf(200), small.sources())
            assertEquals(cache, small.cache())
        }
    }

    @Test
    fun aPdfNestedTooDeeplyForEveryReaderIsReported() {
        files["damaged"] = FakeFile("damaged.pdf", content = "damaged".toByteArray())
        Bench(temp.newFolder(), files, Bench.withoutMuPdf { _, _, _, _, _, _ -> throw StackOverflowError() }).use { shallow ->
            shallow.import("damaged")

            assertEquals(listOf(failed("The PDF is nested too deeply")), shallow.told)
        }
    }

    @Test
    fun aCancelledReadingDropsItsTemporaryFileAndLetsTheNextOneIn() {
        val reading = CountDownLatch(1)
        val gate = CountDownLatch(1)
        files["slow"] = FakeFile("slow.pdf").apply { opening = { Slow(reading, gate) } }
        files["one"] = file("one.pdf", 200)
        bench.onMain { bench.operations.fileChosen("slow") }
        reading.await()
        assertEquals(MainWorkKind.READING_FILE, bench.screen.works.current?.kind)
        assertEquals(1, bench.cache().count { "_in_" in it })

        bench.onMain { bench.screen.works.cancelPressed() }
        gate.countDown()
        bench.import("one")

        assertEquals(listOf(200), bench.sources())
        assertEquals(0, bench.cache().count { "_in_" in it })
        assertEquals(emptyList<MainScreenMessage>(), bench.told)
    }

    @Test
    fun aFileGivenToTheImportIsProtectedUntilTheRunningCleanUpEnds() {
        files["one"] = file("one.pdf", 200)
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Boolean>()
        bench.host.cleaner.clear({ File(temp.root, "nothing") }, ready = {
            entered.complete(Unit)
            gate.await()
        })
        bench.onMain {
            entered.await()
            bench.operations.fileChosen("one")
        }
        bench.await("the import has not begun") { bench.kinds == listOf(PdfOperationKind.IMPORT) }
        val incoming = File(File(temp.root, "cache"), bench.cache().single { "_in_" in it })
        assertTrue(bench.folder.isIncoming(incoming))

        gate.complete(true)
        bench.free()

        assertFalse(bench.folder.isIncoming(incoming))
        assertEquals(listOf(200), bench.sources())
    }

    private fun share(single: String?, vararg addresses: String) {
        bench.onMain { bench.screen.works.receive(SharedFiles(addresses.toList(), single)) }
        bench.free()
    }

    private fun failed(reason: String) = MainScreenMessage.OperationFailed(MainFailure.IMPORT, reason)

    private fun file(name: String, vararg widths: Int) = FakeFile(name, "application/pdf", pdf(temp.newFile(), *widths).readBytes())

    private fun locked(password: String = "secret") = FakeFile(
        "locked.pdf", "application/pdf",
        pdf(
            temp.newFile(), 240,
            properties = WriterProperties().setStandardEncryption(
                password.toByteArray(), "owner".toByteArray(), EncryptionConstants.ALLOW_PRINTING, EncryptionConstants.STANDARD_ENCRYPTION_128
            )
        ).readBytes()
    )

    private fun image(name: String, resource: String) = photo(name, File("src/test/resources", resource).readBytes())

    private fun photo(name: String, content: ByteArray) = FakeFile(name, "image/jpeg", content)

    private fun bitmap(width: Int, height: Int): ByteArray {
        val pixels = (width * 3 + 3) / 4 * 4 * height
        return ByteBuffer.allocate(BITMAP_HEADER + pixels).order(ByteOrder.LITTLE_ENDIAN)
            .put("BM".toByteArray()).putInt(BITMAP_HEADER + pixels).putInt(0).putInt(BITMAP_HEADER)
            .putInt(40).putInt(width).putInt(height).putShort(1).putShort(24).putInt(0).putInt(pixels).array()
    }

    companion object {
        private const val BITMAP_HEADER = 54

        @JvmStatic
        @Parameterized.Parameters(name = "alone: {0}")
        fun ways() = listOf(false, true)
    }

    private class Cut : InputStream() {
        private var given = false

        override fun read(): Int = error("read by blocks")

        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            if (given) throw IOException("connection lost")
            given = true
            return 1
        }
    }

    private class Slow(private val reading: CountDownLatch, private val gate: CountDownLatch) : InputStream() {
        private var given = false

        override fun read(): Int = error("read by blocks")

        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            if (given) {
                reading.countDown()
                gate.await()
            }
            given = true
            return 1
        }
    }
}
