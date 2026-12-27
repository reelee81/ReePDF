package hu.reelee81.reepdf

import android.Manifest
import android.app.UiModeManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Build.VERSION_CODES
import android.os.Bundle
import android.os.LocaleList
import android.os.Looper
import android.os.StrictMode
import android.os.SystemClock
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.WindowMetricsCalculator
import com.itextpdf.io.image.ImageDataFactory
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import hu.reelee81.reepdf.core.AppSettings
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainProgressText
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainTheme
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.operations.ExternalFile
import hu.reelee81.reepdf.operations.HostRunner
import hu.reelee81.reepdf.operations.OperationHost
import hu.reelee81.reepdf.operations.OperationPlatform
import hu.reelee81.reepdf.operations.OperationText
import hu.reelee81.reepdf.operations.ScreenOperations
import hu.reelee81.reepdf.pdf.PdfIo
import hu.reelee81.reepdf.viewer.MainDialogShell
import hu.reelee81.reepdf.viewer.MainImageSize
import hu.reelee81.reepdf.viewer.MainListPlatform
import hu.reelee81.reepdf.viewer.MainListView
import hu.reelee81.reepdf.viewer.MainOperationCommon
import hu.reelee81.reepdf.viewer.MainOperationShell
import hu.reelee81.reepdf.viewer.MainRootView
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainScreenSettings
import hu.reelee81.reepdf.viewer.MainScreenShell
import hu.reelee81.reepdf.viewer.MainScreenState
import hu.reelee81.reepdf.viewer.MainSignatureCommon
import hu.reelee81.reepdf.viewer.MainSignatureShell
import hu.reelee81.reepdf.viewer.MainStartupCommon
import hu.reelee81.reepdf.viewer.MainStartupShell
import hu.reelee81.reepdf.viewer.MainTick
import hu.reelee81.reepdf.viewer.MainPanelPlaces
import hu.reelee81.reepdf.viewer.SettingsProfiles
import hu.reelee81.reepdf.viewer.mainScreenView
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private companion object {
        private const val STATE_ORIENTATION_PREVIOUS = "state_orientation_previous"
        private const val STATE_ORIENTATION_FIXED = "state_orientation_fixed"

        private val sessions = AtomicInteger()
    }

    private val host: OperationHost by lazy { PdfOperations.of(this) }
    internal val operations: ScreenOperations by lazy {
        ScreenOperations(host, operationPlatform, File(File(applicationInfo.dataDir, "files"), "Signatures"), { screenShell.tell(it) }) { screen }
    }
    private val settings: AppSettings by lazy { AndroidSettings.of(this) }
    private val task = AndroidTask(this)
    private var session = 0

    private lateinit var frame: FrameLayout
    private lateinit var locales: LocaleList

    private var restoreKeyboardField: MainField? = null
    internal val panelPlaces = MainPanelPlaces()
    internal val mainRoot = MainRootView()

    private val touches =
        MainTouchFilter({ screen.own }, { screen.list.dragging }, { screen.fingerUp() }, ::dispatchOwnerTouch) { super.dispatchTouchEvent(it) }

    internal val hasFinger: Boolean
        get() = touches.isDown
    private var passwordOverlayOwnsSecureFlag = false
    private var orientationLockPrevRequested: Int? = null
    private var orientationLockFixed = ActivityInfo.SCREEN_ORIENTATION_LOCKED

    @Volatile private var deferOrientationUnlockUntilThumbnailsReady: Boolean = false
    @Volatile private var deferredOrientationUnlockRequested: Boolean = false

    private val progressTicker = object : Runnable {
        override fun run() {
            if (renderProgress()) frame.postDelayed(this, OperationHost.PROGRESS_TICK_MS)
        }
    }

    private val workspaceFilesCheck = Runnable { screen.startup.checkWorkspace() }

    private val screenSettings: MainScreenSettings = object : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = settings.locked(block)
    }

    private val screenShell: MainScreenShell = object : MainScreenShell {
        override val templates: FileNameTemplates
            get() = fileNameTemplates()

        override val languages: List<FileNameTemplates>
            get() = defaultFileNameTemplatesOfAllLanguages()

        override val hasWorkFile: Boolean
            get() = operations.hasWorkFile

        override fun clearFocus(fields: List<MainField>) {
            if (panelPlaces.focused !in fields) return
            hideKeyboard()
            leavePanelField()
        }

        override fun chooseFile() = launchSelectPdf()

        override fun tell(message: MainScreenMessage) {
            when (message) {
                MainScreenMessage.ProfileSaved ->
                    Toast.makeText(this@MainActivity, getString(R.string.settings_saved), Toast.LENGTH_SHORT).show()
                is MainScreenMessage.ProfileSaveFailed ->
                    Toast.makeText(this@MainActivity, getString(R.string.msg_prefs_save_failed, message.reason), Toast.LENGTH_LONG).show()
                is MainScreenMessage.ProfileLoadFailed ->
                    Toast.makeText(this@MainActivity, getString(R.string.msg_prefs_load_failed, message.reason), Toast.LENGTH_LONG).show()
                MainScreenMessage.SettingsFileSaved ->
                    Toast.makeText(this@MainActivity, getString(R.string.msg_prefs_saved_success), Toast.LENGTH_LONG).show()
                MainScreenMessage.SettingsFileLoaded ->
                    Toast.makeText(this@MainActivity, getString(R.string.msg_prefs_loaded_success), Toast.LENGTH_LONG).show()
                MainScreenMessage.SettingsFileForeign -> settingsRefused(getString(R.string.error_invalid_prefs_file))
                MainScreenMessage.SettingsFileDamaged -> settingsRefused(getString(R.string.error_damaged_prefs_file))
                MainScreenMessage.SettingsFileTooLarge -> settingsRefused(getString(R.string.error_prefs_file_too_large))
                is MainScreenMessage.SettingsFileWrongValue -> settingsRefused(getString(R.string.error_invalid_prefs_value, message.key))
                MainScreenMessage.SelectAPage ->
                    Toast.makeText(this@MainActivity, getString(R.string.select_a_page), Toast.LENGTH_SHORT).show()
                is MainScreenMessage.OperationFailed ->
                    Toast.makeText(this@MainActivity, getString(failureText(message.failure), message.reason), Toast.LENGTH_LONG).show()
                MainScreenMessage.PdfSaved ->
                    Toast.makeText(this@MainActivity, getString(R.string.pdf_saved_successfully), Toast.LENGTH_LONG).show()
                MainScreenMessage.WorkspaceCleared ->
                    Toast.makeText(this@MainActivity, getString(R.string.workspace_files_cleared), Toast.LENGTH_LONG).show()
                MainScreenMessage.EnterValue0To100 ->
                    Toast.makeText(this@MainActivity, getString(R.string.enter_value_0_100), Toast.LENGTH_LONG).show()
                MainScreenMessage.SignatureImageInvalid ->
                    Toast.makeText(this@MainActivity, getString(R.string.signature_image_invalid), Toast.LENGTH_LONG).show()
                MainScreenMessage.TemporaryPdfNotFound ->
                    Toast.makeText(this@MainActivity, getString(R.string.temporary_pdf_not_found), Toast.LENGTH_LONG).show()
                MainScreenMessage.SignatureDeleteFailed ->
                    Toast.makeText(this@MainActivity, getString(R.string.failed_to_delete_signature), Toast.LENGTH_SHORT).show()
                is MainScreenMessage.SignatureCopyFailed ->
                    Toast.makeText(this@MainActivity, getString(R.string.error_copying_signature_with_msg, message.reason), Toast.LENGTH_LONG).show()
                MainScreenMessage.UnsupportedImage ->
                    Toast.makeText(this@MainActivity, getString(R.string.unsupported_image), Toast.LENGTH_LONG).show()
            }
        }

        private fun settingsRefused(reason: String) =
            Toast.makeText(this@MainActivity, getString(R.string.msg_prefs_load_failed, reason), Toast.LENGTH_LONG).show()
    }

    private val screenProfiles = SettingsProfiles({ settings }, screenShell)

    private val operationPlatform = object : OperationPlatform {
        override fun text(text: OperationText): String = getString(operationText(text))

        override fun external(address: String): ExternalFile = AndroidExternalFile(this@MainActivity, address.toUri())

        override fun imageSize(image: File): MainImageSize {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(image.absolutePath, opts)
            return MainImageSize(opts.outWidth, opts.outHeight)
        }

        override fun pngToPdf(image: File, target: File, size: MainImageSize) = createPdfFromPngTiled(image, target, size.width, size.height)

        override suspend fun awaitWindow() {
            val decor = window?.decorView
            val isWarmStart = try { decor?.isShown == true && hasWindowFocus() } catch (_: Exception) { false }
            if (!isWarmStart && decor != null) suspendCancellableCoroutine { posted -> decor.post { posted.resume(Unit) } }
        }

        override fun print(file: File, done: () -> Unit) {
            val printManager = getSystemService(PrintManager::class.java)
            if (printManager == null) {
                done()
                Toast.makeText(this@MainActivity, getString(R.string.print_service_not_available), Toast.LENGTH_LONG).show()
                return
            }

            val adapter = PdfDocumentAdapter(file.absolutePath, file.name, done)
            printManager.print(file.name, adapter, PrintAttributes.Builder().build())
        }

        override suspend fun share(file: File): Boolean {
            val uri = withContext(Dispatchers.IO) {
                FileProvider.getUriForFile(this@MainActivity, "$packageName.provider", file)
            }
            return sharePdfWithViewOptions(uri, file.name)
        }

        override fun askSaveLocation(name: String) {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/pdf"
                putExtra(Intent.EXTRA_TITLE, name)
            }
            saveDocumentLauncher.launch(intent)
        }
    }

    private val screenWork: MainOperationShell by lazy { OperationShell() }

    private inner class OperationShell : MainOperationShell, MainOperationCommon by operations {
        override val workingText: String
            get() = getString(R.string.in_progress_my)

        override val updatingText: String
            get() = getString(R.string.in_progress_ui)

        override fun text(text: MainProgressText): String = getString(progressText(text))

        override fun showOperationWindow() {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        override fun hideWindows() = hideProgressPanels()

        override fun hideUpdateWindow() = hideUpdatePanel()

        override fun showNotification(message: String, percent: Int) {
            val decor = window.decorView
            if (decor.isAttachedToWindow) {
                PdfProcessingForegroundService.start(this@MainActivity, message, percent)
            } else {
                decor.post { if (screen.operations.progressShown) PdfProcessingForegroundService.start(this@MainActivity, message, percent) }
            }
        }

        override fun resetProgress() {
            operations.progressTracker.reset()
            frame.removeCallbacks(progressTicker)
            frame.postDelayed(progressTicker, OperationHost.PROGRESS_TICK_MS)
        }

        override fun lockOrientation() = lockScreenOrientation()

        override fun unlockOrientation() = unlockScreenOrientation()

        override fun holdUnlock(): Boolean {
            val holds = orientationLockPrevRequested != null
            if (holds) {
                deferOrientationUnlockUntilThumbnailsReady = true
                deferredOrientationUnlockRequested = false
            }
            return holds
        }

        override fun endUnlockHold() {
            deferOrientationUnlockUntilThumbnailsReady = false
        }

        override fun unlockIfAsked() {
            if (!deferredOrientationUnlockRequested) return
            deferredOrientationUnlockRequested = false
            unlockScreenOrientation()
        }
    }

    private val screenStartup: MainStartupShell by lazy { StartupShell() }

    private inner class StartupShell : MainStartupShell, MainStartupCommon by operations {
        override val ending: Boolean
            get() = isFinishing || isDestroyed

        override val covered: Boolean
            get() = task.isCovered

        override fun observe() = observeOperations()

        override fun scrollRoot(y: Int) = mainRoot.scrollTo(y)
    }

    private val screenDialogs: MainDialogShell = object : MainDialogShell {
        override fun passwordWindow(shown: Boolean) {
            if (shown) securePasswordWindow() else releasePasswordWindow()
        }

        override fun exitApp() = task.close()

        override fun openBatterySettings() {
            try {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
                startActivity(intent)
            } catch (_: Exception) {

            }
        }

        override fun openNotificationSettings() {
            try {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                startActivity(intent)
            } catch (_: Exception) {
                try {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null)
                    )
                    startActivity(intent)
                } catch (_: Exception) {

                }
            }
        }

        override fun openLink(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, getString(R.string.no_app_can_open_link), Toast.LENGTH_SHORT).show()
            }
        }

        override fun writeEmail(address: String) {
            try {
                startActivity(Intent(Intent.ACTION_SENDTO, "mailto:$address".toUri()))
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, getString(R.string.no_email_app), Toast.LENGTH_SHORT).show()
            }
        }

        override fun applyTheme(theme: MainTheme) = showTheme(theme)

        override fun chooseSettingsTarget() = launchSaveSettings()

        override fun chooseSettingsFile() = launchLoadSettings()
    }

    private val screenSignatures: MainSignatureShell by lazy { SignatureShell() }

    private inner class SignatureShell : MainSignatureShell, MainSignatureCommon by operations {
        override fun pickNew() {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/png"
            }
            signaturePickerLauncher.launch(intent)
        }
    }

    internal val listView = MainListView(object : MainListPlatform {
        override val now: Long
            get() = SystemClock.elapsedRealtime()

        override fun later(block: () -> Unit) {
            frame.post(block)
        }

        override fun after(delayMs: Long, block: () -> Unit): () -> Unit {
            val action = Runnable(block)
            frame.postDelayed(action, delayMs)
            return { frame.removeCallbacks(action) }
        }

        override fun redraw() = frame.invalidate()
    })

    private val thumbnailRenderer = AndroidThumbnails({ host.folder.nup.absolutePath }, { resources.displayMetrics.density }) { key, image ->
        screen.thumbnails.finished(key, image)
    }

    private val ownScreens = AndroidOwnScreens(this, { host.folder }, ::leaveFields, ::applySystemBars)

    internal val screen: MainScreenState by lazy {
        MainScreenState(
            lifecycleScope, screenSettings, screenProfiles, screenShell, HostRunner(host.runner), screenWork, screenStartup, host.stateBackup, screenDialogs,
            screenSignatures, ownScreens, listView, thumbnailRenderer, BuildConfig.VERSION_NAME
        )
    }

    internal val orientationLocked: Boolean
        get() = orientationLockPrevRequested != null

    private inner class AwayLauncher(onAnswer: (ActivityResult) -> Unit) {
        private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            screen.away.answered()
            onAnswer(result)
        }

        fun launch(intent: Intent) {
            screen.away.open { launcher.launch(intent) }
        }
    }

    private val savePrefsLauncher = AwayLauncher { result -> result.address()?.let(operations::settingsTargetChosen) }

    private val loadPrefsLauncher = AwayLauncher { result -> result.address()?.let(operations::settingsFileChosen) }

    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val pdfPickerLauncher = AwayLauncher { result -> result.address()?.let(operations::fileChosen) }

    private val signaturePickerLauncher = AwayLauncher { result -> result.address()?.let(operations::signatureChosen) }

    private val saveDocumentLauncher = AwayLauncher { result -> operations.saveTargetChosen(result.address()) }

    private fun ActivityResult.address(): String? = data?.data?.takeIf { resultCode == RESULT_OK }?.toString()

    private val serviceScreen = PdfProcessingForegroundService.screen()

    override fun onCreate(savedInstanceState: Bundle?) {

        serviceScreen.show()
        session = if (savedInstanceState == null) sessions.incrementAndGet() else sessions.get()
        if (savedInstanceState == null) {
            screen.operations.freshStart()
        }

        showTheme(settings.locked(MainSettings::theme))

        super.onCreate(savedInstanceState)
        FrameAfterReturn.follow(this)
        LateConfiguration.follow(this)

        PdfProcessingNotifications.createChannelIfNeeded(this)

        // START Alternative DEBUG mode check
        val isDebug = try {
            (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        } catch (_: Exception) {
            false
        }

        if (isDebug) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectAll()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectLeakedRegistrationObjects()
                    .penaltyLog()
                    .build()
            )
        }
        // STOP Alternative DEBUG mode check

        locales = resources.configuration.locales
        frame = FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(
                mainScreenView(
                    this@MainActivity, screen, mainRoot, listView, panelPlaces, operations, operations, R.dimen.dp_9999_main, R.dimen.dp_9999_main_gap
                )
            )
        }
        setContentView(frame)
        ownScreens.follow(frame)
        frame.post {
            Looper.myQueue().addIdleHandler {
                if (!isDestroyed) mainRoot.prepareLayer()
                false
            }
        }

        watchFreeArea()

        applySystemBars()

        screenProfiles.localizeTemplates()
        screen.fields.loadCurrent()

        frame.post { screen.thumbnails.requestFirst() }

        if (savedInstanceState == null) receiveShared(intent)
        intent = Intent()

        savedInstanceState?.let(::adoptOrientationLock)
        screen.restore(savedInstanceState?.mainWindow())

        if (savedInstanceState == null) {
            requestNotificationPermissionIfNeeded()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = screen.back()
        })
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBars()

        val current = resources.configuration.locales
        if (current == locales) return
        locales = current
        PdfProcessingNotifications.createChannelIfNeeded(this)
        screen.fields.languageChanged()
        lifecycleScope.launch { settings.inBackground { screenProfiles.localizeTemplates() } }
    }

    private fun applySystemBars() {
        val own = screen.own.isOpen
        SystemBarsCompat.applyBars(this, if (own) R.color.pdf_viewer_sb_bg_color else R.color.app_background_color) {
            onApplyThemeResource(resources.newTheme(), if (own) R.style.Theme_ReePDF_PdfViewer else R.style.Theme_ReePDF, false)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val spot = if (::frame.isInitialized) {
            val list = listView.spot()
            MainScreenSaved.Spot(list.first ?: MainScreenSaved.NO_POSITION, list.offset, mainRoot.scrolled)
        } else {
            null
        }
        outState.putMainWindow(screen.saved(spot))
        orientationLockPrevRequested?.let {
            outState.putInt(STATE_ORIENTATION_PREVIOUS, it)
            outState.putInt(STATE_ORIENTATION_FIXED, orientationLockFixed)
        }
    }

    private fun adoptOrientationLock(saved: Bundle) {
        if (!saved.containsKey(STATE_ORIENTATION_PREVIOUS)) return
        val fixed = saved.getInt(STATE_ORIENTATION_FIXED, ActivityInfo.SCREEN_ORIENTATION_LOCKED)
        val requested = requestedOrientation
        if (requested != ActivityInfo.SCREEN_ORIENTATION_LOCKED && requested != fixed) return
        orientationLockPrevRequested = saved.getInt(STATE_ORIENTATION_PREVIOUS)
        orientationLockFixed = fixed
    }

    private fun currentFixedOrientation(): Int? {
        if (window.peekDecorView()?.isAttachedToWindow != true) return null
        val bounds = WindowMetricsCalculator.getOrCreate().computeMaximumWindowMetrics(this).bounds
        return OrientationLock.fixed(ContextCompat.getDisplayOrDefault(this).rotation, bounds.width(), bounds.height())
    }

    private fun lockScreenOrientation() {
        if (screen.dialogs.isOpen(MainDialog.PASSWORD)) return
        if (orientationLockPrevRequested != null) return

        val requested = requestedOrientation
        orientationLockPrevRequested =
            if (requested == ActivityInfo.SCREEN_ORIENTATION_LOCKED) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else requested
        orientationLockFixed = currentFixedOrientation() ?: ActivityInfo.SCREEN_ORIENTATION_LOCKED
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
    }

    private fun unlockScreenOrientation() {

        if (deferOrientationUnlockUntilThumbnailsReady) {
            deferredOrientationUnlockRequested = true
            return
        }

        val prev = orientationLockPrevRequested ?: return
        orientationLockPrevRequested = null
        requestedOrientation = prev
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveShared(intent)
        setIntent(Intent())
    }

    private fun receiveShared(intent: Intent) {
        intent.sharedFiles()?.let(screen.works::receive)
    }

    private fun leaveFocusedField(ev: MotionEvent): Boolean {
        val box = panelPlaces.focused?.let(panelPlaces::fieldOnScreen) ?: return false
        if (box.contains(Offset(ev.rawX, ev.rawY))) return false
        hideKeyboard()
        leavePanelField()
        return true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = touches.dispatch(ev)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_MENU || screen.own.isOpen) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) screen.menu.keyPressed()
        return true
    }

    private fun dispatchOwnerTouch(ev: MotionEvent): Boolean {
        if (screen.dialogs.isOpen(MainDialog.PASSWORD)) {
            if (ev.action == MotionEvent.ACTION_DOWN) screen.fingerDown()
            return super.dispatchTouchEvent(ev)
        }

        if (ev.action == MotionEvent.ACTION_DOWN) {
            val left = leaveFocusedField(ev)
            screen.fingerDown()
            if (left) return true
        }

        val leaving = if (ev.action == MotionEvent.ACTION_UP) {
            panelPlaces.focused?.takeIf { field -> panelPlaces.fieldOnScreen(field)?.contains(Offset(ev.rawX, ev.rawY)) == false }
        } else {
            null
        }

        val handled = super.dispatchTouchEvent(ev)

        leaving?.let { field ->
            window?.decorView?.post {
                hideKeyboard()
                if (panelPlaces.focused == field) leavePanelField()
            }
        }

        return handled
    }

    private fun leaveFields() {
        hideKeyboard()
        leavePanelField()
    }

    private fun leavePanelField() {
        val root = findViewById<View>(android.R.id.content) ?: return
        val focusable = root.isFocusableInTouchMode
        root.isFocusableInTouchMode = true
        root.requestFocus()
        root.post { root.isFocusableInTouchMode = focusable }
    }

    private fun hideKeyboard() {
        val token = window?.decorView?.windowToken ?: return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(token, 0)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)

        if (!screen.own.isOpen) window?.decorView?.post(::leaveFields)
    }

    private fun watchFreeArea() {
        val decor = window.decorView
        ViewCompat.setOnApplyWindowInsetsListener(decor) { view, insets ->
            val applied = ViewCompat.onApplyWindowInsets(view, insets)
            showFreeArea(insets)
            ownScreens.decorInsetsApplied(insets)
            applied
        }
        decor.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> showFreeArea(ViewCompat.getRootWindowInsets(view)) }
    }

    private fun showFreeArea(insets: WindowInsetsCompat?) {
        val decor = window?.decorView ?: return
        insets ?: return
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
        panelPlaces.free = IntRect(bars.left, bars.top, decor.width - bars.right, decor.height - maxOf(bars.bottom, keyboard.bottom))
    }

    private fun fileNameTemplates(): FileNameTemplates =
        FileNameTemplates(getString(R.string.default_tmpl_reeprofile1), getString(R.string.default_tmpl_reeprofile2))

    override fun onPause() {
        super.onPause()

        if (orientationLockPrevRequested != null && requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LOCKED) {
            currentFixedOrientation()?.let { orientationLockFixed = it }
        }

        val keyboard = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        restoreKeyboardField = panelPlaces.focused?.takeIf { !isChangingConfigurations && currentFocus?.let(keyboard::isActive) == true }

        screen.paused()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        if (hasFocus) {
            restoreKeyboardField?.takeIf { it == panelPlaces.focused }?.let { field ->
                window?.decorView?.post { panelPlaces.showKeyboard(field) }
            }
            restoreKeyboardField = null
        }
    }

    override fun onDestroy() {

        serviceScreen.hide()
        ownScreens.destroyed()

        runCatching {
            if (::frame.isInitialized) {
                frame.removeCallbacks(progressTicker)
                frame.removeCallbacks(workspaceFilesCheck)
            }
        }.onFailure {
        }

        screen.destroyed(finishing = isFinishing && !isChangingConfigurations, newest = session == sessions.get())
        super.onDestroy()
    }

    private fun defaultFileNameTemplatesOfAllLanguages(): List<FileNameTemplates> =
        listOf(Locale.ENGLISH, Locale.forLanguageTag("hu")).map { locale ->
            val localized = createConfigurationContext(Configuration(resources.configuration).apply { setLocale(locale) })
            FileNameTemplates(localized.getString(R.string.default_tmpl_reeprofile1), localized.getString(R.string.default_tmpl_reeprofile2))
        }

    private fun hideUpdatePanel() {
        PdfProcessingForegroundService.stop(this)
        frame.removeCallbacks(progressTicker)
    }

    private fun renderProgress(): Boolean {
        if (!::frame.isInitialized || isFinishing || isDestroyed) return false

        val now = SystemClock.uptimeMillis()
        val tracker = operations.progressTracker
        val tick = screen.operations.tick(now, tracker.startedAt) { tracker.percent(now, OperationHost.PROGRESS_IDLE_MS) }
        val draw = when (tick) {
            MainTick.Stop -> return false
            MainTick.Wait -> return true
            is MainTick.Draw -> tick
        }

        if (draw.notify) PdfProcessingForegroundService.start(this, screen.operations.message, draw.percent)
        return true
    }

    private fun hideProgressPanels() {
        PdfProcessingForegroundService.stop(this)
        frame.removeCallbacks(progressTicker)

        window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun launchSelectPdf() {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    "application/pdf",
                    "image/jpeg",
                    "image/jpg",
                    "image/png"
                )
            )
        }
        pdfPickerLauncher.launch(i)
    }

    private object BitmapRegionDecoderCompat {

        @RequiresApi(VERSION_CODES.S)
        private object Api31Impl {
            @JvmStatic
            fun newInstance(path: String): BitmapRegionDecoder {
                return BitmapRegionDecoder.newInstance(path)
            }
        }

        private object LegacyImpl {
            @Suppress("DEPRECATION")
            @JvmStatic
            fun newInstance(path: String): BitmapRegionDecoder {
                return BitmapRegionDecoder.newInstance(path, false)
            }
        }

        fun newInstance(file: File): BitmapRegionDecoder {
            val path = file.absolutePath
            return if (Build.VERSION.SDK_INT >= VERSION_CODES.S) {
                Api31Impl.newInstance(path)
            } else {
                LegacyImpl.newInstance(path)
            }
        }
    }

    private fun newRegionDecoderCompat(pngFile: File): BitmapRegionDecoder {
        return BitmapRegionDecoderCompat.newInstance(pngFile)
    }

    private fun pickTileHeight(width: Int, bytesPerPixel: Int = 4): Int {
        val budgetBytes = 8 * 1024 * 1024
        val perRow = (width.toLong() * bytesPerPixel).coerceAtLeast(1L)
        return (budgetBytes / perRow).toInt().coerceIn(256, 2048)
    }

    @WorkerThread
    @Throws(IOException::class)
    private fun createPdfFromPngTiled(
        pngFile: File,
        outFile: File,
        width: Int,
        height: Int
    ) {
        val pageRect = Rectangle(width.toFloat(), height.toFloat())
        val tileHeight = pickTileHeight(width)

        PdfDocument(PdfWriter(outFile.absolutePath, PdfIo.writerProperties())).use { pdf ->
            pdf.setFlushUnusedObjects(true)
            val page = pdf.addNewPage(PageSize(pageRect))
            val canvas = PdfCanvas(page)

            val decoder = try {
                newRegionDecoderCompat(pngFile)
            } catch (e: Throwable) {
                throw IOException(getString(R.string.bitmap_region_decoder_init_failed), e)
            }

            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val bos = ByteArrayOutputStream(1 shl 20)
            try {
                var y = 0
                while (y < height) {
                    val h = min(tileHeight, height - y)
                    val srcRect = Rect(0, y, width, y + h)

                    val bmp: Bitmap = decoder.decodeRegion(srcRect, opts)
                        ?: throw IOException(getString(R.string.decode_region_returned_null_at, y))

                    var toRecycleFlattened: Bitmap? = null
                    try {
                        val toCompress: Bitmap = if (bmp.hasAlpha()) {
                            createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888).apply {
                                setHasAlpha(false)
                                Canvas(this).apply {
                                    drawColor(Color.WHITE)
                                    drawBitmap(bmp, 0f, 0f, null)
                                }
                            }.also { toRecycleFlattened = it }
                        } else {
                            bmp
                        }

                        bos.reset()
                        if (!toCompress.compress(Bitmap.CompressFormat.JPEG, 100, bos)) {
                            throw IOException(getString(R.string.jpeg_compress_failed_at, y))
                        }

                        val imgData = ImageDataFactory.create(bos.toByteArray())
                        val destY = (height - (y + h)).toFloat()
                        val destRect = Rectangle(0f, destY, width.toFloat(), h.toFloat())
                        canvas.addImageFittedIntoRectangle(imgData, destRect, false)
                    } finally {
                        toRecycleFlattened?.recycle()
                        bmp.recycle()
                    }

                    y += h
                }

                canvas.release()
                page.flush()
            } finally {
                try { bos.close() } catch (_: Throwable) {}
                decoder.recycle()
            }
        }
    }

    private fun securePasswordWindow() {
        val secureFlag = WindowManager.LayoutParams.FLAG_SECURE
        if (!passwordOverlayOwnsSecureFlag && window.attributes.flags and secureFlag == 0) {
            window.addFlags(secureFlag)
            passwordOverlayOwnsSecureFlag = true
        }
    }

    private fun releasePasswordWindow() {
        hideKeyboard()

        if (passwordOverlayOwnsSecureFlag) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            passwordOverlayOwnsSecureFlag = false
        }
    }

    private fun observeOperations() {
        val runner = host.runner
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                runner.state.collect(screen.operations::onState)
            }
        }
    }


    private fun failureText(failure: MainFailure): Int = when (failure) {
        MainFailure.ROTATION -> R.string.failed_to_rotate_selected_groups_with_msg
        MainFailure.POSITION -> R.string.failed_to_position_selected_groups_with_msg
        MainFailure.LAYOUT -> R.string.failed_to_build_pages_with_msg
        MainFailure.DELETE_GROUP -> R.string.failed_to_delete_page_group_with_msg
        MainFailure.DELETE_SELECTED -> R.string.failed_to_delete_selected_groups_with_msg
        MainFailure.EMPTY_PAGE -> R.string.failed_to_add_empty_page_with_msg
        MainFailure.REORDER -> R.string.reorder_failed_with_msg
        MainFailure.IMPORT -> R.string.error_loading_pdf_with_msg
        MainFailure.VIEWER_EDIT -> R.string.pdf_edits_save_failed
        MainFailure.SIGN -> R.string.signing_failed_with_msg
        MainFailure.GENERATE -> R.string.failed_to_generate_pdf_with_msg
        MainFailure.SHARE -> R.string.failed_to_generate_share_pdf_with_msg
        MainFailure.OPEN -> R.string.failed_to_open_pdf_with_msg
        MainFailure.CROP -> R.string.failed_to_crop_selected_groups_with_msg
    }

    private fun operationText(text: OperationText): Int = when (text) {
        OperationText.LAYOUT_MISSING -> R.string.temporary_pdf_not_found
        OperationText.RENAME_FAILED -> R.string.failed_to_rename_encrypted_pdf
        OperationText.INPUT_MISSING -> R.string.input_stream_is_null
        OperationText.OUTPUT_MISSING -> R.string.output_stream_is_null
        OperationText.NO_PAGES -> R.string.no_source_pages
        OperationText.IMAGE_UNREADABLE -> R.string.image_decode_failed
        OperationText.IMAGE_TOO_LARGE -> R.string.large_image
        OperationText.OUT_OF_MEMORY -> R.string.out_of_memory
    }

    private fun progressText(text: MainProgressText): Int = when (text) {
        MainProgressText.CROP -> R.string.in_progress_crop
        MainProgressText.ROTATION -> R.string.in_progress_rotation
        MainProgressText.POSITION -> R.string.in_progress_position
        MainProgressText.PAGE_LAYOUT -> R.string.in_progress_page_layout
        MainProgressText.DELETE -> R.string.in_progress_delete
        MainProgressText.EMPTY_PAGE -> R.string.in_progress_adding_empty_page
        MainProgressText.REORDER -> R.string.in_progress_reordering
        MainProgressText.OPENING -> R.string.in_progress_opening
        MainProgressText.SIGNING -> R.string.in_progress_signing
        MainProgressText.PRINT -> R.string.in_progress_print
        MainProgressText.SHARE -> R.string.in_progress_share
        MainProgressText.PDF_READING -> R.string.in_progress_pdf_reading
        MainProgressText.SAVE -> R.string.in_progress_save
    }


    override fun onStart() {
        super.onStart()

        serviceScreen.show()
        host.runner.screenStarted()

        screen.started()
    }

    override fun onStop() {
        host.runner.screenStopped()
        serviceScreen.hide()

        screen.stopped()

        if (orientationLockPrevRequested != null && !isChangingConfigurations) requestedOrientation = orientationLockFixed

        super.onStop()
    }

    private fun sharePdfWithViewOptions(uri: Uri, name: String): Boolean {
        val chooserTitle = getString(R.string.share_pdf_file)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_TITLE, name)
            putExtra(Intent.EXTRA_SUBJECT, name)
        }

        val resolves = packageManager.queryIntentActivities(sendIntent, 0)
        val ownComponents = resolves
            .filter { it.activityInfo.packageName == packageName }
            .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
            .toTypedArray()

        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            if (ownComponents.isNotEmpty()) {
                putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ownComponents)
            }
        }
        return try {
            startActivity(chooser)
            true
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.no_app_can_share_pdf), Toast.LENGTH_LONG).show()
            false
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        screen.own.trimMemory()
    }

    override fun onResume() {
        super.onResume()
        resumeProcessingService()
        ownScreens.resumed()
        screen.menu.notificationsTurned(PdfProcessingNotifications.areOn(this))
        screen.resumed()

        frame.removeCallbacks(workspaceFilesCheck)
        frame.post(workspaceFilesCheck)
    }

    private fun resumeProcessingService() {
        val decor = window.decorView
        if (!decor.isAttachedToWindow) {
            decor.post(::resumeProcessingService)
            return
        }
        PdfProcessingForegroundService.resumeForOperation(this)
        val operations = screen.operations
        if (::frame.isInitialized && operations.progressShown && operations.notifies()) {
            PdfProcessingForegroundService.startIfNotRunning(this, operations.message, operations.notified)
        }
    }

    private fun launchSaveSettings() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, "ReePDF_settings.reepdf")
        }
        savePrefsLauncher.launch(intent)
    }

    private fun launchLoadSettings() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        loadPrefsLauncher.launch(intent)
    }

    internal fun showTheme(theme: MainTheme) {
        if (Build.VERSION.SDK_INT >= VERSION_CODES.S) {
            val uiModeManager = getSystemService(UI_MODE_SERVICE) as UiModeManager
            val appNightMode = when (theme) {
                MainTheme.LIGHT -> UiModeManager.MODE_NIGHT_NO
                MainTheme.DARK -> UiModeManager.MODE_NIGHT_YES
                MainTheme.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            }
            uiModeManager.setApplicationNightMode(appNightMode)

            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        } else {
            val mode = when (theme) {
                MainTheme.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                MainTheme.DARK -> AppCompatDelegate.MODE_NIGHT_YES
                MainTheme.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    }
}
