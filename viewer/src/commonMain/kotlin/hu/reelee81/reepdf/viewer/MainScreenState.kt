package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainBack
import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

interface MainScreenSettings {
    fun <T> locked(block: (SettingsStore) -> T): T
}

interface MainScreenProfiles {
    suspend fun loadEditor()
    suspend fun read(profile: SettingsProfile): MainValues
    suspend fun save(values: Map<String, SettingsValue>)
    suspend fun toFile(): Map<String, SettingsValue>
    suspend fun fromFile(values: Map<String, SettingsValue>)
}

sealed interface MainScreenMessage {
    data object ProfileSaved : MainScreenMessage
    data class ProfileSaveFailed(val reason: String?) : MainScreenMessage
    data class ProfileLoadFailed(val reason: String?) : MainScreenMessage
    data object SettingsFileSaved : MainScreenMessage
    data object SettingsFileLoaded : MainScreenMessage
    data object SettingsFileForeign : MainScreenMessage
    data object SettingsFileDamaged : MainScreenMessage
    data object SettingsFileTooLarge : MainScreenMessage
    data class SettingsFileWrongValue(val key: String) : MainScreenMessage
    data object SelectAPage : MainScreenMessage
    data class OperationFailed(val failure: MainFailure, val reason: String?) : MainScreenMessage
    data object PdfSaved : MainScreenMessage
    data object WorkspaceCleared : MainScreenMessage
    data object EnterValue0To100 : MainScreenMessage
    data object SignatureImageInvalid : MainScreenMessage
    data object TemporaryPdfNotFound : MainScreenMessage
    data object SignatureDeleteFailed : MainScreenMessage
    data class SignatureCopyFailed(val reason: String?) : MainScreenMessage
    data object UnsupportedImage : MainScreenMessage
}

interface MainScreenPlatform {
    val templates: FileNameTemplates
    val languages: List<FileNameTemplates>
    fun clearFocus(fields: List<MainField>)
    fun chooseFile()
    fun tell(message: MainScreenMessage)
}

interface MainScreenCommon {
    val hasWorkFile: Boolean
}

interface MainScreenShell : MainScreenPlatform, MainScreenCommon

