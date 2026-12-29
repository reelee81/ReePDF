package hu.reelee81.reepdf.operations

import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfResources
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PdfCropRect
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.core.ScaleMode
import hu.reelee81.reepdf.core.WorkFileBackup
import hu.reelee81.reepdf.pdf.PdfIo
import hu.reelee81.reepdf.pdf.PdfNupBuilder
import hu.reelee81.reepdf.pdf.PdfSourceParts
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainSignRequest
import hu.reelee81.reepdf.viewer.MainStarter
import hu.reelee81.reepdf.viewer.MainWindowSaved
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InterruptedTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val files by lazy {
        mapOf(
            "one" to FakeFile("one.pdf", "application/pdf", pdf(temp.newFile(), 200, 210, 220).readBytes()),
            "two" to FakeFile("two.pdf", "application/pdf", pdf(temp.newFile(), 300, 310).readBytes())
        )
    }

    @Test
    fun theScreenComesBackWithThePagesItBelongsToWhereverTheAppDied() {
        for (change in Change.entries) {
            val bench = turned()
            val before = seen(bench)
            val old = content(bench.root)
            val gate = halfDone(bench, change)
            bench.hide()
            val saved = checkNotNull(bench.kept)
            val half = copied(bench)
            gate.countDown()
            bench.await("$change does not end") { bench.host.runner.state.value is PdfOperationState.Done }
            val done = copied(bench)
            bench.show()
            bench.free()
            val after = seen(bench)
            bench.close()
            assertEquals("$change", if (change == Change.EDIT) 1 else 0, after.drawings.sum() - before.drawings.sum())

            assertEquals("$change", change.rewrites, source(content(half)) != source(old))
            revived(bench, half, saved).use { next ->
                next.free()
                assertEquals("$change", emptyList<MainScreenMessage>(), next.told)
                assertEquals("$change, died during it", if (change.isRepeated) after else before, seen(next))
                assertEquals("$change", emptyList<String>(), next.cache().filter { it.startsWith("edited_") })
                assertTrue("$change", change.isRepeated || old == content(bench.root))
                next.import("two")
                assertEquals("$change", listOf(200, 210, 220, 300, 310), next.sources())
                assertEquals("$change", listOf(1, 0, 0, 0, 0), next.screen.list.rotation.toList())
            }
            revived(bench, done, saved).use { next ->
                next.free()
                assertEquals("$change, died after it", after, seen(next))
            }
        }
    }

    @Test
    fun anEditThatChangedNothingIsDoneAndIsNotAppliedAgain() {
        val bench = turned()
        val before = seen(bench)
        val edited = bench.folder.nup.copyTo(bench.folder.newEdited())
        val gate = CountDownLatch(1)
        bench.host.cleaner.afterEarlier { gate.await() }
        bench.onMain { bench.operations.editedInViewer(edited.absolutePath) }
        bench.hide()
        gate.countDown()
        bench.await("the edit does not end") { bench.host.runner.state.value is PdfOperationState.Done }
        bench.close()

        Bench(bench.root, files, saved = bench.kept).use { next ->
            next.free()
            assertEquals(emptyList<MainScreenMessage>(), next.told)
            assertEquals(before, seen(next))
        }
    }

    @Test
    fun aCancelledLayoutBringsBackTheOldFieldsAlsoWhenTheAppDiesBeforeItHasStopped() {
        for (change in listOf(Change.LAYOUT, Change.PROFILE)) {
            val bench = turned()
            val before = seen(bench)
            val gate = halfDone(bench, change)
            bench.onMain { bench.screen.operations.cancelPressed() }
            bench.hide()
            val half = copied(bench)
            gate.countDown()
            bench.await("$change does not stop") { bench.host.runner.state.value is PdfOperationState.Cancelled }
            bench.close()

            Bench(half, files, saved = bench.kept).use { next ->
                next.free()
                assertEquals("$change", before, seen(next))
            }
        }
    }

    @Test
    fun anAppThatDiedInTheMiddleOfItsFirstImportStartsEmpty() {
        val bench = fitted()
        val gate = halfDone(bench, Change.IMPORT)
        bench.hide()
        val dead = copied(bench)
        gate.countDown()
        bench.await("the import does not end") { !bench.host.runner.state.value.isBusy }
        bench.close()

        assertEquals(listOf("source_temp/0001.pdf"), source(content(dead)).keys.toList())
        assertEmptyAndUsable(Bench(dead, files, saved = bench.kept))
    }

    @Test
    fun anAppThatDiedBeforeItsSweptOperationHasStoppedStartsEmpty() {
        val swept: List<(Bench) -> CountDownLatch> = listOf({ halfDone(it, Change.DELETE) }, { halfDone(it, Change.EDIT) }, ::sharing)
        for ((index, start) in swept.withIndex()) {
            val bench = turned()
            val gate = start(bench)
            bench.hide()
            bench.leave(newest = true)
            val second = Bench(bench.root, files, earlier = bench)
            second.hide()
            second.await("the old pages are not forgotten") { File(bench.root, "cache/${WorkFileBackup.UNFINISHED_NAME}").run { exists() && length() == 0L } }
            val dead = copied(bench)
            gate.countDown()
            bench.await("operation $index is not cancelled") { bench.host.runner.state.value is PdfOperationState.Cancelled }
            runBlocking { bench.host.cleaner.awaitIdle() }
            assertEquals("$index", emptySet<String>(), bench.cache())
            second.close()
            bench.close()

            assertEmptyAndUsable(Bench(dead, files, saved = second.kept))
        }
    }

    private fun sharing(bench: Bench): CountDownLatch {
        val reached = CountDownLatch(1)
        val gate = CountDownLatch(1)
        bench.onMain {
            bench.screen.operations.start(PdfOperationKind.SEND, MainStarter.USER) { start ->
                bench.host.run(start.kind, start.message, onCancelled = {}) {
                    withContext(Dispatchers.IO) {
                        reached.countDown()
                        gate.await()
                    }
                    null
                }
            }
        }
        assertTrue(reached.await(20, TimeUnit.SECONDS))
        return gate
    }

    @Test
    fun theScreenIsEmptyAndUsableWhenTheSystemDeletesTheWholeFolderDuringAnOperation() {
        for (change in Change.entries) for (dies in listOf(true, false)) {
            val bench = turned()
            val gate = halfDone(bench, change)
            if (dies) bench.hide()
            assertTrue(File(bench.root, "cache").deleteRecursively())
            val saved = bench.kept
            gate.countDown()
            bench.await("$change does not end") { !bench.host.runner.state.value.isBusy }
            if (dies) {
                bench.close()
                File(bench.root, "cache").deleteRecursively()
                val lost = Bench(bench.root, files, saved = saved?.withPlace())
                assertEquals("$change", listOf(MainScreenMessage.WorkspaceCleared), lost.told)
                assertEmptyAndUsable(lost, "$change")
            } else {
                bench.free()
                bench.onMain { bench.screen.startup.checkWorkspace() }
                bench.await("$change: the lost pages are not noticed") { bench.screen.list.count == 0 }
                assertEmptyAndUsable(bench, "$change")
            }
        }
    }

    private fun MainWindowSaved.withPlace(): MainWindowSaved = MainWindowSaved(
        main.run {
            MainScreenSaved(
                MainScreenSaved.Spot(0, 0, 0), selection, built, savePath, saveName, placer, crop, viewerResult, fields, away, awaySeen, defaultPosition, operation
            )
        },
        own, waiting
    )

    private fun assertEmptyAndUsable(next: Bench, name: String = "") = next.use {
        next.free()
        assertEquals(name, emptySet<String>(), next.cache())
        assertEquals(name, listOf(false, false), listOf(next.operations.hasWorkFile, next.operations.hasSourceParts))
        assertEquals(name, 0, next.screen.list.count)
        next.import("two")
        assertEquals(name, listOf(300, 310), next.sources())
        assertEquals(name, listOf(0, 0), next.screen.list.rotation.toList())
        assertEquals(name, (1 + next.screen.list.per) / next.screen.list.per, next.screen.list.count)
    }

    private fun fitted(): Bench = Bench(temp.newFolder(), files).also { bench -> bench.onMain { bench.screen.fields.onScale(ScaleMode.FIT) } }

    private fun turned(): Bench = fitted().also { bench ->
        bench.import("one")
        bench.onMain { bench.screen.operations.rotate(0) }
        bench.free()
        bench.onMain { bench.screen.list.toggle(1) }
    }

    private fun seen(bench: Bench): Seen {
        val list = bench.screen.list
        return Seen(
            drawings(bench), bench.sources().zip(list.rotation.toList()), list.count, list.selectedSlots().map(list::group), list.positions.toList(), list.crops.keys, list.built,
            list.defaultPosition, bench.screen.fields.layout()
        )
    }

    private fun halfDone(bench: Bench, change: Change): CountDownLatch {
        val edited = if (change == Change.EDIT) edited(bench) else null
        val reached = CountDownLatch(1)
        val gate = CountDownLatch(1)
        bench.timed = {
            if (Throwable().stackTrace.any { it.className == PdfNupBuilder::class.java.name }) {
                reached.countDown()
                gate.await()
            }
        }
        bench.onMain {
            val operations = bench.screen.operations
            val list = bench.screen.list
            val fields = bench.screen.fields
            when (change) {
                Change.IMPORT -> bench.operations.fileChosen(if (list.count == 0) "one" else "two")
                Change.EMPTY_PAGE -> operations.emptyPage()
                Change.REORDER -> {
                    operations.dragStarted()
                    list.dragMoved(1, 2)
                    operations.dropped(list.dragEnded())
                }
                Change.DELETE -> operations.delete(0)
                Change.DELETE_SELECTED -> operations.deleteSelected()
                Change.SIGN ->
                    bench.operations.sign(MainSignRequest("/none.png", 30, 10, 20f, 20f, 0, scanEffect = false, grayscale = false, MainStarter.USER))
                Change.EDIT -> bench.operations.editedInViewer(checkNotNull(edited).absolutePath)
                Change.ROTATE -> operations.rotate(1)
                Change.POSITION -> operations.position(listOf(0, 1, 2), 3, fromMainWindow = true)
                Change.CROP -> operations.crop(0, PdfCropRect(0.1f, 0.1f, 0.9f, 0.9f), allPages = false)
                Change.LAYOUT -> {
                    fields.restore("2", "1", "0", landscape = false, frame = false, scale = ScaleMode.FIT)
                    fields.onFrame(true)
                }
                Change.PROFILE -> {
                    fields.restore("1", "2", "3", landscape = true, frame = true, scale = ScaleMode.FIT)
                    operations.rebuild(7, MainStarter.FIELDS)
                }
            }
        }
        assertTrue("$change does not get to the layout", reached.await(20, TimeUnit.SECONDS))
        return gate
    }

    private fun edited(bench: Bench): File = bench.folder.newEdited().also { file ->
        PdfDocument(PdfReader(bench.folder.nup), PdfWriter(file)).use { pdf ->
            PdfCanvas(pdf.firstPage.newContentStreamAfter(), pdf.firstPage.resources, pdf).rectangle(200.0, 400.0, 30.0, 30.0).fill().release()
        }
    }

    private fun revived(bench: Bench, dead: File, saved: MainWindowSaved): Bench {
        File(bench.root, "cache").deleteRecursively()
        File(dead, "cache").copyRecursively(File(bench.root, "cache"))
        return Bench(bench.root, files, saved = saved)
    }

    private fun copied(bench: Bench): File = temp.newFolder().also { File(bench.root, "cache").copyRecursively(File(it, "cache")) }

    private fun content(root: File): Map<String, List<Byte>> =
        File(root, "cache").walk().filter { it.isFile }.sorted().associate { it.relativeTo(File(root, "cache")).path to it.readBytes().toList() }

    private fun source(content: Map<String, List<Byte>>): Map<String, List<Byte>> = content.filterKeys { it.startsWith("source_temp/") }

    private fun drawings(bench: Bench): List<Int> {
        val source = PdfSourceParts.open(bench.folder.source)
        return (0 until source.total).map { page ->
            val (file, number) = source.locate(page).let { it.file to it.page + 1 }
            PdfIo.document(file.absolutePath).use { pdf -> drawings(pdf.getPage(number).resources, pdf.getPage(number).contentBytes) }
        }
    }

    private fun drawings(resources: PdfResources, content: ByteArray): Int {
        val forms = resources.getResource(PdfName.XObject)?.values().orEmpty().filterIsInstance<PdfStream>()
        return DRAWING.findAll(String(content, Charsets.ISO_8859_1)).count() +
            forms.sumOf { form -> drawings(PdfResources(form.getAsDictionary(PdfName.Resources) ?: PdfDictionary()), form.bytes) }
    }

    private data class Seen(
        val drawings: List<Int>,
        val pages: List<Pair<Int, Int>>,
        val count: Int,
        val ticked: List<Int>,
        val positions: List<Int>,
        val cropped: Set<Int>,
        val built: NupConfig?,
        val defaultPosition: Int,
        val fields: NupConfig
    )

    private enum class Change(val rewrites: Boolean = false, val isRepeated: Boolean = false) {
        IMPORT(rewrites = true),
        EMPTY_PAGE(rewrites = true),
        REORDER(rewrites = true),
        DELETE(rewrites = true),
        DELETE_SELECTED(rewrites = true),
        SIGN(rewrites = true),
        EDIT(rewrites = true, isRepeated = true),
        ROTATE,
        POSITION,
        CROP,
        LAYOUT(isRepeated = true),
        PROFILE(isRepeated = true)
    }

    private companion object {
        val DRAWING = Regex("""\b200 400 30 30 re\b""")
    }
}
