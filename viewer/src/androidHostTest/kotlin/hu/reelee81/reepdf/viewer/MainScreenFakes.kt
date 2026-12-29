package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import hu.reelee81.reepdf.core.ChosenFile
import hu.reelee81.reepdf.core.ChosenSettings
import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.IncomingFiles
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainProgressText
import hu.reelee81.reepdf.core.MainSavedReader
import hu.reelee81.reepdf.core.MainSavedValue
import hu.reelee81.reepdf.core.MainTheme
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PagesShown
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationRequest
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.core.SavedPages
import hu.reelee81.reepdf.core.SharedFiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal class FakeResult(val applied: MainApplied?) : PdfOperationResult

internal fun MainScreenFields.enter(field: MainField, text: String) = state(field).setTextAndPlaceCursorAtEnd(text)

internal fun MainScreenWorks.share(vararg names: String) = names.forEach { receive(SharedFiles(listOf(it), it)) }

internal val IncomingFiles.name: String
    get() = when (this) {
        is SharedFiles -> single.orEmpty()
        is ChosenFile -> "chosen $address"
        is ChosenSignature -> "signature $address"
        is ChosenSettings -> (if (saves) "save " else "load ") + address
    }

internal fun MainWindowSaved.readBack(): MainWindowSaved = MainWindowSaved.read(SavedValues(entries().associate { it.key to it.value }))

internal class SavedValues(private val values: Map<String, MainSavedValue>) : MainSavedReader {
    override fun has(key: String): Boolean = key in values

    override fun flag(key: String): Boolean = (values[key] as? MainSavedValue.Flag)?.value ?: false

    override fun whole(key: String, default: Int): Int = (values[key] as? MainSavedValue.Whole)?.value ?: default

    override fun fraction(key: String): Float = (values[key] as? MainSavedValue.Fraction)?.value ?: 0f

    override fun exact(key: String): Double = (values[key] as? MainSavedValue.Exact)?.value ?: 0.0

    override fun text(key: String): String? = (values[key] as? MainSavedValue.Text)?.value

    override fun texts(key: String): List<String>? = (values[key] as? MainSavedValue.Texts)?.value

    override fun bytes(key: String): ByteArray? = (values[key] as? MainSavedValue.Bytes)?.value

    override fun wholes(key: String): IntArray? = (values[key] as? MainSavedValue.Wholes)?.value

    override fun fractions(key: String): FloatArray? = (values[key] as? MainSavedValue.Fractions)?.value
}

internal class FakeRunner(private val calls: MutableList<String>) : MainScreenRunner {
    private val mutableState = MutableStateFlow<PdfOperationState>(PdfOperationState.Idle)
    private var nextId = 0L

    override val state: StateFlow<PdfOperationState> = mutableState

    override var isHolding = false

    var recordsScreens = false

    override fun screenStarted() {
        if (recordsScreens) calls += "screen shown"
    }

    override fun screenStopped() {
        if (recordsScreens) calls += "screen hidden"
    }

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

