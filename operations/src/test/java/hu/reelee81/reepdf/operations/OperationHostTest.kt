package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.PdfOperationKeepAlive
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationRequest
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.pdf.PdfLayoutChangeOperation
import hu.reelee81.reepdf.pdf.ProgressTracker
import java.io.File
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OperationHostTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val alive = mutableListOf<String>()
    private val warnings = mutableListOf<String>()
    private val keepAlive = object : PdfOperationKeepAlive {
        override fun begin(request: PdfOperationRequest) {
            alive += "begin ${request.kind}"
        }

        override fun end() {
            alive += "end"
        }
    }
    private val root by lazy { File(temp.root, "cache") }
    private val folder by lazy { WorkFolder(root) }
    private val host by lazy { OperationHost(folder, main, keepAlive, System::currentTimeMillis) { source, message, _ -> warnings += "$source: $message" } }

    @After
    fun tearDown() = main.close()

    @Test
    fun theProgressIsReadByTheClockThatStartedIt() {
        var clock = 40_000L
        val timed = OperationHost(folder, main, keepAlive, { clock }) { _, _, _ -> }
        val operations = ScreenOperations(timed, FakePlatform(emptyMap()), root, {}, Bench.withoutMuPdf()) { throw UnsupportedOperationException() }
        operations.resetProgress()
        val stage = operations.progressTracker.stage(10)
        stage.advance(4)
        clock = 47_000L
        val reading = operations.readProgress()
        assertEquals(listOf(47_000L, 40_000L), listOf(reading.now, reading.startedAt))
        assertEquals(40, reading.percent())
        stage.idle()
        clock = 51_999L
        assertEquals(40, operations.readProgress().percent())
        clock = 52_000L
        assertNull(operations.readProgress().percent())
    }

    @Test
    fun aClearForgetsTheWorkspaceAtOnceAndKeepsOnlyWhatIsComingIn() = test {
        fill()
        val incoming = folder.newIncoming().apply { writeText("incoming") }
        host.workspace.confirm(host.workspace.mark(), host.workspaceFiles())
        assertEquals(listOf(true, true), facts())
        val gate = CompletableDeferred<Boolean>()

        host.clearAll { gate.await() }
        assertEquals(listOf(false, false), facts())
        assertTrue(folder.nup.exists())

        gate.complete(true)
        host.cleaner.awaitIdle()
        assertEquals(setOf(incoming.name), names())
    }

    @Test
    fun anOperationOfALaterProcessIsNeverTakenForAnEarlierOne() = test {
        val ids = List(2) {
            delay(2.milliseconds)
            val started = OperationHost(folder, main, keepAlive, System::currentTimeMillis) { _, _, _ -> }
            checkNotNull(started.run(PdfOperationKind.LAYOUT, "Building", onCancelled = {}) { null }).also { id ->
                started.runner.state.first { it is PdfOperationState.Done }
                assertEquals(id, folder.files.operation)
            }
        }
        assertEquals(2, ids.toSet().size)
    }

    @Test
    fun whatAnInterruptedOperationLeftIsPutRightBeforeAnythingElse() = test {
        fun interrupted() {
            root.deleteRecursively()
            folder.create()
            folder.source.mkdirs()
            File(folder.source, "0001.pdf").writeText("old part")
            folder.nup.writeText("old layout")
            folder.backup.backup()
            File(folder.source, "0001.pdf").writeText("new part")
        }
        fun started() = OperationHost(WorkFolder(root), main, keepAlive, System::currentTimeMillis) { _, _, _ -> }

        interrupted()
        started().awaitRecovery()
        assertEquals(listOf("old part", "old layout"), listOf(File(folder.source, "0001.pdf"), folder.nup).map { it.readText() })
        assertEquals(setOf("source_temp", "nup_temp.pdf"), names())

        interrupted()
        val cleared = started()
        cleared.clearAll()
        cleared.cleaner.awaitIdle()
        assertEquals(emptySet<String>(), names())
    }

    @Test
    fun anAbandonedWorkspaceIsForgottenUntilItsLastFileHasGone() = test {
        val seen = mutableListOf<Set<String>>()
        val watched = WorkFolder(root) {
            seen += names()
            root.apply { mkdirs() }
        }
        fill()
        val host = OperationHost(watched, main, keepAlive, System::currentTimeMillis) { _, _, _ -> }
        host.clearAll {
            seen += names()
            true
        }
        host.cleaner.awaitIdle()

        assertTrue(seen.toString(), "unfinished.txt" in seen.first() && "nup_temp.pdf" in seen.first())
        assertEquals(emptySet<String>(), seen.last().intersect(setOf("unfinished.txt", "nup_temp.pdf", "source_temp", "page_arrays.bin")))
        assertEquals(2, seen.size)
        assertEquals(emptySet<String>(), names())
    }

    @Test
    fun anExitEmptiesTheWholeCacheNotOnlyTheWorkFolder() = test {
        val cache = temp.newFolder()
        val inside = WorkFolder(File(cache, "work"), cache = { cache })
        val incoming = inside.newIncoming().apply { writeText("incoming") }
        for (path in listOf("work/nup_temp.pdf", "oat_primary/arm64/base.art", "source_temp/0001.pdf", "nup_temp.pdf")) {
            File(cache, path).apply { parentFile?.mkdirs() }.writeText("left")
        }
        val host = OperationHost(inside, main, keepAlive, System::currentTimeMillis) { _, _, _ -> }

        host.clearAll()
        host.cleaner.awaitIdle()
        assertEquals(listOf("work/${incoming.name}"), cache.walk().filter { it.isFile }.map { it.relativeTo(cache).path }.toList())

        inside.releaseIncoming(incoming)
        host.clearAll()
        host.cleaner.awaitIdle()
        assertEquals(listOf("work"), cache.walk().drop(1).map { it.name }.toList())
    }

    @Test
    fun aWorkspaceWithoutPagesKeepsTheFileThatWasShared() = test {
        fill()
        val incoming = folder.newIncoming().apply { writeText("incoming") }
        host.workspace.confirm(host.workspace.mark(), host.workspaceFiles())

        host.clearWorkspace()
        host.cleaner.awaitIdle()

        assertEquals(listOf(false, false), facts())
        assertEquals(setOf("output", incoming.name), names())
        assertEquals(listOf("Label.pdf"), folder.output.list().orEmpty().toList())
    }

    @Test
    fun theLeftoversGoWithoutTheFileThatWasShared() = test {
        fill()

        host.cleanUpLeftovers()
        host.cleaner.awaitIdle()

        assertEquals(setOf("source_temp", "nup_temp.pdf", "page_arrays.bin", "page_arrays.bin.part", "output"), names())
        assertEquals(listOf("Label.pdf"), folder.output.list().orEmpty().toList())
    }

    @Test
    fun aPrintedFileIsRemovedWhenThePrintingEndsUnlessThereIsANewerOutput() = test {
        fill()
        host.outputStarted()
        val first = host.outputRemoval()
        host.outputStarted()
        val second = host.outputRemoval()

        first()
        host.cleaner.awaitIdle()
        assertTrue(folder.output.exists())

        second()
        host.cleaner.awaitIdle()
        assertEquals(setOf("source_temp", "nup_temp.pdf", "page_arrays.bin", "page_arrays.bin.part", "edited_1.pdf") + WorkFolder.CANCEL_COPIES, names())
    }

    @Test
    fun aWarningGoesToTheLogOfItsSource() {
        host.warning("Bounds")("not found", IllegalStateException())

        assertEquals(listOf("Bounds: not found"), warnings)
    }

    @Test
    fun aCleanUpOfTheOutputLeavesTheWorkspaceAndWhatIsComingIn() = test {
        fill()
        val incoming = folder.newIncoming().apply { writeText("incoming") }

        host.cleanUpOutput()
        host.cleaner.awaitIdle()

        assertEquals(setOf("source_temp", "nup_temp.pdf", "page_arrays.bin", "page_arrays.bin.part", incoming.name), names())
    }

    @Test
    fun aCleanUpOfTheOutputDoesNothingWhileAnOperationRuns() = test {
        fill()
        val before = names()
        val gate = CompletableDeferred<Unit>()
        host.run(PdfOperationKind.SEND, "Sending", onCancelled = {}) {
            gate.await()
            null
        }

        host.cleanUpOutput()
        host.cleanUpLeftovers()
        host.cleaner.awaitIdle()
        assertEquals(before, names())

        gate.complete(Unit)
        end()
        host.cleanUpOutput()
        host.cleaner.awaitIdle()
        assertFalse(folder.output.exists())
    }

    @Test
    fun onlyTheCopiesForACancelAreDropped() = test {
        fill()

        host.dropCancelCopies()
        host.cleaner.awaitIdle()

        assertEquals(setOf("source_temp", "nup_temp.pdf", "page_arrays.bin", "page_arrays.bin.part", "output", "edited_1.pdf"), names())
    }

    @Test
    fun anOperationStartsAfterTheCleanUpsBeforeItAndFindsItsFolder() = test {
        fill()
        val gate = CompletableDeferred<Boolean>()
        host.clearAll { gate.await() }
        host.cleaner.afterEarlier { root.deleteRecursively() }
        val found = CompletableDeferred<Set<String>>()

        host.run(PdfOperationKind.IMPORT, "Opening", onCancelled = {}) {
            found.complete(if (root.isDirectory) names() else setOf("no folder"))
            null
        }
        assertFalse(found.isCompleted)
        gate.complete(true)

        assertEquals(emptySet<String>(), found.await())
        end()
        assertEquals(listOf("begin IMPORT", "end"), alive)
    }

    @Test
    fun theWorkspaceIsKnownFromTheResultOrElseFromTheDisk() = test {
        fill()
        assertRun(listOf(true, true)) { changed(cleared = false) }
        assertRun(listOf(false, false)) { changed(cleared = true) }
        assertRun(listOf(true, true)) { null }
        folder.source.deleteRecursively()
        assertRun(listOf(true, false)) { throw IllegalStateException("broken") }
        folder.nup.delete()
        assertRun(listOf(false, false)) { null }
    }

    @Test
    fun aCancelledOperationReadsTheWorkspaceAfterItsRestore() = test {
        folder.create()
        val started = CompletableDeferred<Unit>()
        val id = checkNotNull(
            host.run(PdfOperationKind.ROTATION, "Rotating", onCancelled = { fill() }) {
                started.complete(Unit)
                CompletableDeferred<PdfOperationResult?>().await()
            }
        )
        started.await()
        assertEquals(listOf(false, false), facts())

        host.runner.cancel(id)
        end()

        assertEquals(listOf(true, true), facts())
    }

    @Test
    fun anOutputLeavesTheFactsAboutTheWorkspaceAlone() = test {
        fill()
        host.workspace.confirm(host.workspace.mark(), host.workspaceFiles())
        val mark = host.workspace.mark()

        for (kind in listOf(PdfOperationKind.OPEN, PdfOperationKind.PRINT, PdfOperationKind.SEND, PdfOperationKind.SAVE_EXPORT, PdfOperationKind.SAVE_WRITE)) {
            host.run(kind, "Output", onCancelled = {}) { null }
            end()
            assertTrue("$kind", host.workspace.isCurrent(mark))
        }

        assertEquals(listOf(true, true), facts())
        host.run(PdfOperationKind.ROTATION, "Rotating", onCancelled = {}) { null }
        end()
        assertFalse(host.workspace.isCurrent(mark))
    }

    @Test
    fun anOperationRefusedByARunningOneTouchesNothing() = test {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        host.run(PdfOperationKind.ROTATION, "Rotating", onCancelled = {}) {
            started.complete(Unit)
            gate.await()
            null
        }
        started.await()
        val mark = host.workspace.mark()

        assertNull(host.run(PdfOperationKind.CROP, "Cropping", onCancelled = {}) { throw IllegalStateException("must not run") })

        assertTrue(host.workspace.isCurrent(mark))
        gate.complete(Unit)
        end()
    }

    private suspend fun assertRun(expected: List<Boolean>, work: suspend () -> PdfOperationResult?) {
        host.run(PdfOperationKind.LAYOUT, "Building", onCancelled = {}) { work() }
        end()
        assertEquals(expected, facts())
    }

    private suspend fun end() {
        val ended = host.runner.state.first { it !is PdfOperationState.Idle && !it.isBusy }
        host.runner.acknowledge(checkNotNull(ended.request).id)
    }

    private fun changed(cleared: Boolean) = PdfLayoutChangeOperation.Result(
        emptyMap(), IntArray(0), IntArray(0), 5, null, emptyList(), ProgressTracker { 0L }.snapshot(), null, cleared = cleared
    )

    private fun fill() {
        folder.create()
        folder.source.mkdirs()
        File(folder.source, "0001.pdf").writeText("part")
        folder.output.mkdirs()
        File(folder.output, "Label.pdf").writeText("output")
        for (name in listOf("nup_temp.pdf", "page_arrays.bin", "page_arrays.bin.part", "edited_1.pdf") + WorkFolder.CANCEL_COPIES) File(root, name).writeText(name)
    }

    private fun names(): Set<String> = root.list().orEmpty().toSet()

    private fun facts(): List<Boolean> = listOf(host.workspace.nup, host.workspace.parts)

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(20.seconds) { block() } }
}
