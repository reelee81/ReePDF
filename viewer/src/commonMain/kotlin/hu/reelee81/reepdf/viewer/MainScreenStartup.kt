package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.IncomingFiles
import hu.reelee81.reepdf.core.MainCropResult
import hu.reelee81.reepdf.core.MainPlacerResult
import hu.reelee81.reepdf.core.MainScreenRestore
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfCrops
import hu.reelee81.reepdf.core.PdfOperationScreen
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainWorkspaceRead(val nup: Boolean, val parts: Boolean, val current: Boolean)

interface MainStartupPlatform {
    val ending: Boolean
    val covered: Boolean
    fun observe()
    fun scrollRoot(y: Int)
}

interface MainStartupCommon {
    suspend fun readFiles(work: MainWork, files: IncomingFiles)
    suspend fun readSavedArrays(): PageArrays?
    suspend fun readWorkspace(): MainWorkspaceRead
    fun editedInViewer(path: String)
    fun abandonWorkspace(ready: suspend () -> Boolean)
}

interface MainStartupShell : MainStartupPlatform, MainStartupCommon

class MainScreenStartup internal constructor(
    private val scope: CoroutineScope,
    private val runner: MainScreenRunner,
    private val shell: MainStartupShell,
    private val work: MainOperationShell,
    private val screenShell: MainScreenShell,
    private val screen: MainScreenState
) {
    private var placer: MainPlacerResult? = null
    private var crop: MainCropResult? = null
    private var viewer: String? = null
    private var resultsWaiting: Job? = null
    private var workspaceCheck: Job? = null

    var done = false
        private set

    internal val hasResults: Boolean
        get() = placer != null || crop != null || viewer != null

    fun restore(saved: MainScreenSaved?) {
        if (saved == null) screen.works.takeWaiting()
        val list = screen.list
        val operations = screen.operations
        screen.away.restore(saved?.away == true, saved?.awaySeen == true)
        saved?.built?.let { list.built = it }
        operations.saveTargetAsked(saved?.savePath, saved?.saveName)
        placer = saved?.placer
        takeCrop(saved?.crop)
        viewer = saved?.viewerResult
        saved?.fields?.let(screen.fields::restoreSaved)

        val operationPending = PdfOperationScreen.isPending(runner.state.value)
        if (saved != null) readArrays()

        val plan = MainScreenRestore.plan(saved, operationPending)
        when (plan) {
            is MainScreenRestore.Plan.AwaitOperation -> {
                dropResults()
                operations.awaitOperation(MainListSpot(plan.firstVisible, plan.firstOffset, plan.selected))
            }
            is MainScreenRestore.Plan.Reload -> {
                if (plan.recreated) {
                    operations.showUpdate(null)
                    work.lockOrientation()
                } else {
                    finish()
                }
                operations.reload(
                    MainReload(plan.firstVisible, plan.firstOffset, restorePrevious = !plan.recreated, selected = plan.selected, thumbnailsFrom = 0)
                ) {
                    if (plan.recreated) afterArrays {
                        operations.hideUpdate()
                        work.unlockOrientation()
                        finish()
                    }
                }
            }
        }

        plan.rootScroll?.let(shell::scrollRoot)
        afterArrays(shell::observe)
        if (saved != null) screen.works.takeWaiting()
    }

    fun placerArrived(result: MainPlacerResult) {
        placer = result
        applyResults()
    }

    fun cropArrived(result: MainCropResult) {
        takeCrop(result)
        applyResults()
    }

    fun viewerArrived(path: String) {
        viewer = path
        applyResults()
    }

    fun saved(spot: MainScreenSaved.Spot?): MainScreenSaved = MainScreenSaved(
        spot = screen.list.savedSpot(spot),
        selection = screen.list.savedSelection(),
        built = screen.list.built,
        savePath = screen.operations.pendingSavePath,
        saveName = screen.operations.pendingSaveName,
        placer = placer ?: screen.signatures.reopening()?.let(MainPlacerResult::cancelled),
        crop = crop,
        viewerResult = viewer,
        fields = screen.fields.saved(),
        away = screen.away.isOpen,
        awaySeen = screen.away.isSeen
    )

    fun checkWorkspace() {
        workspaceCheck?.cancel()
        workspaceCheck = scope.launch {
            var missing = false
            while (true) {
                when (workspaceDecision()) {
                    MainScreenRestore.WorkspaceCheck.SKIP -> return@launch
                    MainScreenRestore.WorkspaceCheck.RETRY -> {
                        missing = false
                        delay(RETRY_MS.milliseconds)
                    }
                    MainScreenRestore.WorkspaceCheck.READ -> {
                        if (missing) {
                            workspaceGone()
                            return@launch
                        }
                        val found = shell.readWorkspace()
                        if (!MainScreenRestore.workspaceMissing(found.nup, found.parts, found.current)) return@launch
                        missing = true
                    }
                }
            }
        }
    }

    internal fun resumed() {
        if (done) screen.fields.leaveRestored()
    }

    internal fun abandon() {
        val state = runner.state
        val cancelled = PdfOperationScreen.onFinishing(state.value)
        cancelled?.let(runner::cancel)
        shell.abandonWorkspace {
            if (cancelled != null) state.first { !it.isBusy || it.request?.id != cancelled }
            true
        }
    }

    private fun readArrays() {
        val list = screen.list
        val version = list.arraysReading()
        scope.launch {
            list.arraysRead(version, shell.readSavedArrays())
        }
    }

    private fun afterArrays(block: () -> Unit) {
        val list = screen.list
        if (list.arraysArrived) {
            block()
        } else {
            scope.launch {
                list.awaitArrays()
                block()
            }
        }
    }

    private fun finish() {
        done = true
        applyResults()
        screen.fields.leaveRestored()
    }

    private fun dropResults() {
        done = true
        placer = null
        crop = null
        viewer = null
    }

    private fun takeCrop(result: MainCropResult?) {
        crop = result ?: return
        screen.list.cropAllPages = result.allPages
    }

    private fun applyResults() {
        val operations = screen.operations
        while (MainScreenRestore.resultApplies(done, operations.canStart(MainStarter.RESULT))) {
            if (!applyNext()) return
        }
        if (!done || resultsWaiting?.isActive == true || !hasResults) return
        resultsWaiting = scope.launch {
            operations.awaitStart(MainStarter.RESULT)
            resultsWaiting = null
            applyResults()
        }
    }

    private fun applyNext(): Boolean {
        val placer = placer
        if (placer != null) {
            if (!placer.saved) {
                this.placer = null
                screen.signatures.placerCancelled(placer.signaturePath)
                return true
            }
            return screen.signatures.placerSaved(placer) {
                if (this@MainScreenStartup.placer === placer) this@MainScreenStartup.placer = null
            }
        }
        val crop = crop
        if (crop != null) {
            this.crop = null
            applyCrop(crop)
            return true
        }
        val viewer = viewer ?: return false
        this.viewer = null
        shell.editedInViewer(viewer)
        return true
    }

    private fun applyCrop(result: MainCropResult) {
        val frame = result.frame ?: return
        val crop = PdfCrops.fromDisplay(frame[0], frame[1], frame[2], frame[3], result.quarterTurns)
        screen.operations.crop(result.group, crop, result.allPages)
    }

    private fun workspaceDecision(): MainScreenRestore.WorkspaceCheck {
        val operations = screen.operations
        return MainScreenRestore.workspaceCheck(
            ending = shell.ending || screen.isAway,
            pages = screen.list.count,
            takesIncoming = operations.busy().takesIncoming,
            rebuilding = operations.rebuilding
        )
    }

    private fun workspaceGone() {
        val list = screen.list
        work.clearWorkspace()
        list.workspaceCleared()
        screen.thumbnails.reset("workspaceFilesCleared")
        screen.loader.clear()
        screenShell.tell(MainScreenMessage.WorkspaceCleared)
    }

    private companion object {
        const val RETRY_MS = 500L
    }
}
