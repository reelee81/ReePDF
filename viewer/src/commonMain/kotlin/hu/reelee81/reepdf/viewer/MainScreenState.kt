package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.core.MainField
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
    fun show(texts: List<MainField>)
    fun showSwitches()
    fun refresh(field: MainField)
    fun clearFocus(fields: List<MainField>)
    fun tell(message: MainScreenMessage)
    fun showButtons()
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

    val list: MainScreenList = MainScreenList(shell, ::isHeld) { fields.layout() }

    val thumbnails: MainThumbnails = MainThumbnails(list, renderer, listShell)

    internal val loader: MainListLoader = MainListLoader(scope, this, work, shell, listShell, backup) { startupShell.ending }

    val operations: MainScreenOperations = MainScreenOperations(scope, runner, work, shell, listShell, backup, this)

    val fields: MainScreenFields = MainScreenFields(scope, settings, profiles, shell, operations, list) { isAlive }

    val startup: MainScreenStartup = MainScreenStartup(scope, runner, startupShell, work, shell, this)

    val dialogs: MainScreenDialogs = MainScreenDialogs(version, dialogShell, list::currentPosition, operations::position, ::showLayer, ::isHeld) { operations.isFree }

    val signatures: MainScreenSignatures = MainScreenSignatures(scope, settings, shell, signatureShell, this)

    val isHeld: Boolean
        get() = list.dragging

    internal fun showLayer() = dialogShell.showLayer(dialogs.shown.isNotEmpty() || operations.progressShown)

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
