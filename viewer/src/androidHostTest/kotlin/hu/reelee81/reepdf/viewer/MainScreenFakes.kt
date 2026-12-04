package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainProgressText
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationRequest
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.PdfOperationState
import kotlinx.coroutines.CompletableDeferred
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
    val headings = mutableListOf<MainListSpot>()
    var arraysRead = MainArraysRead(null, workspaceLeft = true)
    var refusesLaunch = false
    var windows: MainScreenOperations? = null

    override var hasSourceParts = true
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

    private fun shown(): String = windows?.let { " ${it.operationWindow?.text}/${it.updateWindow?.text}/${it.blocked}" }.orEmpty()

    override fun changeOf(result: PdfOperationResult?): MainApplied? = (result as? FakeResult)?.applied

    override fun showOperationWindow() {
        calls += "showOperation" + shown()
    }

    override fun hideWindows() {
        calls += "hideWindows" + shown()
    }

    override fun hideUpdateWindow() {
        calls += "hideUpdate" + shown()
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

    override fun reload(reload: MainReload, heading: MainListSpot, onStarted: (() -> Unit)?) {
        calls += "reload"
        reloads += reload
        headings += heading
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

internal class FakeDialogShell(private val calls: MutableList<String>) : MainDialogShell {
    override fun showLayer(shown: Boolean) {
        calls += "layer $shown"
    }

    override fun passwordWindow(shown: Boolean) {
        calls += "password $shown"
    }

    override fun exitApp() {
        calls += "exitApp"
    }

    override fun openBatterySettings() {
        calls += "batterySettings"
    }

    override fun openNotificationSettings() {
        calls += "notificationSettings"
    }

    override fun openLink(url: String) {
        calls += "link $url"
    }

    override fun writeEmail(address: String) {
        calls += "email $address"
    }

    override fun insertIntoName(text: String) {
        calls += "name $text"
    }
}

internal class FakeStartup(private val calls: MutableList<String>) : MainStartupShell {
    private val savedArrays = CompletableDeferred<PageArrays?>()

    var workspace = MainWorkspaceRead(nup = true, parts = true, current = true)
    var workspaceRead: CompletableDeferred<Unit>? = null
    var ready: (suspend () -> Boolean)? = null

    override var ending = false
    override val languages = listOf(FileNameTemplates("Label_1_", "Label_2_"), FileNameTemplates("Sheet_1_", "Sheet_2_"))

    fun arraysArrive(arrays: PageArrays?) {
        savedArrays.complete(arrays)
    }

    override suspend fun readSavedArrays(): PageArrays? {
        calls += "readSavedArrays"
        return savedArrays.await()
    }

    override suspend fun readWorkspace(): MainWorkspaceRead {
        calls += "readWorkspace"
        workspaceRead?.await()
        return workspace
    }

    override fun observe() {
        calls += "observe"
    }

    override fun scrollRoot(y: Int) {
        calls += "scrollRoot $y"
    }

    override fun editedInViewer(uri: String) {
        calls += "viewer $uri"
    }

    override fun abandonWorkspace(ready: suspend () -> Boolean) {
        calls += "abandonWorkspace"
        this.ready = ready
    }
}

internal class FakeSignatureShell(private val calls: MutableList<String>) : MainSignatureShell {
    val signed = mutableListOf<MainSignRequest>()
    val placed = mutableListOf<MainPlacerRequest>()
    val sizes = HashMap<String, MainImageSize>()
    var files = emptyList<MainSignatureFile>()
    var deletes = true
    var opens = true
    var hold: CompletableDeferred<Unit>? = null
    var starts: (MainSignRequest) -> Unit = {}

    override suspend fun signatures(): List<MainSignatureFile> {
        calls += "list"
        return files
    }

    override suspend fun size(path: String): MainImageSize {
        calls += "size $path"
        hold?.await()
        return sizes[path] ?: MainImageSize(0, 0)
    }

    override suspend fun delete(path: String): Boolean {
        calls += "delete $path"
        hold?.await()
        if (deletes) files = files.filter { it.path != path }
        return deletes
    }

    override fun pickNew() {
        calls += "pickNew"
    }

    override fun openPlacer(request: MainPlacerRequest): Boolean {
        calls += "placer ${request.path}"
        placed += request
        return opens
    }

    override fun sign(request: MainSignRequest) {
        calls += "sign ${request.path} ${request.starter}"
        signed += request
        starts(request)
    }
}
