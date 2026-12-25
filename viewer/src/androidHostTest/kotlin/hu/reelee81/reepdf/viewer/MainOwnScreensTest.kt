package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.snapshots.Snapshot
import hu.reelee81.reepdf.core.CropperStart
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfCrops
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import hu.reelee81.reepdf.core.SharedFiles
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainOwnScreensTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val startupShell = FakeStartup(calls)
    private val signatureShell = FakeSignatureShell(calls)
    private val ownShell = FakeOwnShell(calls)
    private val listShell = FakeListShell(calls)
    private val renderer = FakeRenderer(calls)
    private val settings = MemorySettings()
    private val state = brain()
    private val own = state.own
    private val operations = state.operations
    private val fields = state.fields
    private val list = state.list

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun underAnOwnScreenNothingElseOpensStartsOrChanges() {
        started()
        val viewer = openedViewer()
        assertTrue(state.isHeld)
        assertTrue(operations.busy().away)

        operations.rotate(0)
        own.openCropper(1)
        own.openPlacer(PLACER)
        state.menu.open()
        state.signatures.open()
        fields.onFrame(!fields.frame)
        list.toggle(0)
        state.fingerDown()
        elapse(2_000)

        assertSame(viewer, own.shown)
        assertTrue(work.started.isEmpty())
        assertTrue(state.dialogs.shown.isEmpty())
        assertEquals(0, list.selectedCount)
        assertFalse(fields.frame)
        state.back()
        assertFalse(state.isHeld)
        operations.rotate(0)
        assertStarted(PdfOperationKind.ROTATION)
    }

    @Test
    fun theCropperOpensOnlyOnAFreeScreen() {
        started()
        operations.rotate(0)
        own.openCropper(1)
        assertFalse(own.isOpen)
        endOperation()
        state.fingerDown()
        own.openCropper(1)
        assertFalse(own.isOpen)
        state.fingerUp()
        own.openCropper(1)
        assertTrue(own.isOpen)
    }

    @Test
    fun everyOpeningAndClosingCountsAsASwitch() {
        started()
        assertEquals(0, own.switches)
        openedViewer()
        assertEquals(1, own.switches)
        own.openCropper(1)
        assertEquals(1, own.switches)
        state.back()
        assertEquals(2, own.switches)
    }

    @Test
    fun aPagePreparedInTheBackgroundIsOpenAtTheReturn() {
        started()
        state.paused()
        state.stopped()

        own.openViewer(VIEWER)

        assertTrue(own.shown is MainOwnViewer)
        assertTrue(state.isStopped)
        state.started()
        state.resumed()
        assertTrue(state.isStopped)
        assertFalse(state.isStarted)
        viewer().onCancelWait()
        assertFalse(state.isStopped)
        assertTrue(state.isStarted)
    }

    @Test
    fun theMainScreenFallsAsleepAsWhenItsWindowStopsAndWakesAsWhenItStarts() {
        started()
        listShell.shown = 0..1
        renderer.draw(state.thumbnails.key(0))
        calls.clear()

        openedViewer()
        assertEquals(1, calls.count { it == "render closeDocuments" })
        state.thumbnails.requestShown()
        assertTrue(calls.none { it.startsWith("render request") })
        state.paused()
        state.stopped()
        state.started()
        state.resumed()
        state.thumbnails.requestShown()
        assertTrue(calls.none { it.startsWith("render request") })
        assertEquals(1, calls.count { it == "render closeDocuments" })

        state.back()
        assertEquals(listOf(1, 2, 3), calls.filter { it.startsWith("render request") }.map { it.substringAfterLast(' ').toInt() })
    }

    @Test
    fun whatWaitsForTheScreenDoesNotEvenAskUnderAnOwnScreen() {
        started()
        openedViewer()
        var asked = 0
        var went = false
        scope.launch {
            operations.awaitStart {
                asked++
                operations.canStart(MainStarter.RESULT)
            }
            went = true
        }
        elapse(10_000)
        assertEquals(0, asked)

        state.back()
        settle()
        assertTrue(went)
        assertEquals(1, asked)
    }

    @Test
    fun aFieldLeftOpenClosesAndItsNumberIsBuiltAfterTheReturn() {
        started()
        ownShell.leaves = { fields.focused?.let { fields.onFocus(it, focused = false) } }
        fields.onFocus(MainField.ROWS, focused = true)
        fields.enter(MainField.ROWS, "3")

        openedViewer()
        assertNull(fields.focused)
        elapse(2_000)
        assertTrue(work.started.isEmpty())

        state.back()
        elapse(500)
        assertStarted(PdfOperationKind.LAYOUT)
        assertEquals(3, work.started.single().layout.rows)
    }

    @Test
    fun aNumberLeftAtAnOpeningIsBuiltEvenIfTheWindowIsRecreatedUnderTheOwnScreen() {
        started()
        ownShell.leaves = { fields.focused?.let { fields.onFocus(it, focused = false) } }
        fields.onFocus(MainField.ROWS, focused = true)
        fields.enter(MainField.ROWS, "3")
        openedViewer()
        val saved = state.saved(null)
        state.destroyed(finishing = false, newest = true)

        val again = brain()
        again.fields.loadCurrent()
        again.restore(saved)
        again.started()
        again.resumed()
        settle()
        assertTrue(work.started.isEmpty())
        (again.own.shown as MainOwnViewer).onCancelWait()
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload()
        elapse(500)
        assertStarted(PdfOperationKind.LAYOUT)
        assertEquals(3, work.started.single().layout.rows)
    }

    @Test
    fun theFieldsAreStoredWhenAnOwnScreenCoversThem() {
        started()
        fields.enter(MainField.ROWS, "3")

        own.openViewer(VIEWER)

        assertEquals("3", storedRows())
    }

    @Test
    fun aClosingViewerLetsItsFieldAndItsPdfGoBeforeTheMainScreenWakes() {
        started()
        startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
        listShell.shown = 0..0
        openEditedViewer()
        calls.clear()

        state.back()
        settle()

        val steps = listOf("leave fields", "journal discard", "close pdf $EDITED", "window main", "render request", "viewer $EDITED", "launch VIEWER_EDIT")
        assertEquals(steps, steps.sortedBy { step -> calls.indexOfFirst { it.startsWith(step) }.also { assertTrue(step, it >= 0) } })
        endOperation()
        elapse(500)
        assertEquals(1, calls.count { it == "readWorkspace" })
    }

    @Test
    fun aViewerWithoutASavedEditOnlyCleansUp() {
        started()
        openedViewer().state.startEditing()
        state.back()
        state.back()
        settle()

        assertFalse(own.isOpen)
        assertEquals(1, calls.count { it == "cleanupOutput" })
        assertTrue(calls.none { it.startsWith("viewer ") })
    }

    @Test
    fun aSavedEditIsShownFromItsOwnFileWithTheOldJournalAndGoesOnToTheMainScreen() {
        started()
        val viewer = openEditedViewer()

        assertEquals(EDITED, viewer.path)
        assertEquals(
            listOf("journal begin ${VIEWER.path} true", "journal begin $EDITED false"),
            calls.filter { it.startsWith("journal begin") }
        )
        assertEquals(listOf("open pdf ${VIEWER.path}", "close pdf ${VIEWER.path}", "open pdf $EDITED"), calls.filter { " pdf " in it })
        assertFalse(viewer.state.editor.isActive)
        assertEquals(2, viewer.state.currentPage)
        assertFalse("journal discard" in calls)
        state.back()
        assertEquals("viewer $EDITED", calls.last { it.startsWith("viewer ") })
        assertFalse("cleanupOutput" in calls)
    }

    @Test
    fun anUnchangedAFailedOrACancelledSaveLeavesNothingForTheMainScreen() {
        started()
        val viewer = openedViewer()
        draw(viewer)
        val saving = CompletableDeferred<String?>()
        ownShell.saves = { saving.await() }
        viewer.state.saveEdits()
        settle()
        assertEquals(ViewerWait.Reason.SAVING_EDITS, viewer.state.waitReason)
        viewer.state.cancelSave()
        settle()
        assertFalse(viewer.state.isWaiting)

        ownShell.saves = { error("disk full") }
        viewer.state.saveEdits()
        settle()
        assertEquals("disk full", (viewer.state.editMessage as ViewerEditMessage.SaveFailed).text)

        ownShell.saves = { null }
        viewer.state.saveEdits()
        settle()
        assertSame(ViewerEditMessage.NothingToSave, viewer.state.editMessage)
        assertEquals(VIEWER.path, viewer.path)
        state.back()
        assertEquals("cleanupOutput", calls.last { it.startsWith("viewer ") || it == "cleanupOutput" })
    }

    @Test
    fun aWaitingViewerIsLeftOnlyByTheButtonOfItsWaitWindow() {
        started()
        ownShell.opening = CompletableDeferred()
        own.openViewer(VIEWER)
        settle()

        state.back()
        assertTrue(own.isOpen)
        viewer().onCancelWait()

        assertFalse(own.isOpen)
        assertTrue("cleanupOutput" in calls)
    }

    @Test
    fun aSavedEditGoesOnEvenIfItCannotBeShownAgain() {
        started()
        val viewer = openedViewer()
        draw(viewer)
        ownShell.saves = {
            ownShell.openError = "broken"
            EDITED
        }

        viewer.state.saveEdits()
        settle()

        assertFalse(own.isOpen)
        assertEquals(listOf("tell OperationFailed(failure=OPEN, reason=broken)", "viewer $EDITED"), calls.filter { it.startsWith("tell ") || it.startsWith("viewer ") })
    }

    @Test
    fun aPdfOrAPageThatCannotBeOpenedIsToldOnceAndClosesItsScreen() {
        started()
        list.select(2, checked = true)
        ownShell.openError = "broken"
        for (open in listOf({ own.openViewer(VIEWER) }, { own.openCropper(1) }, { own.openPlacer(PLACER) })) {
            calls.clear()
            open()
            assertTrue(own.isOpen)
            settle()

            assertFalse(own.isOpen)
            assertEquals(listOf("tell OperationFailed(failure=OPEN, reason=broken)"), calls.filter { it.startsWith("tell ") })
        }
    }

    @Test
    fun theEditorTakesItsStoredSettingsAndStoresWhatChanges() {
        started()
        ownShell.settings.values = EditorSettings.values(ViewerEditSettings(penWidth = 3))

        val viewer = openedViewer()
        assertEquals(3, viewer.state.editor.settings.penWidth)
        viewer.state.startEditing()
        viewer.state.editor.chooseWidth(1)

        assertEquals(1, EditorSettings.read(ownShell.settings.values.reader()).penWidth)
    }

    @Test
    fun anAcceptedCropGoesOnWithItsFrame() {
        started()
        val cropper = openedCropper()
        assertTrue("open source 1 2" in calls)
        cropper.state.resume(0.1f, 0.2f, 0.6f, 0.8f, all = true, question = false, spot = null)

        cropper.onSave()

        assertFalse(own.isOpen)
        assertStarted(PdfOperationKind.CROP)
        assertEquals(MainChange.Crop(1, PdfCrops.fromDisplay(0.1f, 0.2f, 0.6f, 0.8f, 2), true), work.started.single().change)
        assertTrue(list.cropAllPages)
    }

    @Test
    fun aCropThatIsDroppedKeepsOnlyTheAllPagesSwitch() {
        started()
        val cropper = openedCropper()
        cropper.state.resume(0.1f, 0.2f, 0.6f, 0.8f, all = false, question = false, spot = null)
        cropper.state.toggleAllPages()

        state.back()
        assertTrue(cropper.state.asking)
        cropper.onDiscard()

        assertFalse(own.isOpen)
        assertTrue(work.started.isEmpty())
        assertTrue(list.cropAllPages)
    }

    @Test
    fun nothingIsAcceptedBeforeThePageIsThere() {
        started()
        ownShell.opening = CompletableDeferred()
        own.openCropper(1)
        settle()
        (own.shown as MainOwnCropper).onSave()
        assertTrue(own.isOpen)
        state.back()
        own.openPlacer(PLACER)
        settle()
        (own.shown as MainOwnPlacer).onSave()
        assertTrue(own.isOpen)
        state.back()
        settle()

        assertTrue(work.started.isEmpty())
    }

    @Test
    fun aPlacedSignatureIsSignedAtItsPlace() {
        started()
        list.select(2, checked = true)
        signatureShell.sizes[PLACER.path] = MainImageSize(300, 100)
        val placer = openedPlacer()
        assertTrue("open sheet 2" in calls)
        assertNotNull(placer.state.signature)
        placer.state.resume(33f, 44f, question = false, spot = null)

        placer.onSave()
        settle()

        val signed = signatureShell.signed.single()
        assertEquals(listOf(33f, 44f), listOf(signed.xMm, signed.yMm))
        assertEquals(listOf(1, 1, 0), listOf(signed.dpiIndex, flag(signed.scanEffect), flag(signed.grayscale)))
        assertEquals(PLACER.path, signed.path)
        assertNull(placer.state.signature)
        assertTrue(calls.indexOf("close sheet") in 0 until calls.indexOf("signature released"))
    }

    @Test
    fun aDroppedPlacementReopensTheChooserWithItsSignature() {
        started()
        list.select(2, checked = true)
        signatureShell.files = listOf(MainSignatureFile("/s/sign_other.png", "sign_other.png"), MainSignatureFile(PLACER.path, "sign_label.png"))
        openedPlacer()

        state.back()
        settle()

        val chooser = state.dialogs.shown.single() as MainScreenDialog.SignatureChooser
        assertEquals(PLACER.path, chooser.selectedSignature?.path)
        assertTrue(signatureShell.signed.isEmpty())
    }

    @Test
    fun aSignatureThatCannotBeReadIsToldAndClosesThePlacer() {
        started()
        ownShell.hasSignature = false

        own.openPlacer(PLACER)
        settle()

        assertFalse(own.isOpen)
        assertEquals(listOf("tell SignatureImageInvalid"), calls.filter { it.startsWith("tell ") }.take(1))
    }

    @Test
    fun aSharedFileClosesAnUnchangedScreenAndComesInAfterItsResult() {
        started()
        startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
        openEditedViewer()

        state.works.share("one")
        settle()

        assertFalse(own.isOpen)
        assertStarted(PdfOperationKind.VIEWER_EDIT)
        assertFalse("read one" in calls)
        endOperation()
        elapse(500)
        assertTrue("read one" in calls)
    }

    @Test
    fun aSharedFileWaitsWhileSomethingOnTheOwnScreenIsNotSaved() {
        started()
        val viewer = openedViewer()
        draw(viewer)

        state.works.share("one")
        elapse(2_000)

        assertTrue(own.isOpen)
        assertTrue(viewer.state.waitingFiles.isDue)
        assertFalse("read one" in calls)
        viewer.state.editor.discard()
        state.back()
        elapse(500)
        assertTrue("read one" in calls)
    }

    @Test
    fun aScreenOpenedWhileAFileAlreadyWaitsGivesWayAtOnce() {
        started()
        work.delivers = { own.openViewer(VIEWER) }
        operations.start(PdfOperationKind.OPEN, MainStarter.USER, work::launch)
        state.works.share("one")
        settle()

        endOperation()

        assertTrue("window viewer" in calls)
        assertFalse(own.isOpen)
        elapse(500)
        assertTrue("read one" in calls)
    }

    @Test
    fun theBackButtonIsTheOwnScreensFirst() {
        started()
        val viewer = openedViewer()
        viewer.state.startSearch()

        state.back()
        assertFalse(viewer.state.search.isActive)
        assertTrue(own.isOpen)
        state.back()
        assertFalse(own.isOpen)
        assertTrue(state.dialogs.shown.isEmpty())
        state.back()
        assertEquals(listOf(MainScreenDialog.ExitApp), state.dialogs.shown)
    }

    @Test
    fun theNewScreenTakesNoTouchForAShortTimeInBothDirections() {
        started()
        assertFalse(own.pausesTouch)
        openedViewer()
        assertTrue(own.pausesTouch)
        listShell.advance(MainOwnScreens.TOUCH_PAUSE_MS - 1)
        assertTrue(own.pausesTouch)
        listShell.advance(1)
        assertFalse(own.pausesTouch)

        listShell.advance(1_000)
        state.back()
        assertTrue(own.pausesTouch)
        listShell.advance(200)
        own.openCropper(1)
        listShell.advance(200)
        assertTrue(own.pausesTouch)
        listShell.advance(100)
        assertFalse(own.pausesTouch)
    }

    @Test
    fun aRecreatedWindowShowsTheOwnScreenFirstAndTheMainOneAfterIt() {
        val saved = MainWindowSaved(MAIN_SAVED, viewerSaved(EDITED, edited = true, editing = false), emptyList())
        state.restore(saved)
        state.started()
        state.resumed()
        settle()

        assertFalse(state.isRestored)
        assertEquals(listOf("journal read $EDITED", "journal begin $EDITED false"), calls.filter { it.startsWith("journal ") }.sortedDescending())
        assertTrue(calls.none { it == "reload" || it == "readSavedArrays" || it == "observe" || it.startsWith("notify") })
        calls.clear()

        viewer().onCancelWait()
        settle()
        assertTrue(state.isRestored)
        assertTrue(operations.updateShown)
        assertEquals(1, work.reloads.size)
        assertTrue(calls.none { it.startsWith("viewer ") })
        startupShell.arraysArrive(ARRAYS)
        work.releaseReload()
        settle()
        assertFalse(operations.updateShown)
        assertEquals("viewer $EDITED", calls.last { it.startsWith("viewer ") })
    }

    @Test
    fun theMainPartIsWrittenBackUntouchedUntilTheMainScreenWakes() {
        val line = ViewerMarkPath(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), floatArrayOf(10f, 10f, 50f, 10f))
        val drawn = ViewerEditSession.Action.Add(ViewerMark(0, ViewerMarkKind.PEN, 0, 2f, line))
        ownShell.edits = ViewerEditJournalRead.Found(ViewerEditRestore(listOf(drawn), 1, null, complete = true))
        var saved = MainWindowSaved(MAIN_SAVED, viewerSaved(VIEWER.path, edited = false, editing = true), emptyList())
        repeat(3) { round ->
            val again = brain()
            again.fields.loadCurrent()
            again.restore(saved)
            again.started()
            again.resumed()
            settle()
            again.works.share("file$round")
            settle()
            again.paused()
            saved = again.saved(MainScreenSaved.Spot(0, 0, 0))
            again.stopped()
            again.destroyed(finishing = false, newest = true)

            assertSame(MAIN_SAVED, saved.main)
            val viewer = saved.own as MainOwnSaved.Viewer
            assertEquals(VIEWER.path, viewer.request.path)
            assertEquals((0..round).map { "file$it" }, saved.waiting.map { it.name })
        }
        assertFalse("journal discard" in calls)
        assertNull(settings.values.reader().text("rows"))
    }

    @Test
    fun aRecreatedCropperAndPlacerComeBackAsTheyWereLeft() {
        val cropper = MainOwnSaved.Cropper(
            MainCropperRequest(1, CropperStart(1, 2, floatArrayOf(0f, 0f, 1f, 1f), allPages = false)),
            floatArrayOf(0.1f, 0.2f, 0.6f, 0.8f),
            allPages = true,
            asking = true,
            spot = null
        )
        state.restore(MainWindowSaved(MAIN_SAVED, cropper, emptyList()))
        val cropping = own.shown as MainOwnCropper
        assertEquals(listOf(0.1f, 0.2f, 0.6f, 0.8f), cropping.state.frame.let { listOf(it.left, it.top, it.right, it.bottom) })
        assertTrue(cropping.state.allPages && cropping.state.asking && cropping.state.isModified)
        val back = checkNotNull(state.saved(null).own as? MainOwnSaved.Cropper)
        assertEquals(cropper.frame.toList(), back.frame.toList())
        assertSame(cropper.request, back.request)

        val other = brain()
        other.restore(MainWindowSaved(MAIN_SAVED, MainOwnSaved.Placer(PLACER, 33f, 44f, asking = true, spot = null), emptyList()))
        val placing = other.own.shown as MainOwnPlacer
        assertEquals(listOf(33f, 44f), listOf(placing.state.xMm, placing.state.yMm))
        assertTrue(placing.state.asking)
        val kept = checkNotNull(other.saved(null).own as? MainOwnSaved.Placer)
        assertEquals(listOf(33f, 44f), listOf(kept.xMm, kept.yMm))
        assertSame(PLACER, kept.request)
    }

    @Test
    fun aFileThatWaitedDuringTheRecreationClosesTheUnchangedScreenOrStaysBehindIt() {
        val waiting = listOf(SharedFiles(listOf("one"), "one"))
        state.restore(MainWindowSaved(MAIN_SAVED, viewerSaved(VIEWER.path, edited = false, editing = false), waiting))
        state.started()
        state.resumed()
        settle()
        assertFalse(own.isOpen)
        assertFalse("read one" in calls)
        startupShell.arraysArrive(ARRAYS)
        work.releaseReload()
        elapse(500)
        assertTrue("read one" in calls)
    }

    @Test
    fun aRecreationKeepsTheJournalAndClosesThePdf() {
        started()
        val viewer = openedViewer()
        draw(viewer)
        calls.clear()

        state.destroyed(finishing = false, newest = true)

        assertTrue("close pdf ${VIEWER.path}" in calls)
        assertTrue(calls.none { it.startsWith("journal ") || it.startsWith("viewer ") || it == "cleanupOutput" })
        assertNull(viewer.state.editor.journal)
    }

    @Test
    fun aSignatureStoredAsTheViewerClosesIsStillWritten() {
        started()
        val viewer = openedViewer()
        val signatures = viewer.state.editor.signatures
        ownShell.settings.gate = CompletableDeferred()
        signatures.openPad(0, 0)
        checkNotNull(signatures.pad).run {
            begin(0.1f, 0.1f, 0.01f)
            end(0.5f, 0.3f)
        }
        signatures.confirmPad()
        own.close(viewer)
        assertFalse(own.isOpen)

        ownShell.settings.gate?.complete(Unit)
        settle()

        assertNotNull(ownShell.settings.values.reader().text(EditorSettings.signature(0)))
    }

    @Test
    fun aCleanupLeftForTheReturnWaitsUntilTheOwnScreenCloses() {
        started()
        var cleaned = 0
        startupShell.covered = true
        state.away.afterReturn { cleaned++ }
        openedViewer()
        startupShell.covered = false
        state.paused()
        state.resumed()
        assertEquals(0, cleaned)

        state.back()
        assertEquals(1, cleaned)
    }

    @Test
    fun aScreenThatClosesInTheBackgroundLeavesTheRestForTheReturn() {
        started()
        val viewer = openEditedViewer()
        startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
        state.paused()
        state.stopped()
        calls.clear()

        state.works.share("one")
        elapse(2_000)
        assertFalse(own.isOpen)
        assertEquals(EDITED, viewer.path)
        assertTrue(work.started.isEmpty())
        assertTrue(calls.none { it.startsWith("render request") || it == "readWorkspace" })

        state.started()
        state.resumed()
        settle()
        assertStarted(PdfOperationKind.VIEWER_EDIT)
    }

    @Test
    fun theOwnScreenGivesItsPicturesBackWhenAskedOrHiddenAndDrawsThemAgainAtTheReturn() {
        started()
        for (open in listOf(::openedViewer, ::openedCropper, ::openedPlacer)) {
            val shown = open()
            settle()
            ownShell.pages.clear()
            own.trimMemory()
            assertEquals(listOf("trim"), ownShell.pages)
            state.paused()
            state.stopped()
            settle()
            assertEquals(listOf("trim", "trim"), ownShell.pages)

            state.started()
            state.resumed()
            settle()
            assertTrue("$shown", ownShell.pages.any { it.startsWith("draw ") })
            state.back()
            settle()
            assertFalse(own.isOpen)
        }
    }

    @Test
    fun anEndedScreenOpensNothing() {
        started()
        state.destroyed(finishing = false, newest = true)
        own.openViewer(VIEWER)
        assertFalse(own.isOpen)
        assertEquals(0, own.switches)
    }

    @Test
    fun aClosedScreenClosesNeitherItselfAgainNorTheNextOne() {
        started()
        val viewer = openedViewer()
        viewer.onCancelWait()
        viewer.onCancelWait()
        val cropper = openedCropper()
        viewer.onCancelWait()
        assertSame(cropper, own.shown)
        assertEquals(1, calls.count { it == "cleanupOutput" })
    }

    @Test
    fun aViewerThatIsStillOpeningKeepsItsPageOverARecreation() {
        started()
        ownShell.opening = CompletableDeferred()
        own.openViewer(VIEWER)
        settle()
        val saved = state.saved(null)
        assertEquals(2, (saved.own as MainOwnSaved.Viewer).request.page)

        ownShell.opening = null
        val again = brain()
        again.restore(saved)
        settle()
        assertEquals(2, (again.own.shown as MainOwnViewer).state.currentPage)
    }

    private fun brain() = MainScreenState(
        scope, Settings(settings), Profiles, Shell(calls), runner, work, startupShell, MainOperationBackup(), FakeDialogShell(calls), signatureShell,
        ownShell, listShell, renderer, "3.64"
    )

    private fun started() {
        fields.loadCurrent()
        state.restore(null)
        settle()
        work.releaseReload()
        settle()
        state.started()
        state.resumed()
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        list.applied(ARRAYS, 5, fields.layout())
        calls.clear()
    }

    private fun viewer() = own.shown as MainOwnViewer

    private fun openedViewer(): MainOwnViewer {
        own.openViewer(VIEWER)
        settle()
        return viewer().also { it.state.onSize(1_080, 2_000, 16.0) }
    }

    private fun openEditedViewer(): MainOwnViewer {
        ownShell.saves = { EDITED }
        return openedViewer().also { viewer ->
            draw(viewer)
            viewer.state.saveEdits()
            settle()
        }
    }

    private fun draw(viewer: MainOwnViewer) {
        viewer.state.startEditing()
        viewer.state.editor.run {
            beginStroke(0, ViewerTextPoint(10f, 10f), 1f, 5f)
            extendStroke(ViewerTextPoint(50f, 10f))
            endStroke()
        }
    }

    private fun openedCropper(): MainOwnCropper {
        own.openCropper(1)
        settle()
        return (own.shown as MainOwnCropper).also { it.state.surface.onSize(1_080, 2_000, 16.0) }
    }

    private fun openedPlacer(): MainOwnPlacer {
        own.openPlacer(PLACER)
        settle()
        return (own.shown as MainOwnPlacer).also { it.state.surface.onSize(1_080, 2_000, 16.0) }
    }

    private fun viewerSaved(path: String, edited: Boolean, editing: Boolean) = MainOwnSaved.Viewer(
        MainViewerRequest(path, "Label.pdf", 2),
        edited,
        ViewerResume(
            spot = null,
            editing = editing,
            paused = false,
            panel = null,
            rowOpen = false,
            question = null,
            deleting = null,
            saving = false
        )
    )

    private fun endOperation() {
        runner.finish(FakeResult(null))
        operations.onState(runner.state.value)
        settle()
    }

    private fun settle() = repeat(3) {
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
    }

    private fun elapse(ms: Long) {
        settle()
        scheduler.advanceTimeBy(ms.milliseconds)
        settle()
    }

    private fun storedRows(): String? = settings.values.reader().text("rows")

    private fun flag(value: Boolean): Int = if (value) 1 else 0

    private fun assertStarted(vararg expected: PdfOperationKind) = assertEquals(expected.toList(), work.started.map { it.kind })

    private class Shell(private val calls: MutableList<String>) : MainScreenShell {
        override val templates = FileNameTemplates("Label_1_", "Label_2_")
        override val languages = listOf(templates)
        override val hasWorkFile = true

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) {
            calls += "tell $message"
        }
    }

    private class Settings(private val settings: MemorySettings) : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = settings.locked(block)
    }

    private object Profiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = MainValues()

        override suspend fun save(values: Map<String, SettingsValue>) = Unit

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }

    private companion object {
        const val EDITED = "/cache/edited_1.pdf"
        val VIEWER = MainViewerRequest("/cache/output/Label.pdf", "Label.pdf", 2)
        val PLACER = MainPlacerRequest(
            group = 2,
            path = "/files/Signatures/sign_label.png",
            pageWidthMm = 210f,
            pageHeightMm = 297f,
            signatureWidthMm = 50f,
            signatureHeightMm = 20f,
            maxXMm = 160f,
            maxYMm = 277f,
            startXMm = 10f,
            startYMm = 10f,
            dpiIndex = 1,
            scanEffect = true,
            grayscale = false
        )
        val ARRAYS = PageArrays(intArrayOf(0, 2, 0, 0), intArrayOf(5, 5, 5, 5), emptyMap())
        val MAIN_SAVED = MainScreenSaved(
            spot = MainScreenSaved.Spot(2, -40, 7),
            selection = null,
            built = null,
            savePath = null,
            saveName = null,
            placer = null,
            crop = null,
            viewerResult = null,
            fields = null,
            away = false
        )
    }
}
