package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import hu.reelee81.reepdf.core.AppSettings
import hu.reelee81.reepdf.core.CropperStart
import hu.reelee81.reepdf.core.MainCropResult
import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.core.MainPlacerResult
import hu.reelee81.reepdf.core.PdfCropRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

class MainViewerRequest(val path: String, val title: String, val page: Int)

class MainCropperRequest(val group: Int, val start: CropperStart)

class MainOpenedPdf(val document: ViewerDocument, val save: suspend (ViewerEditPlan) -> String?)

class MainSignatureImage(val image: ImageBitmap, val release: () -> Unit)

interface MainEditJournal : ViewerEditJournal {
    suspend fun begin(path: String, fresh: Boolean)

    suspend fun read(path: String): ViewerEditJournalRead
}

interface MainOwnShell {
    val settings: AppSettings
    val journal: MainEditJournal
    suspend fun textFonts(): ViewerTextFonts
    suspend fun openPdf(path: String): MainOpenedPdf
    suspend fun openSourcePage(page: Int, quarterTurns: Int): ViewerPageSource
    suspend fun openSheet(group: Int): ViewerPageSource
    suspend fun signatureImage(request: MainPlacerRequest): MainSignatureImage?
    fun leaveFields()
    fun switched(shown: MainOwnScreen?)
    fun tell(text: String)
    fun copy(text: String)
    fun clipboardHasText(): Boolean
    fun clipboardText(): String?
    suspend fun textApps(): List<ViewerTextApp>
    fun openTextApp(app: ViewerTextApp, text: String): Boolean
}

sealed class MainOwnScreen(internal val scope: CoroutineScope) {
    internal abstract val waitingFiles: WaitingFilesNotice

    internal abstract val failure: MainScreenMessage?

    internal abstract fun handleBack(): Boolean

    internal abstract fun onShown()

    internal abstract fun onHidden()

    internal abstract fun trimMemory()

    internal abstract fun saved(): MainOwnSaved

    internal open fun forget() = Unit

    internal abstract fun release()

    internal abstract fun deliver(startup: MainScreenStartup, work: MainOperationShell)
}

