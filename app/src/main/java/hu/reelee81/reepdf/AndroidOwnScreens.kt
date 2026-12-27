package hu.reelee81.reepdf

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.WorkerThread
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import hu.reelee81.reepdf.core.AppSettings
import hu.reelee81.reepdf.core.PageBatch
import hu.reelee81.reepdf.core.SignatureGeometry
import hu.reelee81.reepdf.operations.WorkFolder
import hu.reelee81.reepdf.operations.errorsAsFailures
import hu.reelee81.reepdf.pdf.PdfMarkSave
import hu.reelee81.reepdf.pdf.PdfPageView
import hu.reelee81.reepdf.pdf.PdfSourceParts
import hu.reelee81.reepdf.pdf.ProgressTracker
import hu.reelee81.reepdf.viewer.MainEditJournal
import hu.reelee81.reepdf.viewer.MainOpenedPdf
import hu.reelee81.reepdf.viewer.MainOwnScreen
import hu.reelee81.reepdf.viewer.MainOwnShell
import hu.reelee81.reepdf.viewer.MainOwnViewer
import hu.reelee81.reepdf.viewer.MainPlacerRequest
import hu.reelee81.reepdf.viewer.MainSignatureImage
import hu.reelee81.reepdf.viewer.ViewerEditPlan
import hu.reelee81.reepdf.viewer.ViewerPageSource
import hu.reelee81.reepdf.viewer.ViewerState
import hu.reelee81.reepdf.viewer.ViewerTextApp
import hu.reelee81.reepdf.viewer.ViewerTextFonts
import hu.reelee81.reepdf.viewer.ViewerViewport
import hu.reelee81.reepdf.viewer.ViewerWait
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AndroidOwnScreens(
    private val screen: AppCompatActivity,
    private val folder: () -> WorkFolder,
    private val leaveField: () -> Unit,
    private val applyBars: () -> Unit
) : MainOwnShell {
    private lateinit var frame: FrameLayout
    private val apps = AndroidTextApps(screen)
    private val fonts by lazy { AndroidTextFonts(screen.applicationContext.resources) }
    private var viewer: ViewerState? = null
    private var waits: Job? = null
    private var serviceJob: Job? = null
    private var serviceCaption: String? = null
    private var serviceProgress = PdfProcessingForegroundService.PROGRESS_NONE
    private var accessibility: AccessibilityManager? = null
    private val touchExploration = AccessibilityManager.TouchExplorationStateChangeListener { enabled -> viewer?.readsPageTexts = enabled }

    override val settings: AppSettings
        get() = AndroidSettings.of(screen)

    override val journal: MainEditJournal
        get() = AndroidEditJournal.of(screen)

    fun follow(frame: FrameLayout) {
        this.frame = frame
        ViewCompat.setOnApplyWindowInsetsListener(frame) { view, insets ->
            val applied = ViewCompat.onApplyWindowInsets(view, insets)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) updateKeyboardCover(insets)
            updateBottomGap()
            applied
        }
        frame.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBottomGap() }
        accessibility = screen.getSystemService(AccessibilityManager::class.java)?.also { it.addTouchExplorationStateChangeListener(touchExploration) }
    }

    fun decorInsetsApplied(insets: WindowInsetsCompat) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) updateKeyboardCover(insets)
    }

    fun resumed() {
        serviceCaption?.let { PdfProcessingForegroundService.startIfNotRunning(screen, it, serviceProgress) }
    }

    fun destroyed() {
        accessibility?.removeTouchExplorationStateChangeListener(touchExploration)
        accessibility = null
        stopService()
    }

    override fun switched(shown: MainOwnScreen?) {
        val opened = (shown as? MainOwnViewer)?.state
        screen.window.setSoftInputMode(if (opened == null) MAIN_KEYBOARD else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        applyBars()
        waits?.cancel()
        stopService()
        viewer = opened
        if (opened == null) return
        opened.readsPageTexts = accessibility?.isTouchExplorationEnabled == true
        ViewCompat.getRootWindowInsets(frame)?.let(::updateKeyboardCover)
        updateBottomGap()
        waits = screen.lifecycleScope.launch {
            snapshotFlow { opened.waitRevealed to opened.waitReason }.collect { (revealed, reason) -> updateService(revealed, reason) }
        }
    }

    override fun leaveFields() = leaveField()

    override suspend fun textFonts(): ViewerTextFonts = withContext(Dispatchers.IO) { fonts.preloaded() }

    override suspend fun openPdf(path: String): MainOpenedPdf {
        val document = AndroidViewerDocument.open(path)
        return MainOpenedPdf(document) { plan -> saveEdits(document, plan) }
    }

    override suspend fun openSourcePage(page: Int, quarterTurns: Int): ViewerPageSource {
        val (location, view) = withContext(Dispatchers.IO) {
            val parts = PdfSourceParts.open(folder().source)
            require(page in 0 until parts.total) { "Page ${page + 1} is outside 1..${parts.total}" }
            val location = parts.locate(page)
            location to PdfPageView.read(location.file, location.page, quarterTurns)
        }
        return AndroidSinglePage.open(location.file.absolutePath, location.page, view)
    }

    override suspend fun openSheet(group: Int): ViewerPageSource = AndroidSinglePage.open(folder().nup.absolutePath, group)

    override suspend fun signatureImage(request: MainPlacerRequest): MainSignatureImage? {
        val metrics = screen.resources.displayMetrics
        val screenSide = max(metrics.widthPixels, metrics.heightPixels)
        val bitmap = withContext(Dispatchers.IO) { decode(request, screenSide) } ?: return null
        return MainSignatureImage(bitmap.asImageBitmap(), bitmap::recycle)
    }

    override fun tell(text: String) {
        Toast.makeText(screen, text, Toast.LENGTH_LONG).show()
    }

    override fun copy(text: String) {
        val clipboard = screen.getSystemService(ClipboardManager::class.java) ?: return
        ClipData.newPlainText(screen.getString(R.string.pdf_clipboard_label), text).let(clipboard::setPrimaryClip)
    }

    override fun clipboardHasText(): Boolean =
        screen.getSystemService(ClipboardManager::class.java)?.primaryClipDescription?.hasMimeType("text/*") == true

    override fun clipboardText(): String? {
        val clip = screen.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
        return if (clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
    }

    override suspend fun textApps(): List<ViewerTextApp> = apps.list()

    override fun openTextApp(app: ViewerTextApp, text: String): Boolean =
        screen.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && apps.open(app, text)

    private suspend fun saveEdits(document: AndroidViewerDocument, plan: ViewerEditPlan): String? {
        val marks = withContext(Dispatchers.IO) { document.markPlan(plan) }
        val output = withContext(Dispatchers.IO) { folder().newEdited() }
        var written = false
        try {
            written = withContext(Dispatchers.IO) {
                val tracker = ProgressTracker { System.currentTimeMillis() }
                errorsAsFailures({ screen.getString(R.string.out_of_memory) }) {
                    PdfMarkSave.write(File(document.path), output, marks, PageBatch.PAGES, tracker::stage, fonts) { ensureActive() }
                }
            }
        } finally {
            if (!written) withContext(NonCancellable + Dispatchers.IO) { output.delete() }
        }
        return if (written) output.absolutePath else null
    }

    @WorkerThread
    private fun decode(request: MainPlacerRequest, screenSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(request.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val width = max(1, ceil(screenSide * ViewerViewport.DOUBLE_TAP_FIT_FACTOR * request.signatureWidthMm / request.pageWidthMm).toInt())
        val height = max(1, ceil(width * bounds.outHeight.toFloat() / bounds.outWidth).toInt())
        val sample = SignatureGeometry.sampleSize(bounds.outWidth, bounds.outHeight, width, height)
        return BitmapFactory.decodeFile(request.path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })
    }

    private fun updateKeyboardCover(insets: WindowInsetsCompat) {
        val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        viewer?.keyboardCover = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            (keyboard - frame.paddingBottom).coerceAtLeast(0)
        } else {
            SystemBarsCompat.keyboardAboveNavigation(keyboard, insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
        }
    }

    private fun updateBottomGap() {
        val opened = viewer ?: return
        val insets = ViewCompat.getRootWindowInsets(frame) ?: return
        val buttons = insets.getInsets(WindowInsetsCompat.Type.tappableElement())
        opened.bottomGap = SystemBarsCompat.needsGestureGap(Build.VERSION.SDK_INT, buttons.left, buttons.bottom, buttons.right)
    }

    private fun updateService(revealed: Boolean, reason: ViewerWait.Reason?) {
        serviceJob?.cancel()
        if (!revealed) {
            stopService()
            return
        }
        val caption = screen.getString(
            when (reason) {
                ViewerWait.Reason.SAVING_EDITS -> R.string.pdf_edits_saving
                ViewerWait.Reason.OPENING_EDITED -> R.string.pdf_wait_reading_edited_pages
                else -> R.string.pdf_wait_reading_pages
            }
        )
        if (serviceCaption != caption) {
            serviceCaption = caption
            serviceProgress = PdfProcessingForegroundService.PROGRESS_NONE
            PdfProcessingForegroundService.start(screen, caption)
        }
        serviceJob = screen.lifecycleScope.launch {
            delay((NOTIFICATION_PROGRESS_MS - ViewerWait.REVEAL_MS).milliseconds)
            serviceProgress = PdfProcessingForegroundService.PROGRESS_INDETERMINATE
            PdfProcessingForegroundService.start(screen, caption, PdfProcessingForegroundService.PROGRESS_INDETERMINATE)
        }
    }

    private fun stopService() {
        serviceJob?.cancel()
        if (serviceCaption == null) return
        serviceCaption = null
        PdfProcessingForegroundService.stop(screen)
    }

    private companion object {
        const val NOTIFICATION_PROGRESS_MS = 5_000L
        const val MAIN_KEYBOARD = WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
    }
}
