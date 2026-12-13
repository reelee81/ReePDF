package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainBack
import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

interface MainScreenSettings {
    fun <T> locked(block: (SettingsStore) -> T): T
}

interface MainScreenProfiles {
    suspend fun loadEditor()
    suspend fun read(profile: SettingsProfile): MainValues
    suspend fun save(values: Map<String, EditorTransfer.Value>)
}

sealed interface MainScreenMessage {
    data object ProfileSaved : MainScreenMessage
    data class ProfileSaveFailed(val reason: String?) : MainScreenMessage
    data class ProfileLoadFailed(val reason: String?) : MainScreenMessage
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
    private val work: MainOperationShell,
    startupShell: MainStartupShell,
    backup: MainOperationBackup,
    private val dialogShell: MainDialogShell,
    signatureShell: MainSignatureShell,
    private val listShell: MainListShell,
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

    val list: MainScreenList = MainScreenList(::isHeld) { fields.layout() }

    val thumbnails: MainThumbnails = MainThumbnails(list, renderer, listShell)

    internal val loader: MainListLoader = MainListLoader(scope, this, work, listShell, backup) { startupShell.ending }

    val operations: MainScreenOperations = MainScreenOperations(scope, runner, work, shell, listShell, backup, this)

    val works: MainScreenWorks = MainScreenWorks(scope, listShell, work, this)

    val fields: MainScreenFields = MainScreenFields(scope, settings, profiles, shell, operations, works, list, ::refusesInput, ::refusesFocus) { isAlive }

    val startup: MainScreenStartup = MainScreenStartup(scope, runner, startupShell, work, shell, this)

    val dialogs: MainScreenDialogs = MainScreenDialogs(
        version, dialogShell, list::currentPosition, operations::position, ::showLayer, ::isHeld, works::current, works::opening,
        works::ownWindowsChanged, fields::insertIntoName
    )

    val menu: MainScreenMenu = MainScreenMenu(settings, dialogShell, this)

    val signatures: MainScreenSignatures = MainScreenSignatures(settings, shell, signatureShell, this)

    val isHeld: Boolean
        get() = list.dragging || fingerHeld

    val refusesInput: Boolean
        get() = isHeld || works.isWorking

    private fun refusesFocus(pressed: Boolean): Boolean = list.dragging || works.isWorking || (fingerHeld && !pressed)

    fun fingerDown() {
        fingerHeld = operations.busy().holdsFinger
    }

    fun fingerUp() {
        if (!fingerHeld) return
        fingerHeld = false
        listShell.later(work::maybeRecreate)
    }

    fun back() {
        val open = dialogs.reachable.asReversed().map { it.kind }
        when (val back = MainOperations.back(open, operations.progressShown, works.isWorking, isHeld)) {
            MainBack.Ignore -> Unit
            is MainBack.Close -> dialogs.close(back.dialog)
            MainBack.Exit -> requestExit()
        }
    }

    fun requestExit() {
        if (MainOperations.asksBeforeExit(list.count, list.reloading)) dialogs.open(MainScreenDialog.ExitApp) else dialogShell.exitApp()
    }

    internal fun showLayer() = dialogShell.showLayer(dialogs.shown.isNotEmpty() || operations.progressShown || works.isWorking)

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

    fun destroyed(finishing: Boolean, newest: Boolean) {
        loader.destroyed()
        thumbnails.close()
        isAlive = false
        isEnded = true
        fields.storeCurrent()
        operations.abandonHandover()
        if (finishing && newest) startup.abandon()
    }
}
