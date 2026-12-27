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
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImportTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val files = HashMap<String, ExternalFile>()
    private val bench by lazy { Bench(temp.root, files) }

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
    fun aPngIsRecognizedByItsContentAndGoesThroughThePlatform() {
        files["scan"] = image("scan.jpg", "scan.png")
        bench.platform.size = MainImageSize(50, 20)

        share("scan", "scan")

        assertEquals(listOf(50), bench.sources())
        assertEquals(listOf("window", "png 50x20"), bench.platform.calls)
    }

    @Test
    fun anImageThatIsTooLargeOrUnreadableIsRefusedWithItsReason() {
        files["photo"] = image("photo.jpg", "photo.jpg")
        for ((size, text) in listOf(
            MainImageSize(8412, 10) to "IMAGE_TOO_LARGE", MainImageSize(10, 8412) to "IMAGE_TOO_LARGE", MainImageSize(-1, -1) to "IMAGE_UNREADABLE"
        )) {
            bench.platform.size = size
            bench.told.clear()
            bench.import("photo")
            assertEquals(listOf(failed(text)), bench.told)
        }
        bench.platform.size = MainImageSize(8411, 8411)
        bench.import("photo")
        assertEquals(listOf(60), bench.sources())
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
        val native = Bench.withoutMuPdf({ _, _ -> throw OutOfMemoryError() }) { _, _, _, _, _, _ -> throw OutOfMemoryError() }
        Bench(temp.newFolder(), files, native).use { small ->
            small.import("one")
            val cache = small.cache()

            small.import("encrypted")
            assertEquals(listOf(failed("OUT_OF_MEMORY")), small.told)
            assertEquals(listOf(PdfOperationKind.IMPORT), small.kinds)
            small.import("damaged")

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

    private fun image(name: String, resource: String) = FakeFile(name, "image/jpeg", File("src/test/resources", resource).readBytes())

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
