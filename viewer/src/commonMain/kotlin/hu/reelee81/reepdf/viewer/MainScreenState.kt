package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import kotlinx.coroutines.CoroutineScope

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
}

interface MainScreenShell {
    val templates: FileNameTemplates
    val hasWorkFile: Boolean
    suspend fun awaitFree()
    fun show(texts: List<MainField>)
    fun showSwitches()
    fun refresh(field: MainField)
    fun clearFocus(fields: List<MainField>)
    fun tell(message: MainScreenMessage)
}

interface MainScreenPages {
    val built: NupConfig?
    var defaultPosition: Int
    var cropAllPages: Boolean
    val positions: IntArray
    fun resetPositions(position: Int)
    fun rebuild(profilePosition: Int?): Boolean
}

class MainScreenState(
    scope: CoroutineScope,
    settings: MainScreenSettings,
    profiles: MainScreenProfiles,
    shell: MainScreenShell,
    pages: MainScreenPages
) {
    var isAlive by mutableStateOf(false)
        private set

    val fields = MainScreenFields(scope, settings, profiles, shell, pages) { isAlive }

    val isBusy: Boolean
        get() = fields.isProfileBusy

    fun resumed() {
        isAlive = true
    }
}
