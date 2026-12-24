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
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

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
    data object EditorOpenError : MainScreenMessage
    data object SignatureDeleteFailed : MainScreenMessage
}

interface MainScreenShell {
    val templates: FileNameTemplates
    val languages: List<FileNameTemplates>
    val hasWorkFile: Boolean
    fun clearFocus(fields: List<MainField>)
    fun chooseFile()
    fun tell(message: MainScreenMessage)
}

class MainScreenState(
    scope: CoroutineScope,
    settings: MainScreenSettings,
    profiles: MainScreenProfiles,
    shell: MainScreenShell,
    runner: MainScreenRunner,
    work: MainOperationShell,
    startupShell: MainStartupShell,
    backup: MainOperationBackup,
    private val dialogShell: MainDialogShell,
    signatureShell: MainSignatureShell,
    listShell: MainListShell,
    renderer: MainThumbnailRenderer,
    version: String
) {
    var isAlive by mutableStateOf(false)
        private set

    var isEnded = false
        private set

    var isStarted = false
        private set

    var isStopped = false
        private set

    private val awake = MutableStateFlow(true)

    private var fingerHeld = false

    val away: MainAway = MainAway { startupShell.covered }

    val list: MainScreenList = MainScreenList(::isHeld) { fields.layout() }

    val thumbnails: MainThumbnails = MainThumbnails(list, renderer, listShell)

    internal val loader: MainListLoader = MainListLoader(scope, this, work, listShell, backup) { startupShell.ending }

    val operations: MainScreenOperations = MainScreenOperations(scope, runner, work, shell, listShell, backup, this)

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

    val isHeld: Boolean
        get() = list.dragging || fingerHeld || away.isOpen

    val refusesInput: Boolean
        get() = isHeld || works.isWorking

    private fun refusesFocus(pressed: Boolean): Boolean = list.dragging || works.isWorking || away.isOpen || (fingerHeld && !pressed)

    fun fingerDown() {
        fingerHeld = operations.busy().holdsFinger
    }

    fun fingerUp() {
        fingerHeld = false
    }

    private val focusedField: TextFieldState?
        get() = dialogs.focusedPassword ?: fields.focused?.let(fields::state)

    fun back() {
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

    fun started() {
        isStarted = true
        isStopped = false
        thumbnails.start()
        thumbnails.requestShown()
        awake.value = true
    }

    suspend fun awaitStarted() {
        awake.first { it }
    }

    fun resumed() {
        isAlive = true
        away.returned()
        startup.resumed()
    }

    fun paused() {
        if (!operations.blocked && !operations.progressShown) fields.storeCurrent()
    }

    fun stopped() {
        isStarted = false
        isStopped = true
        awake.value = false
        fingerUp()
        if (!operations.handedOver) thumbnails.stop()
    }

    fun destroyed(finishing: Boolean, owner: Boolean) {
        loader.destroyed()
        thumbnails.close()
        isAlive = false
        isEnded = true
        fields.storeCurrent()
        operations.abandonHandover()
        if (finishing && owner) startup.abandon()
    }
}