class MainOwnViewer internal constructor(
    private val screens: MainOwnScreens,
    private val shell: MainOwnShell,
    scope: CoroutineScope,
    request: MainViewerRequest,
    saved: MainOwnSaved.Viewer?
) : MainOwnScreen(scope), ViewerActions {
    var path = request.path
        private set
    private var edited = saved?.edited == true

    val state = ViewerState(request.title, canEdit = true, scope)

    init {
        val editor = state.editor
        editor.journal = shell.journal
        editor.signatures.attach(SettingsSignatures(shell.settings))
        scope.launch {
            editor.restore(shell.settings.inBackground(EditorSettings::read))
            editor.onSettingsChanged = { changed -> shell.settings.locked { it.write(EditorSettings.values(changed)) } }
        }
        val fonts = scope.async { shell.textFonts() }
        val edits = saved?.let { scope.async { shell.journal.read(path) } }
        state.open(ViewerWait.Reason.OPENING, request.page, saved?.resume, edits?.let { read -> { read.await() } }) {
            editor.textFonts = fonts.await()
            opened(fresh = saved == null)
        }
    }

    override val waitingFiles: WaitingFilesNotice
        get() = state.waitingFiles

    override val failure: MainScreenMessage?
        get() = openFailure(state.openError)

    override fun handleBack(): Boolean = state.isWaiting || state.handleBack()

    override fun onShown() = state.onShown()

    override fun onHidden() = state.onHidden()

    override fun trimMemory() = state.trimMemory()

    override fun saved() = MainOwnSaved.Viewer(MainViewerRequest(path, state.title, state.currentPage), edited, state.resumeState())

    override fun forget() {
        state.editor.journal = null
        shell.journal.discard()
    }

    override fun release() {
        state.editor.journal = null
        state.close()
    }

    override fun deliver(startup: MainScreenStartup, work: MainOperationShell) {
        if (edited) startup.viewerArrived(path) else work.cleanupLeftovers()
    }

    override fun onBack() = screens.back()

    override fun onCancelWait() = screens.close(this)

    override fun onCopy(text: String) = shell.copy(text)

    override fun clipboardHasText(): Boolean = shell.clipboardHasText()

    override fun clipboardText(): String? = shell.clipboardText()

    override suspend fun textApps(): List<ViewerTextApp> = shell.textApps()

    override fun openTextApp(app: ViewerTextApp, text: String): Boolean = shell.openTextApp(app, text)

    override fun onMessage(text: String) = shell.tell(text)

    private suspend fun opened(fresh: Boolean): ViewerDocument {
        shell.journal.begin(path, fresh)
        val pdf = shell.openPdf(path)
        state.editSaver = { plan -> save(pdf, plan) }
        return pdf.document
    }

    private suspend fun save(pdf: MainOpenedPdf, plan: ViewerEditPlan): ViewerEditSaveResult = try {
        val written = pdf.save(plan)
        if (written == null) {
            ViewerEditSaveResult.Unchanged
        } else {
            path = written
            edited = true
            ViewerEditSaveResult.Saved { opened(fresh = false) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ViewerEditSaveResult.Failed(e.message ?: e::class.simpleName.orEmpty())
    }
}

class MainOwnCropper internal constructor(
    private val screens: MainOwnScreens,
    private val shell: MainOwnShell,
    scope: CoroutineScope,
    val request: MainCropperRequest,
    saved: MainOwnSaved.Cropper?
) : MainOwnScreen(scope), PageCropperActions {
    private var accepted = false

    val state: PageCropperState

    init {
        val start = request.start
        state = PageCropperState(PageCropperSpec(start.frame[0], start.frame[1], start.frame[2], start.frame[3], start.allPages, PdfCropRect.MIN_SIZE), scope)
        saved?.let { state.resume(it.frame[0], it.frame[1], it.frame[2], it.frame[3], it.allPages, it.asking, it.spot) }
        state.open { shell.openSourcePage(start.firstPage, start.quarterTurns) }
    }

    override val waitingFiles: WaitingFilesNotice
        get() = state.waitingFiles

    override val failure: MainScreenMessage?
        get() = openFailure(state.openError)

    override fun handleBack(): Boolean = state.handleBack()

    override fun onShown() = state.onShown()

    override fun onHidden() = state.onHidden()

    override fun trimMemory() = state.trimMemory()

    override fun saved() = MainOwnSaved.Cropper(request, frame(), state.allPages, state.asking, state.surface.spot)

    override fun release() = state.close()

    override fun deliver(startup: MainScreenStartup, work: MainOperationShell) =
        startup.cropArrived(MainCropResult(request.group, request.start.quarterTurns, state.allPages, if (accepted) frame() else null))

    override fun onBack() = screens.back()

    override fun onSave() {
        if (!state.isReady) return
        accepted = true
        screens.close(this)
    }

    override fun onDiscard() = screens.close(this)

    override fun onMessage(text: String) = shell.tell(text)

    private fun frame(): FloatArray = state.frame.let { floatArrayOf(it.left, it.top, it.right, it.bottom) }
}

class MainOwnPlacer internal constructor(
    private val screens: MainOwnScreens,
    private val shell: MainOwnShell,
    scope: CoroutineScope,
    val request: MainPlacerRequest,
    saved: MainOwnSaved.Placer?
) : MainOwnScreen(scope), SignaturePlacerActions {
    private var accepted = false
    private var image: MainSignatureImage? = null
    private var imageFailed by mutableStateOf(false)

    val state = SignaturePlacerState(
        SignaturePlacerSpec(
            pageWidthMm = request.pageWidthMm,
            pageHeightMm = request.pageHeightMm,
            signatureWidthMm = request.signatureWidthMm,
            signatureHeightMm = request.signatureHeightMm,
            maxXMm = request.maxXMm,
            maxYMm = request.maxYMm,
            startXMm = request.startXMm,
            startYMm = request.startYMm
        ),
        scope
    )

    init {
        saved?.let { state.resume(it.xMm, it.yMm, it.asking, it.spot) }
        state.open { shell.openSheet(request.group) }
        scope.launch {
            val found = shell.signatureImage(request)
            image = found
            state.signature = found?.image
            imageFailed = found == null
        }
    }

    override val waitingFiles: WaitingFilesNotice
        get() = state.waitingFiles

    override val failure: MainScreenMessage?
        get() = openFailure(state.openError) ?: MainScreenMessage.SignatureImageInvalid.takeIf { imageFailed }

    override fun handleBack(): Boolean = state.handleBack()

    override fun onShown() = state.onShown()

    override fun onHidden() = state.onHidden()

    override fun trimMemory() = state.trimMemory()

    override fun saved() = MainOwnSaved.Placer(request, state.xMm, state.yMm, state.asking, state.surface.spot)

    override fun release() {
        state.close()
        state.signature = null
        image?.release()
        image = null
    }

    override fun deliver(startup: MainScreenStartup, work: MainOperationShell) = startup.placerArrived(
        MainPlacerResult(
            saved = accepted,
            xMm = if (accepted) state.xMm else 0f,
            yMm = if (accepted) state.yMm else 0f,
            signaturePath = request.path,
            dpiIndex = request.dpiIndex,
            scanEffect = request.scanEffect,
            grayscale = request.grayscale
        )
    )

    override fun onBack() = screens.back()

    override fun onSave() {
        if (!state.isReady) return
        accepted = true
        screens.close(this)
    }

    override fun onDiscard() = screens.close(this)

    override fun onMessage(text: String) = shell.tell(text)
}

private fun openFailure(error: String?): MainScreenMessage? = error?.let { MainScreenMessage.OperationFailed(MainFailure.OPEN, it) }
