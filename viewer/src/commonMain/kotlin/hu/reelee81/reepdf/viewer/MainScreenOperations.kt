package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.MainBusy
import hu.reelee81.reepdf.core.MainEnding
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.MainPages
import hu.reelee81.reepdf.core.MainProgressText
import hu.reelee81.reepdf.core.MainSavedOperation
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.NupGeometry
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PageSizes
import hu.reelee81.reepdf.core.PdfCropRect
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.PdfOperationScreen
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.core.ProgressMath
import hu.reelee81.reepdf.core.ProgressNotifyPacing
import hu.reelee81.reepdf.core.ScaleMode
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

interface MainScreenRunner {
    val state: StateFlow<PdfOperationState>
    val isHolding: Boolean
    fun screenStarted()
    fun screenStopped()
    fun cancel(id: Long)
    fun discard(id: Long)
    fun acknowledge(id: Long)
    fun handOver(id: Long)
    fun abandon(id: Long)
}

enum class MainStarter(val releasesHold: Boolean = false) {
    USER,
    INCOMING,
    FIELDS,
    DRAG(releasesHold = true),
    RESULT
}

sealed interface MainChange {
    data class Crop(val group: Int, val crop: PdfCropRect?, val allPages: Boolean) : MainChange
    data class Rotate(val groups: List<Int>) : MainChange
    data class Position(val groups: List<Int>, val position: Int) : MainChange
    data class Rebuild(val oldPer: Int, val resetPositions: Boolean) : MainChange
    data class DeleteGroups(val groups: List<Int>) : MainChange
    data object AddEmptyPage : MainChange
    data class Reorder(val order: List<Int>) : MainChange
}

class MainListSpot(val first: Int?, val offset: Int, val selected: Set<Int>? = null)

class MainReload(
    val first: Int?,
    val offset: Int,
    val restorePrevious: Boolean,
    val selected: Set<Int>?,
    val pageSizes: PageSizes? = null,
    val thumbnailsFrom: Int? = null
)

class MainApplied(
    val arrays: PageArrays,
    val defaultPosition: Int,
    val config: NupConfig?,
    val selected: List<Int>,
    val cleared: Boolean,
    val pageSizes: PageSizes?
)

class MainArraysRead(val arrays: PageArrays?, val workspaceLeft: Boolean)

class MainStart internal constructor(
    val kind: PdfOperationKind,
    val message: String,
    val change: MainChange?,
    val layout: NupConfig,
    val built: NupConfig?,
    val per: Int,
    val arrays: PageArrays,
    val defaultPosition: Int,
    val selected: List<Int>,
    val groups: List<Int>
)

internal sealed interface MainTick {
    data object Stop : MainTick
    data object Wait : MainTick
    data class Draw(val percent: Int, val notify: Boolean) : MainTick
}

class MainProgressReading(val now: Long, val startedAt: Long, val percent: () -> Int?)

class MainProgressWindow internal constructor(val text: String) {
    var percent by mutableIntStateOf(MainOperations.PROGRESS_INDETERMINATE)
        internal set

    var cancelEnabled by mutableStateOf(true)
        internal set
}

interface MainOperationPlatform {
    val workingText: String
    val updatingText: String
    fun text(text: MainProgressText): String
    fun showNotification(message: String, percent: Int)
    fun hideNotification()
}

interface MainOperationCommon {
    val hasSourceParts: Boolean
    fun launchChange(start: MainStart): Long?
    fun changeOf(result: PdfOperationResult?): MainApplied?
    fun resetProgress()
    fun readProgress(): MainProgressReading
    fun acceptProgress()
    fun cancelProgress()
    fun continueProgress(result: PdfOperationResult?)
    suspend fun readCells(reload: MainReload, per: Int, layout: NupConfig): MainListCells
    fun dropCancelCopies()
    fun clearWorkspace()
    fun clearAll()
    fun cleanupOutput()
    fun cleanupLeftovers()
    suspend fun readArrays(): MainArraysRead
    fun showImportWarnings(result: PdfOperationResult?)
    fun deliver(kind: PdfOperationKind?, result: PdfOperationResult?)
}