    override fun discard(id: Long) {
        calls += "discard $id"
        update { it.discard(id) }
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
    private val pendingCells = ArrayDeque<CompletableDeferred<MainListCells>>()

    val pendingReloads: Int
        get() = pendingCells.size

    val started = mutableListOf<MainStart>()
    val reloads = mutableListOf<MainReload>()
    val reads = mutableListOf<Pair<Int, NupConfig>>()
    var arraysRead = MainArraysRead(null, workspaceLeft = true)
    var refusesLaunch = false
    var windows: MainScreenOperations? = null
    var delivers: (PdfOperationKind?) -> Unit = {}
    var progress: () -> MainProgressReading = { MainProgressReading(0, 0) { null } }

    override var hasSourceParts = true
    override val workingText = "Working"
    override val updatingText = "Updating"

    override fun text(text: MainProgressText): String = text.name

    override fun launchChange(start: MainStart): Long? = launch(start)

    fun launch(start: MainStart): Long? {
        calls += "launch ${start.kind}"
        started += start
        return if (refusesLaunch) null else runner.start(start.kind, start.message)
    }

    fun releaseReload(cells: MainListCells = MainListCells.EMPTY) {
        pendingCells.removeFirst().complete(cells)
    }

    private fun shown(): String = windows?.let { " ${it.operationWindow?.text}/${it.updateWindow?.text}/${it.blocked}" }.orEmpty()

    override fun changeOf(result: PdfOperationResult?): MainApplied? = (result as? FakeResult)?.applied

    override fun hideNotification() {
        calls += "hideNotification" + shown()
    }

    override fun showNotification(message: String, percent: Int) {
        calls += "notify $message $percent"
    }

    override fun resetProgress() {
        calls += "resetProgress"
    }

    override fun readProgress(): MainProgressReading = progress()

    override fun acceptProgress() {
        calls += "acceptProgress"
    }

    override fun cancelProgress() {
        calls += "cancelProgress"
    }

    override fun continueProgress(result: PdfOperationResult?) {
        calls += "continueProgress"
    }

    override suspend fun readCells(reload: MainReload, per: Int, layout: NupConfig): MainListCells {
        calls += "reload"
        reloads += reload
        reads += per to layout
        val cells = CompletableDeferred<MainListCells>()
        pendingCells.addLast(cells)
        return cells.await()
    }

    override fun dropCancelCopies() {
        calls += "dropCancelCopies"
    }

    override fun clearWorkspace() {
        calls += "clearWorkspace"
    }

    override fun clearAll() {
        calls += "clearAll"
    }

    override fun cleanupOutput() {
        calls += "cleanupOutput"
    }

    override fun cleanupLeftovers() {
        calls += "cleanupLeftovers"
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
        delivers(kind)
    }
}

internal class FakeListShell(private val calls: MutableList<String>) : MainListShell {
    private class Timer(val due: Long, val order: Int, val block: () -> Unit)

    private val timers = mutableListOf<Timer>()
    private var order = 0
    private var watcher: (() -> Boolean)? = null
    private var scrollRequested = false

    var spot = MainListSpot(3, -12)
    var shown: IntRange? = null

    override var now = 0L
        private set

    val watching: Boolean
        get() = watcher != null

    val waiting: Int
        get() = timers.size

    override fun spot(): MainListSpot = spot

    override fun visible(): IntRange? = shown

    override fun removedAll(count: Int) {
        calls += "list removedAll $count"
        scrollRequested = true
    }

    override fun inserted(count: Int) {
        calls += "list inserted $count"
    }

    override fun removed(slots: List<Int>) {
        calls += "list removed $slots"
    }

    override fun changed(slots: IntRange) {
        calls += "list changed $slots"
    }

    override fun scrollTo(first: Int, offset: Int) {
        calls += "list scrollTo $first $offset"
        scrollRequested = true
    }

    override fun later(block: () -> Unit) {
        timers += Timer(now, order++, block)
    }

    override fun after(delayMs: Long, block: () -> Unit): () -> Unit {
        val timer = Timer(now + delayMs, order++, block)
        timers += timer
        return { timers.remove(timer) }
    }

    override fun watchLayout(laidOut: () -> Boolean): () -> Unit {
        watcher = laidOut
        later { if (!scrollRequested) poll(laidOut) }
        return { if (watcher === laidOut) watcher = null }
    }

    override fun redraw() {
        calls += "list redraw"
        if (!scrollRequested) watcher?.let(::poll)
    }

    override fun arrived(key: String, image: ImageBitmap) {
        calls += "list arrived $key"
    }

    override fun thumbnailsReset() {
        calls += "list thumbnailsReset"
    }

    fun frame() {
        scrollRequested = false
        watcher?.let(::poll)
    }

    private fun poll(laidOut: () -> Boolean) {
        if (watcher === laidOut && laidOut() && watcher === laidOut) watcher = null
    }

    fun runLater() = advance(0)

    fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            val next = timers.filter { it.due <= end }.minWithOrNull(compareBy({ it.due }, { it.order })) ?: break
            timers.remove(next)
            now = next.due
            next.block()
        }
        now = end
    }
}

internal class FakeThumbnail : ImageBitmap {
    override val width: Int = 1
    override val height: Int = 1
    override val colorSpace: ColorSpace = ColorSpaces.Srgb
    override val hasAlpha: Boolean = true
    override val config: ImageBitmapConfig = ImageBitmapConfig.Argb8888