class MainScreenState(
    private val scope: CoroutineScope,
    settings: MainScreenSettings,
    profiles: MainScreenProfiles,
    shell: MainScreenShell,
    private val runner: MainScreenRunner,
    work: MainOperationShell,
    startupShell: MainStartupShell,
    backup: MainOperationBackup,
    private val dialogShell: MainDialogShell,
    signatureShell: MainSignatureShell,
    ownShell: MainOwnShell,
    listShell: MainListShell,
    renderer: MainThumbnailRenderer,
    version: String
) {
    var isAlive by mutableStateOf(false)
        private set

    var isEnded = false
        private set

    private var windowStarted = false

    private var windowStopped = false

    private var inFront = false

    private var shownWork: (suspend () -> Unit)? = null

    private var shownJob: Job? = null

    private val awake = MutableStateFlow(true)

    private var fingerHeld = false

    private var sleeping: MainScreenSaved? by mutableStateOf(null)

    val away: MainAway = MainAway { startupShell.covered }

    val own: MainOwnScreens = MainOwnScreens(scope, ownShell, shell, work, listShell, this)

    val list: MainScreenList = MainScreenList(::isHeld) { fields.layout() }

    val thumbnails: MainThumbnails = MainThumbnails(list, renderer, listShell)

    internal val loader: MainListLoader = MainListLoader(scope, this, work, listShell, backup) { startupShell.ending }

    val operations: MainScreenOperations = MainScreenOperations(scope, runner, work, shell, listShell, backup, this) { startupShell.ending }

    val works: MainScreenWorks = MainScreenWorks(scope, startupShell, listShell, this)

    val fields: MainScreenFields = MainScreenFields(scope, settings, profiles, shell, operations, works, list, ::refusesInput, ::refusesFocus) { isAlive }

    val startup: MainScreenStartup = MainScreenStartup(scope, runner, startupShell, work, shell, this)

    val dialogs: MainScreenDialogs = MainScreenDialogs(
        version, dialogShell, list::currentPosition, operations::position, ::isHeld, works::current, works::opening, works::ownWindowsChanged,
        fields::insertIntoName
    )

    val menu: MainScreenMenu = MainScreenMenu(settings, dialogShell, this)

    val signatures: MainScreenSignatures = MainScreenSignatures(settings, shell, signatureShell, this)

    val settingsFile: MainScreenSettingsFile = MainScreenSettingsFile(settings, profiles, shell, this)

    val layerShown: Boolean
        get() = dialogs.shown.isNotEmpty() || operations.progressShown || works.isWorking

    val isStarted: Boolean
        get() = windowStarted && !own.isOpen

    val isStopped: Boolean
        get() = windowStopped || own.isOpen

    val isRestored: Boolean
        get() = sleeping == null

    val isAway: Boolean
        get() = away.isOpen || own.isOpen

    val isHeld: Boolean
        get() = list.dragging || fingerHeld || isAway

    val refusesInput: Boolean
        get() = isHeld || works.isWorking

    private fun refusesFocus(pressed: Boolean): Boolean = list.dragging || works.isWorking || isAway || (fingerHeld && !pressed)

    fun fingerDown() {
        fingerHeld = operations.busy().holdsFinger
    }

    fun fingerUp() {
        fingerHeld = false
    }

    private val focusedField: TextFieldState?
        get() = dialogs.focusedPassword ?: fields.focused?.let(fields::state)

    fun back() {
        if (own.isOpen) {
            own.back()
            return
        }
        val open = dialogs.reachable.asReversed().map { it.kind }
        val selected = focusedField?.takeIf { it.hasSelection }
        when (val back = MainOperations.back(open, operations.progressShown, works.isWorking, isHeld, selected != null)) {
            MainBack.Ignore -> Unit
            MainBack.Deselect -> selected?.deselect()
            is MainBack.Close -> dialogs.close(back.dialog)
            MainBack.Exit -> requestExit()
        }
    }

    fun requestExit() {
        if (MainOperations.asksBeforeExit(list.count, list.reloading)) openAfterField(MainScreenDialog.ExitApp) else dialogShell.exitApp()
    }

    internal fun openAfterField(window: MainScreenDialog) {
        fields.focused?.let(fields::done)
        if (!operations.progressShown) dialogs.open(window)
    }

    fun restore(saved: MainWindowSaved?) {
        saved?.waiting?.forEach(works::receive)
        if (saved?.own == null) {
            startup.restore(saved?.main)
            return
        }
        sleeping = saved.main
        own.restore(saved.own)
    }

    fun saved(spot: MainScreenSaved.Spot?): MainWindowSaved =
        MainWindowSaved(sleeping ?: startup.saved(spot), own.shown?.saved(), works.waitingFiles)

    fun started() {
        windowStarted = true
        windowStopped = false
        runner.screenStarted()
        val above = own.shown
        if (above == null) wake() else above.onShown()
        startShownWork()
    }

    fun whileShown(work: suspend () -> Unit) {
        shownWork = work
        if (windowStarted) startShownWork()
    }

    private fun startShownWork() {
        val work = shownWork ?: return
        shownJob?.cancel()
        shownJob = scope.launch { work() }
    }

    suspend fun awaitStarted() {
        awake.first { it }
    }

    fun resumed() {
        isAlive = true
        inFront = true
        if (!own.isOpen) returned()
    }

    fun paused() {
        inFront = false
        storeFields()
    }

    fun stopped() {
        shownJob?.cancel()
        runner.screenStopped()
        windowStarted = false
        windowStopped = true
        val above = own.shown
        if (above == null) sleep() else above.onHidden()
    }

    internal fun ownOpened() {
        storeFields()
        sleep()
    }

    internal fun ownClosed(deliver: () -> Unit) {
        val saved = sleeping
        sleeping = null
        saved?.let(startup::restore)
        if (!windowStopped) wake()
        deliver()
        if (!inFront) return
        returned()
        startup.checkWorkspace()
    }

    private fun wake() {
        thumbnails.start()
        thumbnails.requestShown()
        awake.value = true
    }

    private fun sleep() {
        awake.value = false
        fingerUp()
        if (!operations.handedOver) thumbnails.stop()
    }

    private fun returned() {
        away.returned()
        startup.resumed()
    }

    private fun storeFields() {
        if (isRestored && !operations.blocked && !operations.progressShown) fields.storeCurrent()
    }

    fun destroyed(finishing: Boolean, newest: Boolean) {
        own.destroyed()
        loader.destroyed()
        thumbnails.close()
        isAlive = false
        isEnded = true
        if (isRestored) fields.storeCurrent()
        operations.destroyed()
        if (finishing && newest) startup.abandon()
    }
}