interface MainOperationShell : MainOperationPlatform, MainOperationCommon

class MainScreenOperations internal constructor(
    private val scope: CoroutineScope,
    private val runner: MainScreenRunner,
    private val work: MainOperationShell,
    private val shell: MainScreenShell,
    private val listShell: MainListShell,
    private val backup: MainOperationBackup,
    private val screen: MainScreenState,
    private val ending: () -> Boolean
) {
    private var stopTick: (() -> Unit)? = null
    private var shownId: Long? = null
    private var overlayOwned = false
    private var handoverId: Long? = null
    private var restoreSpot: MainListSpot? = null
    private var rebuildPosition: Int? = null
    private var editedPath: String? = null
    private var notifiedAt = 0L
    private var thumbnailPercent: Int? = null
    private var pageSizesShare: Int? = null
    private var dragSelection: MainListSpot? = null

    var operationWindow: MainProgressWindow? by mutableStateOf(null)
        private set
    var updateWindow: MainProgressWindow? by mutableStateOf(null)
        private set
    var blocked by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    var notified = MainOperations.PROGRESS_NONE
        private set
    var percentShown = false
        private set
    var rebuilding = false
        private set
    var pendingSavePath: String? = null
        private set
    var pendingSaveName: String? = null
        private set

    val operationShown: Boolean
        get() = operationWindow != null

    val updateShown: Boolean
        get() = updateWindow != null

    val progressShown: Boolean
        get() = operationShown || updateShown

    val handedOver: Boolean
        get() = handoverId != null

    val isFree: Boolean
        get() = runner.state.value is PdfOperationState.Idle && !blocked

    fun busy(): MainBusy = MainBusy(
        operationShown,
        updateShown,
        blocked,
        screen.loader.reading,
        screen.isHeld,
        screen.works.isWorking,
        screen.isAway,
        runner.state.value
    )

    fun canStart(starter: MainStarter): Boolean =
        !screen.isEnded && !screen.isStopped &&
            busy().startsOperation(starter.releasesHold, continuesWork = screen.works.continues)

    suspend fun awaitStart(starter: MainStarter) = awaitStart { canStart(starter) }

    internal suspend fun awaitStart(mayStart: () -> Boolean) {
        while (true) {
            runner.state.first { it is PdfOperationState.Idle }
            screen.awaitStarted()
            yield()
            if (mayStart()) return
            delay(RETRY_MS.milliseconds)
        }
    }

    fun startWhenFree(starter: MainStarter, start: () -> Unit) {
        if (canStart(starter)) {
            start()
            return
        }
        scope.launch {
            awaitStart(starter)
            start()
        }
    }

    fun mayLift(): Boolean = canStart(MainStarter.DRAG) && !screen.list.dragging && !screen.list.reloading && screen.dialogs.shown.isEmpty()

    fun freshStart() {
        when (val start = PdfOperationScreen.onFreshStart(runner.state.value)) {
            PdfOperationScreen.FreshStart.Discard -> screen.startup.abandon()
            is PdfOperationScreen.FreshStart.ClearCache -> {
                start.acknowledge?.let(runner::acknowledge)
                work.clearAll()
            }
        }
    }

    fun awaitOperation(spot: MainListSpot, operation: MainSavedOperation? = null) {
        restoreSpot = spot
        rebuildPosition = operation?.position
        editedPath = operation?.edited
        screen.list.headTo(spot)
    }

    internal fun savedOperation(): MainSavedOperation? {
        val state = runner.state.value
        val request = state.request ?: return null
        val rebuilds = request.kind == PdfOperationKind.LAYOUT
        val cancelled = state is PdfOperationState.Cancelling || state is PdfOperationState.Cancelled
        val edited = editedPath.takeIf { request.kind == PdfOperationKind.VIEWER_EDIT }
        return MainSavedOperation(request.id, rebuilds, cancelled, rebuildPosition.takeIf { rebuilds }, edited)
    }

    private fun abandonHandover() {
        handoverId?.let(runner::abandon)
    }

    fun saveTargetAsked(path: String?, name: String?) {
        pendingSavePath = path
        pendingSaveName = name
    }

    private fun saveTargetDropped() {
        pendingSavePath = null
        pendingSaveName = null
    }

    fun saveTargetCancelled() {
        saveTargetDropped()
        work.cleanupOutput()
    }

    fun rotate(slot: Int) {
        change(PdfOperationKind.ROTATION, MainChange.Rotate(listOf(screen.list.group(slot))))
    }

    fun rotateSelected() {
        val groups = selectedGroups()
        if (groups.isEmpty()) return
        change(PdfOperationKind.ROTATION, MainChange.Rotate(groups))
    }

    fun delete(slot: Int) {
        change(PdfOperationKind.DELETE_GROUP, MainChange.DeleteGroups(listOf(screen.list.group(slot))))
    }

    fun deleteSelected() {
        val groups = selectedGroups()
        if (groups.isEmpty()) return
        change(PdfOperationKind.DELETE_SELECTED, MainChange.DeleteGroups(groups))
    }

    fun position(slots: List<Int>, position: Int, fromMainWindow: Boolean) {
        val list = screen.list
        change(
            PdfOperationKind.POSITION,
            MainChange.Position(list.groups(slots), position),
            defaultPosition = MainPages.defaultAfterPosition(fromMainWindow, position, list.defaultPosition)
        )
    }

    fun crop(group: Int, crop: PdfCropRect?, allPages: Boolean) {
        change(PdfOperationKind.CROP, MainChange.Crop(group, crop, allPages), starter = MainStarter.RESULT)
    }

    fun emptyPage() {
        if (!work.hasSourceParts) {
            shell.tell(MainScreenMessage.SelectAPage)
            return
        }
        change(PdfOperationKind.EMPTY_PAGE, MainChange.AddEmptyPage)
    }

    fun dragStarted() {
        val spot = listShell.spot()
        dragSelection = MainListSpot(spot.first, spot.offset, screen.list.selectedSlots().toSet())
        screen.list.dragStarted()
    }

    fun dropped(changed: Boolean) {
        if (changed) {
            val list = screen.list
            val order = list.takeReorder()
            if (order != null && reorder(order)) list.dragFinished() else list.dragRefused()
        }
        dragSelection = null
    }

    fun reorder(order: List<Int>): Boolean =
        order.isNotEmpty() && change(PdfOperationKind.REORDER, MainChange.Reorder(order), saved = dragSelection, starter = MainStarter.DRAG)

    fun rebuild(profilePosition: Int?, starter: MainStarter): Boolean {
        if (rebuilding || !canStart(starter)) return false
        rebuilding = true
        rebuildPosition = profilePosition
        val list = screen.list
        return change(
            PdfOperationKind.LAYOUT,
            MainChange.Rebuild(list.per, resetPositions = profilePosition != null),
            defaultPosition = profilePosition ?: list.defaultPosition,
            starter = starter
        )
    }

    fun sign(starter: MainStarter, launch: (MainStart) -> Long?) {
        if (selectedGroups().isEmpty() || !shell.hasWorkFile || !work.hasSourceParts) {
            shell.tell(MainScreenMessage.SelectAPage)
            return
        }
        start(PdfOperationKind.SIGN, starter, launch)
    }

    fun applyEdits(path: String, launch: (MainStart) -> Long?): Boolean {
        editedPath = path
        return start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, launch)
    }

    fun start(kind: PdfOperationKind, starter: MainStarter, launch: (MainStart) -> Long?): Boolean =
        start(kind, starter, null, screen.list.defaultPosition, saved = null, launch)

    fun onState(state: PdfOperationState) {
        if (ending()) return
        when (val step = PdfOperationScreen.step(state, shownId, overlayOwned, handoverId)) {
            PdfOperationScreen.Step.Ignore -> Unit
            is PdfOperationScreen.Step.Adopt -> shownId = step.id
            is PdfOperationScreen.Step.Attach -> {
                shownId = step.id
                attach(step.message, step.updateUi)
            }
            is PdfOperationScreen.Step.Ended -> end(step, state.request?.kind)
        }
    }

    fun cancelPressed() {
        if (operationWindow?.cancelEnabled != true) return
        shownId?.let(runner::cancel)
        hideWindows()
        showUpdate(null)
    }

    fun disableCancel() {
        operationWindow?.cancelEnabled = false
    }

    fun showUpdate(message: String?) {
        val resolved = message?.takeUnless { it.isBlank() } ?: work.updatingText
        work.showNotification(resolved, MainOperations.PROGRESS_NONE)
        resetProgress(resolved)
        updateWindow = MainProgressWindow(resolved)
        blocked = true
    }

    fun hideUpdate() {
        updateWindow = null
        blocked = false
        stopProgress()
    }

    internal fun destroyed() {
        abandonHandover()
        if (progressShown) stopProgress()
    }

    internal fun tick(now: Long, startedAt: Long, trackerPercent: () -> Int?): MainTick {
        val window = operationWindow ?: updateWindow ?: return MainTick.Stop
        if (now - startedAt < ProgressNotifyPacing.REVEAL_MS) return MainTick.Wait
        val percent = MainOperations.progressPercent(
            overlayOwned,
            (runner.state.value as? PdfOperationState.Running)?.percent,
            thumbnailPercent,
            trackerPercent,
            pageSizesShare
        ) ?: MainOperations.PROGRESS_INDETERMINATE
        if (percent >= 0) percentShown = true
        window.percent = percent
        val notify = notifies() && ProgressNotifyPacing.waitMs(startedAt, notified, notifiedAt, percent, now) == 0L
        if (notify) {
            notified = percent
            notifiedAt = now
        }
        return MainTick.Draw(percent, notify)
    }

    fun notifies(): Boolean = MainOperations.notifiesScreenProgress(overlayOwned, handoverId != null, runner.isHolding)

    fun reloadStarted(thumbnailsFrom: Int?) {
        if (thumbnailsFrom == null) return
        thumbnailPercent = if (thumbnailsFrom > 0) thumbnailsFrom else null
        pageSizesShare = if (thumbnailsFrom > 0) null else ProgressMath.THUMBNAIL_PHASE_START
    }

    fun thumbnailsCounted(percent: Int) {
        thumbnailPercent = percent
    }

    fun reloadReleased(thumbnailsFrom: Int?) {
        if (thumbnailsFrom == null) return
        thumbnailPercent = null
        pageSizesShare = null
    }

    internal fun reload(reload: MainReload, onStarted: (() -> Unit)?) {
        screen.loader.reload(reload, screen.list.headTo(reload, listShell.spot()), onStarted)
    }

    private fun selectedGroups(): List<Int> {
        val list = screen.list
        return list.groups(list.selectedSlots()).sorted()
    }

    private fun change(
        kind: PdfOperationKind,
        change: MainChange,
        defaultPosition: Int = screen.list.defaultPosition,
        saved: MainListSpot? = null,
        starter: MainStarter = MainStarter.USER
    ): Boolean {
        return (change is MainChange.Rebuild || work.hasSourceParts) &&
            start(kind, starter, change, defaultPosition, saved, work::launchChange)
    }

    private fun start(
        kind: PdfOperationKind,
        starter: MainStarter,
        change: MainChange?,
        defaultPosition: Int,
        saved: MainListSpot?,
        launch: (MainStart) -> Long?
    ): Boolean {
        if (!canStart(starter)) return false
        val list = screen.list
        val slots = list.selectedSlots()
        val start = MainStart(
            kind = kind,
            message = work.text(MainOperations.progressText(kind)),
            change = change,
            layout = screen.fields.layout(),
            built = list.built,
            per = list.per,
            arrays = list.arrays,
            defaultPosition = defaultPosition,
            selected = if (kind == PdfOperationKind.SIGN) slots.sorted() else slots,
            groups = if (kind == PdfOperationKind.SIGN) list.groups(slots).sorted() else emptyList()
        )
        val selection = saved ?: listShell.spot().let { MainListSpot(it.first, it.offset, start.selected.toSet()) }
        val layout = list.mapping
        val position = list.defaultPosition
        showOperation(start.message)
        screen.thumbnails.pause()
        val id = launch(start)
        if (id == null) {
            rebuilding = false
            overlayOwned = false
            screen.thumbnails.resume()
            hideWindows()
            return false
        }
        backup.take(selection.selected.orEmpty(), selection.first, selection.offset, layout, position)
        shownId = id
        return true
    }

    private fun attach(message: String, updateUi: Boolean) {
        overlayOwned = true
        if (!updateUi && !operationShown) runCatching { backup.saveLayout(screen.list.mapping, screen.list.defaultPosition) }
        if (updateUi) showUpdate(null) else showOperation(message)
        screen.thumbnails.pause()
    }

    private fun end(step: PdfOperationScreen.Step.Ended, kind: PdfOperationKind?) {
        val restore = restoreSpot
        restoreSpot = null
        shownId = null
        overlayOwned = false
        rebuilding = false
        screen.thumbnails.resume()
        if (kind == PdfOperationKind.SAVE_WRITE) {
            saveTargetDropped()
            work.cleanupOutput()
        }

        val result = (step as? PdfOperationScreen.Step.Finish)?.result
        val change = work.changeOf(result)
        val ending = MainOperations.ending(step, kind, changed = change != null, cleared = change?.cleared == true)
        if (ending.handsOver) handOver(step.id) else runner.acknowledge(step.id)
        when (ending) {
            MainEnding.OUTPUT -> {
                finishOutput(result, restore, kind)
                return
            }
            MainEnding.EMPTY, MainEnding.CLEARED, MainEnding.APPLIED -> finishChange(change, result, restore, kind)
            MainEnding.FAILED, MainEnding.FAILED_RESTORE -> (step as? PdfOperationScreen.Step.Fail)?.let {
                fail(it.error, restore, kind, restores = ending == MainEnding.FAILED_RESTORE)
            }
            MainEnding.RESTORE -> restoreCancelled(kind)
            MainEnding.DISCARDED -> hideUpdate()
        }
    }

    private fun handOver(id: Long) {
        handoverId = id
        runner.handOver(id)
    }

    private fun finishHandover() {
        val id = handoverId ?: return
        handoverId = null
        runner.acknowledge(id)
        if (!screen.isStarted) screen.thumbnails.stop()
    }

    private fun finishChange(change: MainApplied?, result: PdfOperationResult?, restore: MainListSpot?, kind: PdfOperationKind?) {
        if (change == null) {
            if (MainOperations.asksForPageWhenEmpty(kind)) shell.tell(MainScreenMessage.SelectAPage)
            hideWindows()
            restore?.let(::reloadAfter)
            return
        }

        val list = screen.list
        if (change.cleared) {
            work.clearWorkspace()
            list.arraysCleared()
            screen.loader.clear()
            hideWindows()
            return
        }

        list.applied(change.arrays, change.defaultPosition, change.config)
        work.continueProgress(result)
        screen.thumbnails.reset("layoutChange:$kind")
        if (kind == PdfOperationKind.DELETE_SELECTED) listShell.removed(list.removeSelected())

        val warns = kind == PdfOperationKind.IMPORT
        reload(
            MainReload(
                first = restore?.first,
                offset = restore?.offset ?: 0,
                restorePrevious = true,
                selected = if (MainOperations.keepsSelection(kind)) change.selected.toSet() else null,
                pageSizes = change.pageSizes,
                thumbnailsFrom = ProgressMath.THUMBNAIL_PHASE_START
            )
        ) {
            hideWindows()
            finishHandover()
            if (warns) work.showImportWarnings(result)
        }
    }

    private fun fail(error: Throwable, restore: MainListSpot?, kind: PdfOperationKind?, restores: Boolean) {
        shell.tell(MainScreenMessage.OperationFailed(MainOperations.failure(kind), error.message))
        if (restores) {
            restoreCancelled(kind)
            return
        }
        hideWindows()
        restore?.let(::reloadAfter)
    }

    private fun finishOutput(result: PdfOperationResult?, restore: MainListSpot?, kind: PdfOperationKind?) {
        hideWindows()
        restore?.let(::reloadAfter)
        if (kind == PdfOperationKind.SAVE_WRITE) shell.tell(MainScreenMessage.PdfSaved) else work.deliver(kind, result)
    }

    private fun reloadAfter(restore: MainListSpot) {
        reload(MainReload(restore.first, restore.offset, restorePrevious = false, selected = restore.selected), null)
    }

    private fun restoreCancelled(kind: PdfOperationKind?) {
        if (!updateShown) {
            hideWindows()
            showUpdate(null)
        }
        work.cancelProgress()
        screen.loader.drop()
        rebuilding = false
        scope.launch { restoreAfterCancel(layout = kind == PdfOperationKind.LAYOUT) }
    }

    private suspend fun restoreAfterCancel(layout: Boolean) {
        val list = screen.list
        val saved = backup.read(list.defaultPosition)
        val read = work.readArrays()

        backup.clear()

        val arrays = read.arrays
        when {
            arrays != null -> list.arraysLoaded(arrays)
            !read.workspaceLeft -> list.arraysCleared()
        }

        screen.thumbnails.reset("cancelLongRunningWorkAndCleanup")

        if (layout) {
            runCatching {
                screen.fields.restore(
                    saved.rows,
                    saved.columns,
                    saved.margin,
                    landscape = !saved.isPortrait,
                    frame = saved.drawFrame,
                    scale = ScaleMode.of(saved.scale, saved.fit)
                )
                list.built = NupConfig(
                    rows = saved.rows.toIntOrNull() ?: 1,
                    cols = saved.columns.toIntOrNull() ?: 1,
                    marginMm = saved.margin.toIntOrNull() ?: 0,
                    isLandscape = !saved.isPortrait,
                    drawFrame = saved.drawFrame,
                    scaleIndividually = saved.scale,
                    fitIndividually = saved.fit
                )
                list.defaultPosition = NupGeometry.validPosition(saved.defaultPosition)
            }
        }

        work.acceptProgress()
        reload(MainReload(saved.first, saved.offset, restorePrevious = true, selected = saved.selected, thumbnailsFrom = 0)) {
            hideUpdate()
            finishHandover()
        }
    }

    private fun showOperation(message: String) {
        val resolved = message.ifBlank { work.workingText }
        val wasShowing = operationShown
        overlayOwned = true
        if (!wasShowing) {
            work.acceptProgress()
            resetProgress(resolved)
        }
        this.message = resolved
        notified = MainOperations.PROGRESS_NONE
        operationWindow = MainProgressWindow(resolved)
        blocked = true
    }

    private fun hideWindows() {
        operationWindow = null
        updateWindow = null
        blocked = false
        stopProgress()
    }

    private fun stopProgress() {
        stopTick?.invoke()
        stopTick = null
        work.hideNotification()
    }

    private fun tickLater() {
        stopTick = listShell.after(ProgressNotifyPacing.TICK_MS) {
            stopTick = null
            if (!ending()) ticked()
        }
    }

    private fun ticked() {
        val progress = work.readProgress()
        when (val tick = tick(progress.now, progress.startedAt, progress.percent)) {
            MainTick.Stop -> return
            MainTick.Wait -> Unit
            is MainTick.Draw -> if (tick.notify) work.showNotification(message, tick.percent)
        }
        tickLater()
    }

    private fun resetProgress(message: String) {
        work.resetProgress()
        stopTick?.invoke()
        tickLater()
        this.message = message
        notified = MainOperations.PROGRESS_NONE
        notifiedAt = 0L
        thumbnailPercent = null
        pageSizesShare = null
        percentShown = false
    }

    private companion object {
        const val RETRY_MS = 500L
    }
}