    override fun readPixels(
        buffer: IntArray,
        startX: Int,
        startY: Int,
        width: Int,
        height: Int,
        bufferOffset: Int,
        stride: Int
    ) = Unit

    override fun prepareToDraw() = Unit
}

internal class FakeRenderer(private val calls: MutableList<String>) : MainThumbnailRenderer {
    val images = HashMap<String, ImageBitmap>()
    val pending = LinkedHashSet<String>()
    val failed = HashSet<String>()
    var pendingAsked: (String) -> Unit = {}

    override fun request(key: String, page: Int) {
        calls += "render request $key $page"
        if (key !in pending) failed -= key
        pending += key
    }

    override fun isPending(key: String): Boolean = (key in pending).also { pendingAsked(key) }

    override fun hasFailed(key: String): Boolean = key in failed

    override fun image(key: String): ImageBitmap? = images[key]

    override fun retainOnly(keys: Set<String>) {
        calls += "render retainOnly ${keys.sorted()}"
        pending.retainAll(keys)
    }

    override fun focus(keys: List<String>) {
        calls += "render focus $keys"
        pending.firstOrNull()?.takeIf { it !in keys }?.let(pending::remove)
    }

    override fun cancelAll() {
        calls += "render cancelAll"
        pending.clear()
    }

    override fun closeDocuments() {
        calls += "render closeDocuments"
        pending.clear()
        failed.clear()
    }

    override fun clear() {
        calls += "render clear"
        images.clear()
    }

    override fun shutdown() {
        calls += "render shutdown"
    }

    fun draw(key: String): ImageBitmap {
        pending -= key
        return FakeThumbnail().also { images[key] = it }
    }
}

internal class FakeDialogShell(private val calls: MutableList<String>) : MainDialogShell {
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

    override fun applyTheme(theme: MainTheme) {
        calls += "theme $theme"
    }

    override fun chooseSettingsTarget() {
        calls += "settingsTarget"
    }

    override fun chooseSettingsFile() {
        calls += "settingsFile"
    }
}

internal class FakeStartup(private val calls: MutableList<String>) : MainStartupShell {
    private val savedPages = CompletableDeferred<SavedPages?>()

    var workspace = MainWorkspaceRead(nup = true, parts = true, current = true)
    var workspaceRead: CompletableDeferred<Unit>? = null
    var ready: (suspend () -> Boolean)? = null
    var viewerStarts: () -> Unit = {}
    var reading: CompletableDeferred<Unit>? = null
    var reads: suspend (MainWork, IncomingFiles) -> Unit = { _, _ -> }

    override var ending = false

    override var covered = false

    override suspend fun readFiles(work: MainWork, files: IncomingFiles) {
        calls += "read ${files.name}"
        reading?.await()
        reads(work, files)
    }

    fun arraysArrive(arrays: PageArrays?, shown: PagesShown? = null) {
        savedPages.complete(arrays?.let { SavedPages(it, shown) })
    }

    override suspend fun readSavedPages(): SavedPages? {
        calls += "readSavedPages"
        return savedPages.await()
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

    override fun editedInViewer(path: String) {
        calls += "viewer $path"
        viewerStarts()
    }

    override fun abandonWorkspace(ready: suspend () -> Boolean) {
        calls += "abandonWorkspace"
        this.ready = ready
    }
}

internal class FakeSignatureShell(private val calls: MutableList<String>) : MainSignatureShell {
    val signed = mutableListOf<MainSignRequest>()
    val sizes = HashMap<String, MainImageSize>()
    var files = emptyList<MainSignatureFile>()
    var deletes = true
    var hold: CompletableDeferred<Unit>? = null
    var listing: CompletableDeferred<Unit>? = null
    var starts: (MainSignRequest) -> Unit = {}

    override suspend fun signatures(): List<MainSignatureFile> {
        calls += "list"
        listing?.await()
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

    override fun sign(request: MainSignRequest) {
        calls += "sign ${request.path} ${request.starter}"
        signed += request
        starts(request)
    }
}
