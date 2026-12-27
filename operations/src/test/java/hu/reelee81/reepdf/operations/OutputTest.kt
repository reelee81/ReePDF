package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.viewer.MainOwnViewer
import hu.reelee81.reepdf.viewer.MainPasswordError
import hu.reelee81.reepdf.viewer.MainScreenMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OutputTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val target = FakeFile("Saved.pdf")
    private val bench by lazy {
        val content = pdf(temp.newFile(), 200, 210).readBytes()
        Bench(temp.root, mapOf("one" to FakeFile("one.pdf", "application/pdf", content), "target" to target)).also { it.import("one") }
    }
    private val made: File
        get() = bench.outputs().single()

    @After
    fun tearDown() = bench.close()

    @Test
    fun everyOutputIsHandedOverUnderTheNameOfTheField() {
        output { print() }
        output { share() }
        output { save() }

        assertEquals(listOf("print Label_1_.pdf", "share Label_1_.pdf", "save Label_1_.pdf"), bench.platform.calls)
        assertEquals(listOf(PdfOperationKind.PRINT, PdfOperationKind.SEND, PdfOperationKind.SAVE_EXPORT), bench.kinds.drop(1))
        assertEquals(2, widths(bench.folder.nup).size)
        assertEquals(widths(bench.folder.nup), widths(made))
        assertEquals(emptyList<MainScreenMessage>(), bench.told)
    }

    @Test
    fun aPrintedFileIsAByteForByteCopyAndTheOthersArePacked() {
        output { print() }
        assertArrayEquals(bench.folder.nup.readBytes(), made.readBytes())

        output { share() }
        assertFalse(bench.folder.nup.readBytes().contentEquals(made.readBytes()))
    }

    @Test
    fun aSharedFileIsLockedWithThePasswordThatWasTypedTwice() {
        bench.onMain {
            bench.screen.fields.onPassword(true)
            bench.operations.share()
        }
        bench.password()
        bench.answer("secret")
        bench.answer("wrong")
        assertEquals(MainPasswordError.MISMATCH, bench.password(isWrong = true).error)
        repeat(2) { bench.answer("secret") }
        bench.free()

        val shared = made
        assertThrows(Exception::class.java) { widths(shared) }
        assertEquals(widths(bench.folder.nup), widths(shared, "secret".toByteArray()))
        assertEquals("%PDF-2.0", shared.readBytes().decodeToString(0, 8))
    }

    @Test
    fun aClosedPasswordQuestionStartsNoOutputAndPrintingAsksNothing() {
        bench.onMain {
            bench.screen.fields.onPassword(true)
            bench.operations.save()
        }
        val asked = bench.password()
        bench.onMain { bench.screen.dialogs.close(asked.kind) }
        bench.free()
        assertEquals(emptyList<String>(), bench.platform.calls)

        output { print() }
        assertEquals(listOf("print Label_1_.pdf"), bench.platform.calls)
    }

    @Test
    fun aSharedFileStaysAfterTheReturnAndWhateverElseHappensUntilTheNextOutput() {
        output { share() }
        val shared = made.readBytes()

        bench.onMain {
            bench.screen.paused()
            bench.screen.stopped()
            bench.screen.started()
            bench.screen.resumed()
        }
        assertStays(shared)
        bench.onMain { bench.operations.open(0) }
        bench.await("the viewer did not open") { bench.screen.own.shown is MainOwnViewer }
        assertStays(shared)
        bench.onMain { (bench.screen.own.shown as MainOwnViewer).onCancelWait() }
        assertStays(shared)
        bench.onMain { bench.screen.operations.rotate(0) }
        assertStays(shared)
        repeat(2) {
            bench.onMain { bench.screen.operations.delete(0) }
            assertStays(shared)
        }
        assertEquals(setOf("output"), bench.cache())

        bench.import("one")
        assertStays(shared)
        output { print() }
        assertFalse(shared.contentEquals(made.readBytes()))
    }

    @Test
    fun aLaterFileOfTheSameNameIsOutOfReachForWhoeverGotTheEarlierOne() {
        output { share() }
        val earlier = made
        bench.onMain { bench.screen.operations.delete(0) }
        bench.free()

        output { share() }

        assertEquals(earlier.name, made.name)
        assertEquals(1, widths(made).size)
        assertFalse(earlier.exists())
    }

    @Test
    fun aSharedFileGoesWithTheExitAndWithAFreshStart() {
        output { share() }
        bench.onMain { bench.screen.destroyed(finishing = true, newest = true) }
        bench.await("the cache is not cleared") { bench.cache().isEmpty() }

        bench.folder.output.mkdirs()
        File(bench.folder.output, "Label.pdf").writeText("shared")
        Bench(temp.root).use { next ->
            next.onMain { next.screen.operations.freshStart() }
            next.free()
            assertEquals(emptySet<String>(), next.cache())
        }
    }

    @Test
    fun theLeftoversOfAnEarlierEditGoWhenAFileIsHandedOver() {
        val handOvers: List<ScreenOperations.() -> Unit> = listOf({ share() }, { print() })
        for (handOver in handOvers) {
            val leftover = bench.folder.newEdited().apply { writeText("edited") }
            output(handOver)
            assertFalse(leftover.exists())
            assertEquals("Label_1_.pdf", made.name)
        }
    }

    @Test
    fun aPrintedFileGoesWhenThePrintingEndsButNotTheOneSharedMeanwhile() {
        output { print() }
        val printed = bench.platform.printed
        output { share() }
        bench.onMain { printed() }
        bench.free()
        assertEquals("Label_1_.pdf", made.name)

        output { print() }
        bench.onMain { bench.platform.printed() }
        bench.free()
        assertEquals(setOf("nup_temp.pdf", "source_temp", "page_arrays.bin"), bench.cache())
    }

    @Test
    fun anOutputThatCannotBeHandedOverIsReportedAndRemoved() {
        bench.platform.printing = { throw IOException("no printer") }
        output { print() }
        assertFalse(bench.folder.output.exists())
        bench.platform.saving = { throw IOException("no app") }
        output { save() }
        assertFalse(bench.folder.output.exists())
        bench.platform.sharing = { false }
        output { share() }
        assertFalse(bench.folder.output.exists())
        bench.platform.sharing = { throw IOException("no uri") }
        output { share() }

        assertEquals(listOf(failed(MainFailure.GENERATE, "no printer"), failed(MainFailure.GENERATE, "no app"), failed(MainFailure.SHARE, "no uri")), bench.told)
    }

    @Test
    fun aSavedFileIsWrittenIntoTheEmptiedTargetAndItsCopyIsRemoved() {
        target.written.write("a longer file that was there before".toByteArray())
        output { save() }
        val exported = made.readBytes()

        bench.onMain { bench.operations.saveTargetChosen("target") }
        bench.await("nothing is told") { bench.told.isNotEmpty() }
        bench.free()

        assertArrayEquals(exported, target.written.toByteArray())
        assertFalse(target.isDeleted)
        assertEquals(listOf(MainScreenMessage.PdfSaved), bench.told)
        assertFalse(bench.folder.output.exists())
        assertNull(bench.screen.operations.pendingSavePath)
    }

    @Test
    fun aCancelledTargetRemovesTheFileThatWaitedForIt() {
        output { save() }

        bench.onMain { bench.operations.saveTargetChosen(null) }
        bench.free()

        assertFalse(bench.folder.output.exists())
        assertEquals(listOf(PdfOperationKind.IMPORT, PdfOperationKind.SAVE_EXPORT), bench.kinds)
        assertEquals(emptyList<MainScreenMessage>(), bench.told)
    }

    @Test
    fun aTargetThatCannotBeWrittenIsDeletedAndTheReasonIsTold() {
        val failures: Map<String, () -> OutputStream?> = mapOf(
            "OUTPUT_MISSING" to { null },
            "read only" to { throw IOException("read only") },
            "disk full" to { Failing(IOException("disk full")) },
            "OUT_OF_MEMORY" to { Failing(OutOfMemoryError()) }
        )
        for ((reason, opening) in failures) {
            bench.told.clear()
            target.emptying = opening
            output { save() }
            bench.onMain { bench.operations.saveTargetChosen("target") }
            bench.await("nothing is told") { bench.told.isNotEmpty() }
            bench.free()

            assertEquals(listOf(failed(MainFailure.GENERATE, reason)), bench.told)
            assertTrue(reason, target.isDeleted)
            assertFalse(bench.folder.output.exists())
        }
    }

    @Test
    fun aCancelledSaveDeletesItsTargetAndKeepsThePages() {
        val writing = CountDownLatch(1)
        val gate = CountDownLatch(1)
        target.emptying = { Slow(writing, gate) }
        output { save() }
        bench.onMain { bench.operations.saveTargetChosen("target") }
        writing.await()
        bench.onMain { bench.screen.operations.cancelPressed() }
        gate.countDown()
        bench.await("the target is not deleted") { target.isDeleted }
        bench.free()

        assertEquals(listOf(200, 210), bench.sources())
        assertEquals(2, bench.screen.list.count)
        assertEquals(emptyList<MainScreenMessage>(), bench.told)
    }

    private fun output(start: ScreenOperations.() -> Unit) {
        bench.onMain { bench.operations.start() }
        bench.free()
    }

    private fun assertStays(shared: ByteArray) {
        bench.await("the screen is busy") { bench.screen.own.isOpen || bench.screen.operations.busy().takesIncoming }
        bench.onMain { bench.host.cleaner.awaitIdle() }
        assertArrayEquals(shared, made.readBytes())
    }

    private fun failed(failure: MainFailure, reason: String) = MainScreenMessage.OperationFailed(failure, reason)

    private class Failing(private val error: Throwable) : ByteArrayOutputStream() {
        override fun write(source: ByteArray, offset: Int, length: Int) = throw error
    }

    private class Slow(private val writing: CountDownLatch, private val gate: CountDownLatch) : ByteArrayOutputStream() {
        override fun write(source: ByteArray, offset: Int, length: Int) {
            writing.countDown()
            gate.await()
        }
    }
}
