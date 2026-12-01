package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.MainProgressText
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationRequest
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.PdfOperationState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal class FakeResult(val applied: MainApplied?) : PdfOperationResult

internal class FakeRunner(private val calls: MutableList<String>) : MainScreenRunner {
    private val mutableState = MutableStateFlow<PdfOperationState>(PdfOperationState.Idle)
    private var nextId = 0L

    override val state: StateFlow<PdfOperationState> = mutableState

    override var isHolding = false

    fun start(kind: PdfOperationKind, message: String): Long? {
        val request = PdfOperationRequest(++nextId, kind, message)
        mutableState.value = mutableState.value.start(request) ?: return null
        calls += "start ${request.id}"
        return request.id
    }

    fun progress(percent: Int?) = update { it.progress(id(it), percent) }

    fun finish(result: PdfOperationResult?) = update { it.finish(id(it), result) }

    fun fail(error: Throwable) = update { it.fail(id(it), error) }

    fun cancelled() = update { it.cancelled(id(it)) }

    override fun cancel(id: Long) {
        calls += "cancel $id"
        update { it.cancel(id) }
    }

    override fun acknowledge(id: Long) {
        calls += "acknowledge $id"
        update { it.acknowledge(id) }
    }

    override fun handOver(id: Long) {
        calls += "handOver $id"
    }

    override fun abandon(id: Long) {
        calls += "abandon $id"
    }

    private fun id(state: PdfOperationState): Long = state.request?.id ?: -1L

    private fun update(change: (PdfOperationState) -> PdfOperationState) {
        mutableState.value = change(mutableState.value)
    }
}

internal class FakeWork(private val runner: FakeRunner, private val calls: MutableList<String>) : MainOperationShell {
    private val pendingReloads = ArrayDeque<(() -> Unit)?>()

    val started = mutableListOf<MainStart>()
    val reloads = mutableListOf<MainReload>()
    var arraysRead = MainArraysRead(null, workspaceLeft = true)
    var refusesLaunch = false

    override var hasSourceParts = true
    override var passwordShown = false
    override var backgroundWork = false
    override val workingText = "Working"
    override val updatingText = "Updating"

    override fun text(text: MainProgressText): String = text.name

    override fun listSpot(): MainListSpot = MainListSpot(3, -12)

    override fun launchChange(start: MainStart): Long? = launch(start)

    fun launch(start: MainStart): Long? {
        calls += "launch ${start.kind}"
        started += start
        return if (refusesLaunch) null else runner.start(start.kind, start.message)
    }

    fun releaseReload() {
        pendingReloads.removeFirst()?.invoke()
    }

    override fun changeOf(result: PdfOperationResult?): MainApplied? = (result as? FakeResult)?.applied

    override fun showOperationWindow(message: String) {
        calls += "showOperation $message"
    }

    override fun showUpdateWindow(message: String) {
        calls += "showUpdate $message"
    }

    override fun hideWindows() {
        calls += "hideWindows"
    }

    override fun hideUpdateWindow() {
        calls += "hideUpdate"
    }

    override fun showNotification(message: String, percent: Int) {
        calls += "notify $message $percent"
    }

    override fun resetProgress() {
        calls += "resetProgress"
    }

    override fun acceptProgress() {
        calls += "acceptProgress"
    }

    override fun cancelProgress() {
        calls += "cancelProgress"
    }

    override fun continueProgress(result: PdfOperationResult?) {
        calls += "continueProgress"
    }

    override fun lockOrientation() {
        calls += "lock"
    }

    override fun unlockOrientation() {
        calls += "unlock"
    }

    override fun pausePrefetch() {
        calls += "pausePrefetch"
    }

    override fun resumePrefetch() {
        calls += "resumePrefetch"
    }

    override fun reload(reload: MainReload, onStarted: (() -> Unit)?) {
        calls += "reload"
        reloads += reload
        pendingReloads.addLast(onStarted)
    }

    override fun dropReloads() {
        calls += "dropReloads"
    }

    override fun clearThumbnails() {
        calls += "clearThumbnails"
    }

    override fun removed(slots: List<Int>) {
        calls += "removed $slots"
    }

    override fun resetThumbnails(reason: String) {
        calls += "resetThumbnails $reason"
    }

    override fun refreshChecks() {
        calls += "refreshChecks"
    }

    override fun clearWorkspace() {
        calls += "clearWorkspace"
    }

    override fun cleanupAfterSave() {
        calls += "cleanupAfterSave"
    }

    override suspend fun readArrays(): MainArraysRead {
        calls += "readArrays"
        return arraysRead
    }

    override fun showImportWarnings(result: PdfOperationResult?) {
        calls += "importWarnings"
    }

    override fun deliver(kind: PdfOperationKind?, result: PdfOperationResult?) {
        calls += "deliver $kind"
    }

    override fun handoverFinished() {
        calls += "handoverFinished"
    }

    override fun maybeRecreate() {
        calls += "maybeRecreate"
    }
}
