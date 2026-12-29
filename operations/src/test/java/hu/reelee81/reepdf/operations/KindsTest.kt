package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.PdfCropRect
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.viewer.MainOwnViewer
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainSignRequest
import hu.reelee81.reepdf.viewer.MainStarter
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KindsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val bench by lazy {
        val content = pdf(temp.newFile(), 200, 210, 220).readBytes()
        Bench(temp.root, mapOf("one" to FakeFile("one.pdf", "application/pdf", content), "target" to FakeFile("Saved.pdf")))
    }
    private val list by lazy { bench.screen.list }

    @After
    fun tearDown() = bench.close()

    @Test
    fun everyKindOfOperationRunsToItsEndAndLeavesTheScreenFree() {
        val seen = mutableListOf<PdfOperationKind>()
        fun run(kind: PdfOperationKind, start: suspend () -> Unit) {
            bench.onMain(start)
            bench.await("$kind did not start") { bench.kinds.size > seen.size }
            bench.free()
            seen += kind
            assertEquals(seen, bench.kinds)
            assertEquals(emptyList<MainScreenMessage>(), bench.told - MainScreenMessage.PdfSaved)
        }
        val operations = bench.screen.operations

        run(PdfOperationKind.IMPORT) { bench.operations.fileChosen("one") }
        assertEquals(3, list.count)
        run(PdfOperationKind.ROTATION) { operations.rotate(0) }
        assertEquals(listOf(1, 0, 0), list.rotation.toList())
        run(PdfOperationKind.POSITION) { operations.position(listOf(1), 3, fromMainWindow = false) }
        assertEquals(3, list.positions[1])
        run(PdfOperationKind.CROP) { operations.crop(2, PdfCropRect(0.1f, 0.1f, 0.9f, 0.9f), allPages = false) }
        assertEquals(setOf(2), list.crops.keys)
        run(PdfOperationKind.EMPTY_PAGE) { operations.emptyPage() }
        assertEquals(4, list.count)
        run(PdfOperationKind.REORDER) { operations.reorder(listOf(3, 0, 1, 2)) }
        assertEquals(listOf(200, 210, 220), bench.sources().drop(1))
        run(PdfOperationKind.DELETE_GROUP) { operations.delete(0) }
        assertEquals(listOf(200, 210, 220), bench.sources())
        run(PdfOperationKind.LAYOUT) { bench.screen.fields.onLandscape(true) }
        assertTrue(checkNotNull(list.built).isLandscape)
        run(PdfOperationKind.SIGN) {
            list.toggle(0)
            bench.operations.sign(MainSignRequest("/none.png", 30, 10, 20f, 20f, 0, scanEffect = false, grayscale = false, MainStarter.USER))
        }
        run(PdfOperationKind.VIEWER_EDIT) {
            val edited = bench.folder.newEdited()
            bench.folder.nup.copyTo(edited)
            bench.operations.editedInViewer(edited.absolutePath)
        }
        run(PdfOperationKind.DELETE_SELECTED) {
            list.toggle(1)
            operations.deleteSelected()
        }
        assertEquals(2, list.count)
        run(PdfOperationKind.PRINT) { bench.operations.print() }
        run(PdfOperationKind.SEND) { bench.operations.share() }
        run(PdfOperationKind.SAVE_EXPORT) { bench.operations.save() }
        run(PdfOperationKind.SAVE_WRITE) { bench.operations.saveTargetChosen("target") }
        bench.onMain { bench.operations.open(1) }
        bench.await("the viewer did not open") { bench.screen.own.shown is MainOwnViewer }
        val viewer = bench.screen.own.shown as MainOwnViewer
        assertEquals(listOf(bench.folder.nup.absolutePath, "Label_1_.pdf"), listOf(viewer.path, viewer.state.title))
        assertEquals(1, viewer.state.currentPage)

        assertEquals(PdfOperationKind.entries.toSet(), bench.kinds.toSet())
    }

    @Test
    fun aCancelledChangePutsTheFilesAndTheListBack() {
        bench.import("one")
        val before = bench.folder.nup.readBytes()
        bench.onMain {
            bench.screen.operations.rotate(0)
            bench.screen.operations.cancelPressed()
        }
        bench.free()

        assertEquals(listOf(0, 0, 0), list.rotation.toList())
        assertTrue(before.contentEquals(bench.folder.nup.readBytes()))
        assertEquals(setOf("nup_temp.pdf", "source_temp", "page_arrays.bin"), bench.cache())
        assertEquals(listOf(true, true), listOf(bench.operations.hasWorkFile, bench.operations.hasSourceParts))
    }

    @Test
    fun aRecreatedScreenFindsItsPagesAndTheirChanges() {
        bench.import("one")
        bench.onMain { bench.screen.operations.rotate(1) }
        bench.free()

        val read = bench.onMain { bench.operations.readSavedPages() }
        assertEquals(listOf(0, 1, 0), checkNotNull(read).arrays.rotation.toList())
        Bench(temp.root).use { restarted ->
            assertEquals(listOf(false, false), listOf(restarted.operations.hasWorkFile, restarted.operations.hasSourceParts))
            assertEquals(listOf(0, 1, 0), checkNotNull(restarted.onMain { restarted.operations.readSavedPages() }).arrays.rotation.toList())
            assertEquals(listOf(true, true), listOf(restarted.operations.hasWorkFile, restarted.operations.hasSourceParts))
        }
        val workspace = bench.onMain { bench.operations.readWorkspace() }
        assertEquals(listOf(true, true, true), listOf(workspace.nup, workspace.parts, workspace.current))
        bench.folder.nup.delete()
        assertEquals(false, bench.onMain { bench.operations.readWorkspace() }.nup)
        assertFalse(bench.onMain { bench.operations.readArrays() }.workspaceLeft)
    }

    @Test
    fun aWorkspaceThatDisappearedIsNoticedAndLeavesAnEmptyList() {
        bench.import("one")
        File(temp.root, "cache").deleteRecursively()

        bench.onMain { bench.screen.startup.checkWorkspace() }
        bench.await("the missing workspace is not told") { bench.told.isNotEmpty() }

        assertEquals(listOf(MainScreenMessage.WorkspaceCleared), bench.told)
        assertEquals(0, list.count)
    }
}
